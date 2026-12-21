@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.source.BehindLiveWindowException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackReliabilityIntegrationTest {

    private fun idleMainLooper(ms: Long = 100) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    private fun newPlayback(scope: CoroutineScope): Playback {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("lantern", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("mirror_health", Context.MODE_PRIVATE).edit().clear().commit()
        return Playback(ctx, scope)
    }

    @Test
    fun rapidChannelStartAndReleaseLeavesZeroActivePlayers() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val p = newPlayback(scope)
        try {
            val channels =
                (1..12).map { idx ->
                    Item(
                        title = "Channel $idx",
                        url = raw(R.raw.river),
                        art = R.drawable.river,
                        live = true,
                            channel = "ch$idx.us",
                        version = "ch_$idx",
                    )
                }
            p.channelsProvider = { channels }

            channels.forEach { ch ->
                p.start(ch)
                idleMainLooper(20)
                assertNotNull(p.player)
                assertEquals(1, p.lifecycleGuard.activePlayerCount.get())
            }

            assertEquals(12, p.lifecycleGuard.totalCreatedCount.get())
            assertEquals(11, p.lifecycleGuard.totalReleasedCount.get())

            p.release()
            idleMainLooper(50)
            assertNull(p.player)
            assertEquals(0, p.lifecycleGuard.activePlayerCount.get())
            assertEquals(12, p.lifecycleGuard.totalReleasedCount.get())
            assertFalse(p.loudnessController.isEnhancerAttached)
            assertFalse(p.loudnessController.isVolumeRampActive)

            // Idempotent repeat release never underflows or throws
            p.release()
            assertEquals(0, p.lifecycleGuard.activePlayerCount.get())
        } finally {
            p.release()
            scope.cancel()
        }
    }

    @Test
    fun vodSeekPositionIsPreservedAcrossPrepareHandoffAndRecover() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val p = newPlayback(scope)
        try {
            val movie =
                Item(
                    title = "Ocean Tide",
                    url = raw(R.raw.tide),
                    art = R.drawable.tide,
                    live = false,
                    version = "vod_tide",
                )
            p.start(movie, at = 42_000L)
            idleMainLooper(50)

            assertNotNull(p.player)
            assertEquals(42_000L, p.position)

            // Handoff + returnToTablet preserves updated position
            p.destination = "Living Room TV"
            p.handOff()
            assertNull(p.player)
            assertEquals(0, p.lifecycleGuard.activePlayerCount.get())

            p.returnToTablet(confirmed = true, remotePosition = 55_000L)
            idleMainLooper(50)
            assertNotNull(p.player)
            assertEquals(55_000L, p.position)
            assertEquals(1, p.lifecycleGuard.activePlayerCount.get())

            // Exhausting VOD reconnect budget preserves position and fails cleanly without looping
            val fatalError =
                PlaybackException(
                    "HTTP 404",
                    null,
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                )
            repeat(3) { attemptIdx ->
                p.recover(fatalError)
                idleMainLooper(50)
                assertEquals(attemptIdx + 1, p.reconnectManager.reconnectAttempts)
                // Simulate retry completion / player re-prepared for next error
                p.retry?.cancel()
                p.retry = null
            }
            p.recover(fatalError)
            idleMainLooper(50)

            assertTrue(p.failed)
            assertEquals("Can’t play this stream.", p.status)
            assertEquals(55_000L, p.position)
            assertNull(p.player)
            assertEquals(0, p.lifecycleGuard.activePlayerCount.get())
        } finally {
            p.release()
            scope.cancel()
        }
    }

    @Test
    fun availableBackupsSwitchToBackupAndBoundedAutoFailoverWorkEndToEnd() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val p = newPlayback(scope)
        try {
            val primary =
                Item(
                    title = "4K| ESPN UHD",
                    url = raw(R.raw.river),
                    art = R.drawable.river,
                    live = true,
                    channel = "espn.us",
                    version = "espn_4k",
                )
            val fhdMirror =
                Item(
                    title = "US| ESPN FHD",
                    url = raw(R.raw.field),
                    art = R.drawable.field,
                    live = true,
                    channel = "espn.us",
                    version = "espn_fhd",
                )
            val epgBackup =
                Item(
                    title = "Sports Alt Backup",
                    url = raw(R.raw.harbor),
                    art = R.drawable.harbor,
                    live = true,
                    channel = "espn.us",
                    version = "espn_alt",
                )
            val unrelated =
                Item(
                    title = "CNN HD",
                    url = raw(R.raw.night),
                    art = R.drawable.night,
                    live = true,
                    channel = "cnn.us",
                    version = "cnn",
                )
            val channels = listOf(primary, fhdMirror, epgBackup, unrelated)
            p.channelsProvider = { channels }

            p.start(primary)
            idleMainLooper(40)
            assertEquals(primary.id, p.current.id)

            val backups = p.availableBackups()
            assertEquals(listOf(fhdMirror.id, epgBackup.id), backups.map { it.id })

            // One-click manual backup switch resets failure state and activates backup
            p.failed = true
            p.status = "Can’t play this stream."
            p.switchToBackup(fhdMirror)
            idleMainLooper(40)

            assertFalse(p.failed)
            assertEquals(fhdMirror.id, p.current.id)
            assertEquals(fhdMirror.id, p.text("channel"))
            assertEquals(0, p.reconnectManager.reconnectAttempts)
            assertEquals(0, p.failoverManager.autoFailoverHops)
            assertNotNull(p.player)
            assertEquals(1, p.lifecycleGuard.activePlayerCount.get())

            // Remaining untried backup excludes already-tried primary & current fhdMirror
            assertEquals(listOf(epgBackup.id), p.availableBackups().map { it.id })

            // Auto-failover on exhausted reconnect budget switches to epgBackup and stops when exhausted
            val streamError =
                PlaybackException(
                    "Stream read error",
                    null,
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                )
            repeat(3) {
                p.recover(streamError)
                idleMainLooper(30)
                p.retry?.cancel()
                p.retry = null
            }
            p.recover(streamError)
            idleMainLooper(60)

            assertEquals(epgBackup.id, p.current.id)
            assertFalse(p.failed)
            assertEquals(1, p.failoverManager.autoFailoverHops)
            assertTrue(p.mirrorHealth.score(fhdMirror.id) < 0)
            assertNotNull(p.player)

            // Exhaust retries on epgBackup -> primary & fhdMirror are already in triedFailoverIds,
            // so auto-failover stops cleanly and exposes manual backups for PlaybackRecoveryOverlay.
            repeat(3) {
                p.recover(streamError)
                idleMainLooper(30)
                p.retry?.cancel()
                p.retry = null
            }
            p.recover(streamError)
            idleMainLooper(60)

            assertTrue(p.failed)
            assertEquals("Can’t play this stream.", p.status)
            assertNull(p.player)
            assertEquals(0, p.lifecycleGuard.activePlayerCount.get())
            assertTrue(p.availableBackups().isNotEmpty())
        } finally {
            p.release()
            scope.cancel()
        }
    }

    @Test
    fun trackPreferencesRoundTripAcrossSeriesEpisodesAndLiveChannels() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val p = newPlayback(scope)
        try {
            val ep1 =
                Item(
                    title = "Episode 1",
                    url = raw(R.raw.river),
                    art = R.drawable.river,
                    show = "Harbor Patrol",
                    season = 2,
                    episode = 1,
                    seriesId = "harbor_patrol",
                    version = "acc1:hp_s2e1",
                )
            val ep2 =
                Item(
                    title = "Episode 2",
                    url = raw(R.raw.harbor),
                    art = R.drawable.harbor,
                    show = "Harbor Patrol",
                    season = 2,
                    episode = 2,
                    seriesId = "harbor_patrol",
                    version = "acc1:hp_s2e2",
                )
            val ch =
                Item(
                    title = "ESPN Live",
                    url = raw(R.raw.field),
                    art = R.drawable.field,
                    live = true,
                    channel = "espn.us",
                    version = "espn_live",
                )

            p.trackPreferences.saveAudioPreference(ep1, language = "es", label = "Español 5.1")
            p.trackPreferences.saveSubtitlePreference(ep1, language = "fr", disabled = false)

            p.start(ep2)
            idleMainLooper(40)

            val ep2Params = p.player!!.trackSelectionParameters
            assertEquals(listOf("es"), ep2Params.preferredAudioLanguages)
            assertEquals(listOf("fr"), ep2Params.preferredTextLanguages)
            assertFalse(ep2Params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))

            // Explicit subtitle Off persists even when global CC is enabled
            p.save("cc", true)
            p.trackPreferences.saveSubtitlePreference(ep2, language = null, disabled = true)
            p.prepare()
            idleMainLooper(40)

            val ep2OffParams = p.player!!.trackSelectionParameters
            assertTrue(ep2OffParams.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
            assertEquals(listOf("es"), ep2OffParams.preferredAudioLanguages)

            // Live channel inherits its own isolated track preferences
            p.trackPreferences.saveAudioPreference(ch, language = "pt", label = "Português")
            p.trackPreferences.saveSubtitlePreference(ch, language = "en", disabled = false)
            p.start(ch)
            idleMainLooper(40)

            val chParams = p.player!!.trackSelectionParameters
            assertEquals(listOf("pt"), chParams.preferredAudioLanguages)
            assertEquals(listOf("en"), chParams.preferredTextLanguages)
            assertFalse(chParams.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
        } finally {
            p.release()
            scope.cancel()
        }
    }

    @Test
    fun behindLiveWindowSnapsToLiveEdgeAndHealthyPlaybackResetsBudget() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val p = newPlayback(scope)
        try {
            val ch =
                Item(
                    title = "Live News",
                    url = raw(R.raw.river),
                    art = R.drawable.river,
                    live = true,
                    channel = "news.us",
                    version = "live_news",
                )
            p.start(ch)
            idleMainLooper(40)
            val initialPlayer = p.player
            assertNotNull(initialPlayer)

            // BehindLiveWindowException snaps to live edge without recreating player
            val behindError =
                PlaybackException(
                    "Behind live window",
                    BehindLiveWindowException(),
                    PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
                )
            p.recover(behindError)
            idleMainLooper(40)
            assertSame(initialPlayer, p.player)
            assertEquals(1, p.reconnectManager.liveEdgeSnapCount)
            assertEquals(0, p.reconnectManager.reconnectAttempts)
            assertFalse(p.failed)

            // Reconnect attempt increments budget, then >=30s healthy playback resets it
            p.recover(PlaybackException("Glitch", null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
            idleMainLooper(20)
            assertEquals(1, p.reconnectManager.reconnectAttempts)
            p.reconnectManager.onHealthyPlayback(30_000L)
            assertEquals(0, p.reconnectManager.reconnectAttempts)
            assertEquals(0, p.reconnectManager.liveEdgeSnapCount)

            // Watchdog detects live freeze after 12s (soft resync first, then reconnect)
            val t0 = SystemClock.elapsedRealtime()
            assertEquals(
                WatchdogAction.None,
                p.watchdog.evaluate(t0, Player.STATE_READY, true, true, 5_000L, isLive = true, bufferLevel = 0),
            )
            assertEquals(
                WatchdogAction.SoftLiveResync,
                p.watchdog.evaluate(t0 + 12_500L, Player.STATE_READY, true, true, 5_000L, isLive = true, bufferLevel = 0),
            )
            assertEquals(
                WatchdogAction.TriggerReconnect,
                p.watchdog.evaluate(t0 + 25_000L, Player.STATE_READY, true, true, 5_000L, isLive = true, bufferLevel = 0),
            )
        } finally {
            p.release()
            scope.cancel()
        }
    }

    @Test
    fun mainActivityStopAndDestroyReleaseAllPlayersAndLoudnessResources() {
        val ctrl = Robolectric.buildActivity(Main::class.java).setup()
        val a = ctrl.get()
        try {
            repeat(40) {
                if (!a.initialized) {
                    Thread.sleep(15)
                    idleMainLooper(50)
                }
            }
            assertTrue(a.initialized)

            a.go(0)
            idleMainLooper(150)
            assertNotNull(a.p.player)
            assertEquals(1, a.p.lifecycleGuard.activePlayerCount.get())

            ctrl.pause().stop()
            idleMainLooper(50)
            assertNull(a.p.player)
            assertEquals(0, a.p.lifecycleGuard.activePlayerCount.get())
            assertFalse(a.p.loudnessController.isEnhancerAttached)
            assertFalse(a.p.loudnessController.isVolumeRampActive)
        } finally {
            ctrl.destroy()
            idleMainLooper(50)
            assertNull(a.p.player)
            assertEquals(0, a.p.lifecycleGuard.activePlayerCount.get())
        }
    }
}
