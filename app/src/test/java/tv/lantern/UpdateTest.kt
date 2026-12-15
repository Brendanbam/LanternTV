package tv.lantern

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateTest {
    @Test
    fun channelFilter() {
        val list =
            playlist(
                """#EXTM3U
#EXTINF:-1 tvg-country="GB" group-title="US",NonUS
https://example.invalid/1
#EXTINF:-1 tvg-id="abc.us",American
https://example.invalid/2
#EXTINF:-1 group-title="US | Sports",Sports
https://example.invalid/3
#EXTINF:-1,Unknown
https://example.invalid/4
#EXTINF:-1 tvg-country="CA,US",Both
https://example.invalid/5
#EXTINF:-1 tvg-country="AU",USA: International
https://example.invalid/6
"""
                    .byteInputStream()
            )
        assertEquals(listOf("American", "Sports", "Both"), list.map { it.title })
    }

    @Test
    fun titleFilter() {
        val f = File.createTempFile("vod", ".json")
        try {
            f.writeText(
                """[
 {"country":"US","title":"A","version":"a","url":"https://example.invalid/a"},
 {"country":"UK","title":"B"},
 {"title":"Unknown"},
 {"show":"Series","season":1,"episode":1,"title":"Pilot","origin_country":["CA","US"],"version":"a","url":"https://example.invalid/b"},
 {"show":"Series","season":1,"episode":2,"title":"Two","origin_country":["CA"]}
 ]"""
            )
            assertEquals(listOf("A", "Pilot"), FileCatalog(f).titles().map { it.title })
        } finally {
            f.delete()
        }
    }

    @Test
    fun refresh() {
        val now = 1800000000000L
        assertTrue(due(now, now - PERIOD, now - PERIOD))
        assertFalse(due(now, now - 1000, now - 1000))
        assertFalse(due(now, now - PERIOD, now - 2000))
        val dest = File.createTempFile("guide", "xml")
        val temp = File(dest.path + ".part")
        try {
            val data =
                """<tv><programme channel="A" start="20261214100000 +0000" stop="20261214120000 +0000"><title>Game</title></programme></tv>"""
            val clock = java.time.Instant.parse("2026-12-14T10:05:00Z").toEpochMilli()
            assertEquals(
                "Game",
                GuideSync.replace(temp, dest, data.byteInputStream(), clock)["A"]!!.first().name,
            )
            assertTrue(
                runCatching { GuideSync.replace(temp, dest, "<tv/>".byteInputStream(), clock) }
                    .isFailure
            )
            assertEquals(data, dest.readText())
        } finally {
            dest.delete()
            temp.delete()
        }
    }

    @Test
    fun scores() {
        val fixture =
            JSONObject(
                """{"events":[{"id":"1","shortName":"Away @ Home","status":{"type":{"state":"in"}}}]}"""
            )
        assertTrue(games(fixture).single().live)
        val box =
            gameStats(
                JSONObject(
                    """{"header":{"competitions":[{"competitors":[{"team":{"abbreviation":"A"},"score":"17"}]}]},"boxscore":{"teams":[{"team":{"displayName":"A"},"statistics":[{"label":"Yards","displayValue":"100"}]}],"players":[{"team":{"abbreviation":"A"},"statistics":[{"labels":["YDS"],"athletes":[{"athlete":{"displayName":"Sample"},"stats":["75"]}]}]}]}}"""
                )
            )
        assertEquals("100", box.teams.last().values)
        assertEquals("YDS 75", box.players.last().values)
    }

    @Test
    fun providerBookmarksAndResumeSurviveOutsideTheLoadedCategory() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val playback =
            Playback(
                context,
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            )
        val a = Account.parse("https://example.invalid", "", "testuser", "secretpass")
        val m = Item("A movie", a.media("movie", "7", "mp4"), 0, version = "${a.key}:vod:7:mp4:1")
        val library = LibraryState(playback)
        library.toggle(m, a)
        library.started(m, a)
        playback.save("p" + m.id, 15_000L)
        val reloaded = LibraryState(playback)
        assertEquals(m.id, reloaded.bookmarks(emptyList(), a).single().id)
        assertEquals(m.url, reloaded.continuing(emptyList(), a).single().url)
        assertFalse(playback.prefs.all.toString().contains("secretpass"))
        assertTrue(reloaded.bookmarks(emptyList(), null).isEmpty())
        reloaded.toggle(m, a)
        assertFalse(library.saved(m, a))
    }

    @Test
    fun statsKeepPlayer() {
        val ctrl = org.robolectric.Robolectric.buildActivity(Main::class.java).setup()
        val a = ctrl.get()
        fun idle() {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(100, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        repeat(20) {
            if (!a.initialized) {
                Thread.sleep(25)
                idle()
            }
        }
        a.go(0)
        idle()
        val original = a.p.player
        assertNotNull(original)
        val calls = java.util.concurrent.atomic.AtomicInteger()
        a.sportsReader = { _, _ ->
            calls.incrementAndGet()
            JSONObject(
                """{"events":[{"id":"1","shortName":"Away @ Home","status":{"type":{"state":"in","shortDetail":"2nd quarter"}}}]}"""
            )
        }
        a.statsOpen = true
        repeat(5) {
            idle()
            Thread.sleep(15)
        }
        assertEquals(1, calls.get())
        assertSame(original, a.p.player)
        a.statsOpen = false
        idle()
        assertSame(original, a.p.player)
        ctrl.pause().stop().destroy()
    }
}
