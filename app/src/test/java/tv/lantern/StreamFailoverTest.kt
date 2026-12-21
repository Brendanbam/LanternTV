package tv.lantern

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi")
class StreamFailoverTest {
    private fun liveItem(
        title: String,
        idSuffix: String,
        epgId: String = "",
    ) =
        Item(
            title = title,
            url = "https://example.invalid/$idSuffix.m3u8",
            art = 0,
            live = true,
            channel = epgId,
            version = idSuffix,
        )

    private fun idle(ms: Long = 200) =
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    @Test
    fun `matches exact normalized variants including FHD RAW and East West without confusing ESPN 2 or ESPNU`() {
        val failed = liveItem("4K| ESPN UHD", "espn_4k", epgId = "espn.us")
        val fhd = liveItem("US| ESPN FHD", "espn_fhd")
        val raw = liveItem("ESPN RAW", "espn_raw")
        val east = liveItem("ESPN East", "espn_east")
        val west = liveItem("ESPN West", "espn_west")
        val espn2 = liveItem("ESPN 2", "espn_2")
        val espn2Compact = liveItem("ESPN2", "espn2")
        val espnu = liveItem("ESPNU", "espnu")
        val espnPlus = liveItem("ESPN+", "espn_plus")
        val espnNews = liveItem("ESPN News", "espn_news")
        val cnn = liveItem("CNN HD", "cnn_hd")

        val channels = listOf(failed, espn2, espn2Compact, espnu, espnPlus, espnNews, cnn, west, east, raw, fhd)
        val alternates = StreamFailoverManager().findAlternates(failed, channels, setOf(failed.id))
        val ids = alternates.map { it.id }

        assertEquals(setOf(fhd.id, raw.id, east.id, west.id), ids.toSet())
        assertFalse("Must not confuse ESPN with ESPN 2", espn2.id in ids)
        assertFalse("Must not confuse ESPN with ESPN2", espn2Compact.id in ids)
        assertFalse("Must not confuse ESPN with ESPNU", espnu.id in ids)
        assertFalse("Must not confuse ESPN with ESPN+", espnPlus.id in ids)
        assertFalse("Must not confuse ESPN with ESPN News", espnNews.id in ids)
        assertFalse("Must not match unrelated CNN", cnn.id in ids)

        // FHD ranks first when failing from a 4K stream with equal MirrorHealth
        assertEquals(fhd.id, alternates.first().id)
    }

    @Test
    fun `ranks exact match above EPG match above affiliate and backup match`() {
        val failed = liveItem("4K| ESPN UHD", "primary", epgId = "espn.us")
        val exact = liveItem("US| ESPN FHD", "exact", epgId = "other.id")
        val epg = liveItem("Sports Feed Alt", "epg", epgId = "espn.us")
        val backup = liveItem("ESPN Backup", "backup", epgId = "")
        val blankEpg1 = liveItem("Blank One", "blank1", epgId = "")
        val blankEpg2 = liveItem("Blank Two", "blank2", epgId = "   ")

        val ranked =
            StreamFailoverManager().rankAlternates(
                failed = failed,
                channels = listOf(failed, backup, blankEpg1, blankEpg2, epg, exact),
                triedIds = setOf(failed.id),
            )

        assertEquals(listOf(exact.id, epg.id, backup.id), ranked.map { it.item.id })
        assertEquals(
            listOf(FailoverMatchTier.EXACT, FailoverMatchTier.EPG, FailoverMatchTier.AFFILIATE_BACKUP),
            ranked.map { it.tier },
        )
    }

    @Test
    fun `matches CBS WBBM affiliate bidirectionally without matching numbered subchannels`() {
        val cbs = liveItem("CBS", "cbs_main")
        val cbsWbbm = liveItem("US| CBS (WBBM) FHD", "cbs_wbbm")
        val cbsWcbs = liveItem("CBS (WCBS)", "cbs_wcbs")
        val cbs2 = liveItem("CBS 2", "cbs_2")

        val fromCbs = StreamFailoverManager().findAlternates(cbs, listOf(cbs, cbs2, cbsWbbm))
        assertEquals(listOf(cbsWbbm.id), fromCbs.map { it.id })

        val fromWbbm = StreamFailoverManager().findAlternates(cbsWbbm, listOf(cbsWbbm, cbs2, cbs, cbsWcbs))
        assertEquals(setOf(cbs.id, cbsWcbs.id), fromWbbm.map { it.id }.toSet())
        assertFalse(cbs2.id in fromWbbm.map { it.id })

        // Numbered channel backups only match that numbered channel
        val espn2 = liveItem("ESPN 2", "espn2")
        val espn2Backup = liveItem("ESPN 2 Backup", "espn2_bkp")
        val espnMain = liveItem("ESPN", "espn_main")
        val forEspn2 = StreamFailoverManager().findAlternates(espn2, listOf(espn2, espnMain, espn2Backup))
        assertEquals(listOf(espn2Backup.id), forEspn2.map { it.id })
    }

    @Test
    fun `prefers higher MirrorHealth score and prefers FHD or HD over 4K on 4K failure`() {
        val ctx = RuntimeEnvironment.getApplication()
        val health = MirrorHealth(ctx)
        val failed4k = liveItem("4K| ESPN UHD", "espn_4k_a")
        val another4k = liveItem("UK| ESPN 4K", "espn_4k_b")
        val hd = liveItem("US| ESPN HD", "espn_hd")
        val fhd = liveItem("US| ESPN FHD", "espn_fhd")
        val degradedExact = liveItem("CA| ESPN FHD", "espn_degraded")

        listOf(failed4k, another4k, hd, fhd, degradedExact).forEach { health.reset(it.id) }

        // Equal health: FHD > HD > 4K when failing over from 4K
        val equalHealth =
            StreamFailoverManager().findAlternates(
                failed4k,
                listOf(failed4k, another4k, hd, fhd),
                health = health,
            )
        assertEquals(listOf(fhd.id, hd.id, another4k.id), equalHealth.map { it.id })

        // Higher MirrorHealth wins over tie-breaker; degraded (-3) drops to bottom
        health.recordSuccess(hd.id) // +2
        health.recordSuccess(hd.id) // +4
        health.recordFailure(degradedExact.id) // -3
        val healthRanked =
            StreamFailoverManager().findAlternates(
                failed4k,
                listOf(failed4k, degradedExact, another4k, fhd, hd),
                health = health,
            )
        assertEquals(listOf(hd.id, fhd.id, another4k.id, degradedExact.id), healthRanked.map { it.id })

        // pickBestMirror switches away from failing 4K mirror to reliable FHD mirror
        health.recordFailure(failed4k.id)
        val picked = pickBestMirror(failed4k, listOf(failed4k, another4k, fhd), health, enabled = true)
        assertEquals(hd.id, StreamFailoverManager().findAlternates(failed4k, listOf(failed4k, hd, fhd), health = health).first().id)
        assertEquals(fhd.id, picked.id)
    }

    @Test
    fun `enforces strict maxAutoFailoverHops cap and never loops infinitely`() {
        val manager = StreamFailoverManager(maxAutoFailoverHops = 3)
        val ch0 = liveItem("4K| ESPN UHD", "hop0")
        val ch1 = liveItem("US| ESPN FHD", "hop1")
        val ch2 = liveItem("US| ESPN HD", "hop2")
        val ch3 = liveItem("ESPN RAW", "hop3")
        val ch4 = liveItem("ESPN East", "hop4")
        val ch5 = liveItem("ESPN Backup", "hop5")
        val channels = listOf(ch0, ch1, ch2, ch3, ch4, ch5)

        manager.startSession(ch0)
        assertTrue(manager.canAutoFailover)
        assertEquals(3, manager.remainingAutoHops)

        val hop1 = manager.nextBackup(ch0, channels)
        assertNotNull(hop1)
        assertEquals(1, manager.autoFailoverHops)

        val hop2 = manager.nextBackup(hop1!!, channels)
        assertNotNull(hop2)
        assertEquals(2, manager.autoFailoverHops)

        val hop3 = manager.nextBackup(hop2!!, channels)
        assertNotNull(hop3)
        assertEquals(3, manager.autoFailoverHops)
        assertFalse(manager.canAutoFailover)
        assertEquals(0, manager.remainingAutoHops)

        // Hop 4 MUST stop cleanly even though ch4 and ch5 are untried
        val hop4 = manager.nextBackup(hop3!!, channels)
        assertNull(hop4)
        assertEquals(3, manager.autoFailoverHops)

        // All visited feeds are distinct (no cycle)
        assertEquals(4, manager.triedIds.size)

        // Manual backup remains available even after auto-failover stops!
        val manual = manager.findManualBackup(hop3, channels)
        assertNotNull(manual)
        assertTrue(manual!!.id in setOf(ch4.id, ch5.id))

        // Manual switch resets auto hop budget for the newly chosen stream
        manager.recordManualSwitch(hop3, manual)
        assertTrue(manager.canAutoFailover)
        assertEquals(0, manager.autoFailoverHops)
    }

    @Test
    fun `never revisits tried feeds when only two mirrors exist and ignores non-live items`() {
        val manager = StreamFailoverManager(maxAutoFailoverHops = 3)
        val ch0 = liveItem("US| HBO FHD", "hbo_0")
        val ch1 = liveItem("UK| HBO HD", "hbo_1")
        val vod = Item("HBO", "https://example.invalid/vod.mp4", 0, live = false, version = "vod")
        val channels = listOf(ch0, ch1, vod)

        manager.startSession(ch0)
        val hop1 = manager.nextBackup(ch0, channels)
        assertEquals(ch1.id, hop1?.id)

        // Second failure must NOT loop back to ch0 or pick non-live VOD
        val hop2 = manager.nextBackup(ch1, channels)
        assertNull(hop2)

        // Stateless overload also respects hopsUsed cap and non-live guard
        assertNull(manager.nextBackup(ch0, channels, emptySet(), hopsUsed = 3))
        assertNull(manager.nextBackup(vod, channels))
        assertTrue(manager.findAlternates(vod, channels).isEmpty())
    }

    @Test
    fun `recovery overlay renders live and handoff states cleanly without infinite animations`() {
        val root = File("src/main/java/tv/lantern")
        listOf("FailoverOverlay.kt", "StreamFailover.kt").forEach { name ->
            val src = File(root, name).readText()
            assertFalse("$name must not use rememberInfiniteTransition", src.contains("rememberInfiniteTransition"))
            assertFalse("$name must not use Modifier.shadow(", src.contains(".shadow("))
        }

        val ctrl = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = ctrl.get()
        val backup = liveItem("US| ESPN FHD", "espn_fhd")

        activity.setContent {
            PlaybackRecoveryOverlay(
                channelTitle = "4K| ESPN UHD",
                isLive = true,
                isHandoffFailure = false,
                backupChannel = backup,
                onRetry = {},
                onSwitchToBackup = {},
                onBrowseChannels = {},
            )
        }
        idle(250)

        activity.setContent {
            PlaybackRecoveryOverlay(
                channelTitle = "4K| ESPN UHD",
                isLive = true,
                isHandoffFailure = true,
                statusMessage = "Check that the TV has stopped.",
                backupChannel = null,
                onRetry = {},
            )
        }
        idle(250)
    }
}
