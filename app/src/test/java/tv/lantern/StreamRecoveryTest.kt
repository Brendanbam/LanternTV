@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.dash.DashManifestStaleException
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import androidx.media3.exoplayer.source.BehindLiveWindowException
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.EOFException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StreamRecoveryTest {

    @Test
    fun providerDenialStopsSessionRetriesAndDoesNotIncludeRawError() {
        for (code in listOf(401, 403, 429)) {
            val error = IOException("secret", httpCodeException(code))
            assertEquals(RecoveryAction.FailoverOrFail, StreamReconnectManager().onError(error, true))
            assertTrue(playbackFailureMessage(error).contains(code.toString()))
            assertFalse(playbackFailureMessage(error).contains("secret"))
        }
        assertTrue(StreamReconnectManager().onError(httpCodeException(503), false) is RecoveryAction.SilentReconnect)
    }

    @Test
    fun vodHandsPersistentTimeoutBackToPlayer() {
        val policy = LanternLoadErrorHandlingPolicy(false)
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(loadErrorInfo(SocketTimeoutException(), errorCount = 4)))
    }

    @Test
    fun detailReadRetriesTimeoutOnceButNeverRetriesRejection() = kotlinx.coroutines.runBlocking {
        var calls = 0
        val result = providerRead {
            if (++calls == 1) throw SocketTimeoutException()
            "episodes"
        }
        assertEquals("episodes", result)
        assertEquals(2, calls)
        val failure = runCatching { providerRead<Unit> { calls++; throw Rejected() } }
        assertTrue(failure.exceptionOrNull() is Rejected)
        assertEquals(3, calls)
    }

    @Test
    fun reconnectingControlsFollowPlaybackIntentEvenWhenNoFramesArePlaying() = kotlinx.coroutines.runBlocking {
        val p = Playback(org.robolectric.RuntimeEnvironment.getApplication(), this)
        val retry = kotlinx.coroutines.Job()
        p.retry = retry
        try {
            assertFalse(p.playing)
            assertTrue(p.showPause)
            p.toggle()
            assertFalse(p.showPause)
            p.toggle()
            assertTrue(p.showPause)
        } finally {
            retry.cancel()
        }
    }

    private fun loadErrorInfo(
        exception: IOException,
        errorCount: Int = 1,
        taskId: Long = 101L,
        url: String = "https://stream.example.invalid/live/playlist.m3u8",
        dataType: Int = C.DATA_TYPE_MEDIA,
    ): LoadErrorHandlingPolicy.LoadErrorInfo {
        val uri = Uri.parse(url)
        val dataSpec = DataSpec(uri)
        val eventInfo = LoadEventInfo(taskId, dataSpec, uri, emptyMap(), 1000L, 50L, 0L)
        val mediaLoadData = MediaLoadData(dataType)
        return LoadErrorHandlingPolicy.LoadErrorInfo(eventInfo, mediaLoadData, exception, errorCount)
    }

    private fun httpCodeException(code: Int): HttpDataSource.InvalidResponseCodeException =
        HttpDataSource.InvalidResponseCodeException(
            code,
            "HTTP $code",
            null,
            emptyMap(),
            DataSpec(Uri.parse("https://stream.example.invalid/seg.ts")),
            ByteArray(0),
        )

    @Test
    fun loadPolicyRetryCountsAreFourForLiveAndThreeForVod() {
        val livePolicy = LanternLoadErrorHandlingPolicy(isLive = true)
        val vodPolicy = LanternLoadErrorHandlingPolicy(isLive = false)

        assertEquals(4, livePolicy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
        assertEquals(4, livePolicy.getMinimumLoadableRetryCount(C.DATA_TYPE_MANIFEST))
        assertEquals(3, vodPolicy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
        assertEquals(3, vodPolicy.getMinimumLoadableRetryCount(C.DATA_TYPE_MANIFEST))
    }

    @Test
    fun loadPolicyRetriesTransientHttpAndNetworkAndPlaylistGlitches() {
        val livePolicy = LanternLoadErrorHandlingPolicy(isLive = true)
        val vodPolicy = LanternLoadErrorHandlingPolicy(isLive = false)

        val transientErrors: List<IOException> =
            listOf(
                httpCodeException(408),
                httpCodeException(429),
                httpCodeException(500),
                httpCodeException(502),
                httpCodeException(503),
                httpCodeException(504),
                SocketTimeoutException("read timed out"),
                EOFException("unexpected EOF"),
                UnknownHostException("edge.example.invalid"),
                HlsPlaylistTracker.PlaylistStuckException(
                    Uri.parse("https://stream.example.invalid/chunklist.m3u8")
                ),
                HlsPlaylistTracker.PlaylistResetException(
                    Uri.parse("https://stream.example.invalid/chunklist.m3u8")
                ),
                DashManifestStaleException(),
                IOException("wrapped transient", httpCodeException(503)),
            )

        for (error in transientErrors) {
            val liveDelay = livePolicy.getRetryDelayMsFor(loadErrorInfo(error, errorCount = 1))
            val vodDelay = vodPolicy.getRetryDelayMsFor(loadErrorInfo(error, errorCount = 1))
            assertNotEquals("Expected live retry for $error", C.TIME_UNSET, liveDelay)
            assertNotEquals("Expected vod retry for $error", C.TIME_UNSET, vodDelay)
            assertTrue("Expected positive live delay for $error", liveDelay in 500L..4_000L)
            assertTrue("Expected positive vod delay for $error", vodDelay in 750L..5_000L)
        }
    }

    @Test
    fun loadPolicyFailsFastOnPermanentHttpAndParserAndBehindLiveWindowErrors() {
        val livePolicy = LanternLoadErrorHandlingPolicy(isLive = true)
        val vodPolicy = LanternLoadErrorHandlingPolicy(isLive = false)

        val permanentErrors: List<IOException> =
            listOf(
                httpCodeException(400),
                httpCodeException(401),
                httpCodeException(403),
                httpCodeException(404),
                httpCodeException(410),
                IOException("wrapped 403", httpCodeException(403)),
                ParserException.createForMalformedManifest("bad m3u8", null),
                IOException("wrapped parser", ParserException.createForMalformedContainer("bad ts", null)),
                BehindLiveWindowException(),
            )

        for (error in permanentErrors) {
            assertEquals(
                "Expected C.TIME_UNSET on live for $error",
                C.TIME_UNSET,
                livePolicy.getRetryDelayMsFor(loadErrorInfo(error, errorCount = 1)),
            )
            assertEquals(
                "Expected C.TIME_UNSET on vod for $error",
                C.TIME_UNSET,
                vodPolicy.getRetryDelayMsFor(loadErrorInfo(error, errorCount = 1)),
            )
        }
    }

    @Test
    fun loadPolicyAppliesCappedExponentialBackoffWithDeterministicJitter() {
        val livePolicy = LanternLoadErrorHandlingPolicy(isLive = true)
        val error = SocketTimeoutException("timeout")

        val info1 = loadErrorInfo(error, errorCount = 1, taskId = 42L)
        val info2 = loadErrorInfo(error, errorCount = 2, taskId = 42L)
        val info3 = loadErrorInfo(error, errorCount = 3, taskId = 42L)
        val info4 = loadErrorInfo(error, errorCount = 4, taskId = 42L)
        val info10 = loadErrorInfo(error, errorCount = 10, taskId = 42L)

        val d1 = livePolicy.getRetryDelayMsFor(info1)
        val d1Repeat = livePolicy.getRetryDelayMsFor(info1)
        val d2 = livePolicy.getRetryDelayMsFor(info2)
        val d3 = livePolicy.getRetryDelayMsFor(info3)
        val d4 = livePolicy.getRetryDelayMsFor(info4)
        val d10 = livePolicy.getRetryDelayMsFor(info10)

        assertEquals(d1, d1Repeat)
        assertTrue(d1 in 500L..625L)
        assertTrue(d2 in 1_000L..1_250L)
        assertTrue(d3 in 2_000L..2_250L)
        assertTrue(d4 in 3_750L..4_000L)
        assertEquals(C.TIME_UNSET, d10)
        assertTrue(d1 < d2 && d2 < d3 && d3 < d4)
    }

    @Test
    fun reconnectManagerDetectsBehindLiveWindowAndCapsAtTwoSnapsThenBoundedRetries() {
        val manager = StreamReconnectManager()
        val directBehind = BehindLiveWindowException()
        val exoBehind =
            ExoPlaybackException.createForSource(
                BehindLiveWindowException(),
                PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
            )

        assertTrue(manager.isBehindLiveWindowError(directBehind))
        assertTrue(manager.isBehindLiveWindowError(exoBehind))
        assertFalse(manager.isBehindLiveWindowError(SocketTimeoutException("timeout")))
        assertFalse(manager.isBehindLiveWindowError(null))

        // Up to 2 silent live-edge snaps before counting as full reconnects
        assertEquals(RecoveryAction.SeekLiveEdge, manager.onError(exoBehind, isLive = true))
        assertEquals(0, manager.reconnectAttempts)
        assertEquals(1, manager.liveEdgeSnapCount)

        assertEquals(RecoveryAction.SeekLiveEdge, manager.onError(directBehind, isLive = true))
        assertEquals(0, manager.reconnectAttempts)
        assertEquals(2, manager.liveEdgeSnapCount)

        // 3rd BehindLiveWindow transitions into bounded SilentReconnect attempts (1..3)
        val a1 = manager.onError(exoBehind, isLive = true) as RecoveryAction.SilentReconnect
        assertEquals(1, a1.attempt)
        assertEquals(3, a1.maxAttempts)
        assertTrue(a1.seekToLiveEdge)
        assertTrue(a1.delayMs in 750L..825L)

        val a2 = manager.onError(exoBehind, isLive = true) as RecoveryAction.SilentReconnect
        assertEquals(2, a2.attempt)
        assertEquals(3, a2.maxAttempts)
        assertTrue(a2.seekToLiveEdge)
        assertTrue(a2.delayMs in 1_800L..1_980L)

        val a3 = manager.onError(exoBehind, isLive = true) as RecoveryAction.SilentReconnect
        assertEquals(3, a3.attempt)
        assertEquals(3, a3.maxAttempts)
        assertTrue(a3.seekToLiveEdge)
        assertTrue(a3.delayMs in 4_000L..4_400L)

        // Never infinite: subsequent errors yield FailoverOrFail
        assertEquals(RecoveryAction.FailoverOrFail, manager.onError(exoBehind, isLive = true))
        assertEquals(RecoveryAction.FailoverOrFail, manager.onError(SocketTimeoutException(), isLive = true))
        assertTrue(manager.isExhausted)
    }

    @Test
    fun reconnectManagerVodDoesNotSeekLiveEdgeAndResetsAfterThirtySecondsHealthy() {
        val manager = StreamReconnectManager()
        val ioErr = SocketTimeoutException("read timeout")

        val a1 = manager.onError(ioErr, isLive = false) as RecoveryAction.SilentReconnect
        assertEquals(1, a1.attempt)
        assertEquals(3, a1.maxAttempts)
        assertFalse(a1.seekToLiveEdge)
        assertTrue(a1.delayMs in 750L..825L)

        // Under 30_000ms does NOT reset counters
        manager.onHealthyPlayback(29_999L)
        assertEquals(1, manager.reconnectAttempts)

        val a2 = manager.onError(ioErr, isLive = false) as RecoveryAction.SilentReconnect
        assertEquals(2, a2.attempt)
        assertFalse(a2.seekToLiveEdge)

        // >= 30_000ms resets counters cleanly
        manager.onHealthyPlayback(30_000L)
        assertEquals(0, manager.reconnectAttempts)
        assertEquals(0, manager.liveEdgeSnapCount)
        assertFalse(manager.isExhausted)

        val resetA1 = manager.onError(BehindLiveWindowException(), isLive = false) as RecoveryAction.SilentReconnect
        assertEquals(1, resetA1.attempt)
        assertFalse(resetA1.seekToLiveEdge)
    }

    @Test
    fun watchdogBufferingThresholdsMatchLiveAndVodLevels() {
        assertEquals(12_000L, PlaybackWatchdog.bufferingThresholdMs(isLive = true, bufferLevel = 0))
        assertEquals(16_000L, PlaybackWatchdog.bufferingThresholdMs(isLive = true, bufferLevel = 1))
        assertEquals(22_000L, PlaybackWatchdog.bufferingThresholdMs(isLive = true, bufferLevel = 2))
        assertEquals(28_000L, PlaybackWatchdog.bufferingThresholdMs(isLive = true, bufferLevel = 3))

        assertEquals(20_000L, PlaybackWatchdog.bufferingThresholdMs(isLive = false, bufferLevel = 0))
        assertEquals(26_000L, PlaybackWatchdog.bufferingThresholdMs(isLive = false, bufferLevel = 1))
        assertEquals(32_000L, PlaybackWatchdog.bufferingThresholdMs(isLive = false, bufferLevel = 2))
        assertEquals(40_000L, PlaybackWatchdog.bufferingThresholdMs(isLive = false, bufferLevel = 3))
    }

    @Test
    fun watchdogDetectsLiveBufferingStallSoftResyncThenReconnect() {
        val watchdog = PlaybackWatchdog()

        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 1_000L,
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true,
                isPlaying = false,
                currentPositionMs = 0L,
                isLive = true,
                bufferLevel = 0,
            ),
        )
        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 12_999L,
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true,
                isPlaying = false,
                currentPositionMs = 0L,
                isLive = true,
                bufferLevel = 0,
            ),
        )

        // First live buffering stall >= 12s triggers SoftLiveResync
        assertEquals(
            WatchdogAction.SoftLiveResync,
            watchdog.evaluate(
                nowMs = 13_000L,
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true,
                isPlaying = false,
                currentPositionMs = 0L,
                isLive = true,
                bufferLevel = 0,
            ),
        )

        // Still buffering at level 1 -> waits 16s before escalating to TriggerReconnect
        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 28_999L,
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true,
                isPlaying = false,
                currentPositionMs = 0L,
                isLive = true,
                bufferLevel = 1,
            ),
        )
        assertEquals(
            WatchdogAction.TriggerReconnect,
            watchdog.evaluate(
                nowMs = 29_000L,
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true,
                isPlaying = false,
                currentPositionMs = 0L,
                isLive = true,
                bufferLevel = 1,
            ),
        )
    }

    @Test
    fun watchdogVodBufferingTriggersReconnectWithoutSoftLiveResync() {
        val watchdog = PlaybackWatchdog()

        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 0L,
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true,
                isPlaying = false,
                currentPositionMs = 5_000L,
                isLive = false,
                bufferLevel = 0,
            ),
        )
        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 19_999L,
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true,
                isPlaying = false,
                currentPositionMs = 5_000L,
                isLive = false,
                bufferLevel = 0,
            ),
        )
        assertEquals(
            WatchdogAction.TriggerReconnect,
            watchdog.evaluate(
                nowMs = 20_000L,
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true,
                isPlaying = false,
                currentPositionMs = 5_000L,
                isLive = false,
                bufferLevel = 0,
            ),
        )
    }

    @Test
    fun watchdogDetectsFrozenLivePlaybackAndIgnoresPausedOrVodPlayback() {
        val watchdog = PlaybackWatchdog()

        // Live advancing normally -> None
        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 1_000L,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                isPlaying = true,
                currentPositionMs = 10_000L,
                isLive = true,
                bufferLevel = 0,
            ),
        )
        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 5_000L,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                isPlaying = true,
                currentPositionMs = 14_000L,
                isLive = true,
                bufferLevel = 0,
            ),
        )

        // Position stalls at 14_000ms for 11_999ms -> None
        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 16_999L,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                isPlaying = true,
                currentPositionMs = 14_000L,
                isLive = true,
                bufferLevel = 0,
            ),
        )

        // At 12_000ms frozen -> SoftLiveResync
        assertEquals(
            WatchdogAction.SoftLiveResync,
            watchdog.evaluate(
                nowMs = 17_000L,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                isPlaying = true,
                currentPositionMs = 14_000L,
                isLive = true,
                bufferLevel = 0,
            ),
        )

        // Remains frozen for another 12_000ms -> TriggerReconnect
        assertEquals(
            WatchdogAction.TriggerReconnect,
            watchdog.evaluate(
                nowMs = 29_000L,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                isPlaying = true,
                currentPositionMs = 14_000L,
                isLive = true,
                bufferLevel = 0,
            ),
        )

        // Paused live stream never triggers frozen detection
        watchdog.reset()
        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 1_000L,
                playbackState = Player.STATE_READY,
                playWhenReady = false,
                isPlaying = false,
                currentPositionMs = 14_000L,
                isLive = true,
                bufferLevel = 0,
            ),
        )
        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 20_000L,
                playbackState = Player.STATE_READY,
                playWhenReady = false,
                isPlaying = false,
                currentPositionMs = 14_000L,
                isLive = true,
                bufferLevel = 0,
            ),
        )

        // VOD stationary position in STATE_READY does not trigger live freeze watchdog
        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 21_000L,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                isPlaying = true,
                currentPositionMs = 14_000L,
                isLive = false,
                bufferLevel = 0,
            ),
        )
        assertEquals(
            WatchdogAction.None,
            watchdog.evaluate(
                nowMs = 40_000L,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                isPlaying = true,
                currentPositionMs = 14_000L,
                isLive = false,
                bufferLevel = 0,
            ),
        )
    }
}
