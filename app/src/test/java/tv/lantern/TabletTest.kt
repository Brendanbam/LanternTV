package tv.lantern

import android.graphics.*
import androidx.activity.compose.setContent
import android.os.Looper
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi")
abstract class Capture {
    private fun idle(ms: Long = 250) =
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    fun runTablet(prefix: String) {
        val ctrl = Robolectric.buildActivity(Main::class.java).setup()
        val a = ctrl.get()
        repeat(30) {
            if (!a.initialized) {
                Thread.sleep(20)
                idle(50)
            }
        }
        assertTrue(a.initialized)
        val p = a.p
        assertEquals(HOME_PAGE, a.page)
        assertEquals("Sports One", p.current.title)
        assertNull(p.player)
        a.libraryState.toggle(p.catalog.first(), null)
        val dir = File("build/captures").apply { mkdirs() }
        if (prefix == "Large") {
            p.save("largeMenus", true)
            idle(100)
        }
        p.save("dadMode", true) // Legacy preference must not hide navigation.
        p.save("spoilerFree", true)
        p.save("hideScores", true)
        assertTrue(a.scoresHidden())
        a.toggleScores()
        assertFalse(a.scoresHidden())
        p.save("startup", "Movies")
        assertEquals(1, a.preferredStart())
        p.save("startup", "Last screen")
        assertNull(a.preferredStart())
        val unique = mutableSetOf<Int>()
        listOf(
                HOME_PAGE to "Home",
                LIST_PAGE to "MyList",
                SPORTS_PAGE to "Sports",
                0 to "Live",
                1 to "Movies",
                2 to "Shows",
                3 to "Settings",
            )
            .forEach { (page, name) ->
                if (page == 2) a.show = ""
                if (page == SPORTS_PAGE) {
                    val day = java.time.LocalDate.now().plusDays(1)
                    a.scheduleCache[day] = listOf(
                        Match("NHL", "Detroit Red Wings at Toronto Maple Leafs",
                            listOf(Side("Detroit Red Wings", "DET"), Side("Toronto Maple Leafs", "TOR")),
                            "pre", "5:00 PM", day.atTime(17, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                            listOf("ESPN+", "DSN"), "example-hockey"))
                    p.save("team:Detroit Red Wings", true)
                }
                a.go(page)
                idle(if (page == SPORTS_PAGE) 450 else 250)
                assertEquals(page, a.page)
                val v = a.window.decorView
                val bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
                v.draw(Canvas(bitmap))
                val outFile = File(dir, "$prefix-$name.png")
                outFile.outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                assertTrue("$prefix-$name.png should be non-empty", outFile.exists() && outFile.length() > 0L)
                unique.add(outFile.readBytes().contentHashCode())
                bitmap.recycle()
            }
        assertEquals(7, unique.size)
        if (prefix == "Tablet" || prefix == "Phone") {
            fun snapshot(name: String) {
                idle(450)
                val v = a.window.decorView
                val bm = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
                v.draw(Canvas(bm))
                File(dir, "$prefix-$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bm.recycle()
            }
            a.go(1)
            a.detail = p.catalog.first()
            snapshot("MovieDetails")
            a.go(2)
            a.openSeries(p.catalog.first { it.show.isNotBlank() })
            snapshot("Episodes")
            a.watch(p.catalog.first(), 0)
            snapshot("Player")
            a.go(3)
            idle()
        }
        if (prefix == "Large") {
            p.save("size", "Extra large")
            a.watch(p.catalog.first(), 0)
            idle()
            val root = a.window.decorView
            val subtitles =
                root.findViewById<androidx.media3.ui.SubtitleView>(
                    androidx.media3.ui.R.id.exo_subtitles
                )
            assertNotNull(subtitles)
            val cue =
                androidx.media3.common.text.Cue.Builder().setText("[Soft pulsing tone]").build()
            subtitles.setCues(listOf(cue))
            idle(50)
            val frame = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(frame))
            File(dir, "Large-Caption.png").outputStream().use {
                frame.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            frame.recycle()
            a.go(3)
            idle()
        }
        val m = p.catalog.first()
        p.current = m
        p.length = 48000
        p.seekable = true
        p.position = 12000
        p.checkpoint()
        assertEquals(12000L, p.progress(m))
        p.save("intro" + m.id, "10000,15000")
        val span = p.active()!!.second
        p.skip(span)
        assertEquals(15000L, p.position)
        p.undoSkip()
        assertEquals(10000L, p.position)
        assertNull(p.active())
        val e = p.catalog.first { it.episode == 2 && it.season == 2 }
        assertEquals("Night Watch", p.next(e)?.title)
        p.current = e
        p.cancelled = false
        p.ended()
        assertEquals(8, p.counter)
        p.deadline = 0
        p.tick()
        assertEquals("Night Watch", p.current.title)
        p.release()
        p.current = e
        p.finished = false
        p.ended()
        p.cancelled = true
        p.counter = 0
        p.deadline = 0
        p.tick()
        assertEquals(e, p.current)
        // Drive the same handoff boundary as the Cast adapter, without a receiver.
        p.start(m, 12300)
        p.destination = "Connecting"
        p.handOff()
        assertNull(p.player)
        p.returnToTablet(true)
        assertNotNull(p.player)
        assertEquals(12300L, p.position)
        p.destination = "TV"
        p.handOff()
        p.returnToTablet(true, 23400)
        assertEquals(23400L, p.position)
        assertNotNull(p.player)
        p.destination = "TV"
        p.handOff()
        p.returnToTablet(false, 24700)
        assertNull(p.player)
        assertTrue(p.failed)
        assertEquals(24700L, p.position)
        if (prefix == "Tablet" || prefix == "Phone") {
            a.go(3)
            val start = a.clock - a.clock % 1800000L
            a.programs = a.channels.associate { channel ->
                channel.channel to listOf(
                    Program(start, start + 3600000L, channel.now),
                    Program(start + 3600000L, start + 7200000L, channel.next),
                )
            }
            a.setContent { a.TvGuideGrid(a.channels) {} }
            idle(450)
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            assertTrue(dialog.isShowing)
            val root = requireNotNull(dialog.window).decorView
            val frame = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(frame))
            File(dir, "$prefix-Guide.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
            frame.recycle()

            // Only one movie has been opened. Other results come from credits and provider data.
            val first = Item("The Color of Money (MULTI) (1986)", "one", 0)
            p.catalog = listOf(first, Item("Top Gun (1986)", "two", 0),
                Item("Mission: Impossible (1996)", "three", 0, castNames = listOf("Tom Cruise")),
                Item("Another movie", "four", 0))
            a.vodDetailsCache[first.id] = VodDetails(cast = listOf("Tom Cruise"))
            a.creditCache["tom cruise|false"] = Credits(setOf(Credit("topgun", 1986, false)))
            a.searchInitialQuery = "Tom Cruise"
            a.setContent { a.Finder {} }
            idle(350)
            repeat(12) { Thread.sleep(40); idle(100) }
            val finder = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            assertTrue(finder.isShowing)
            val results = requireNotNull(finder.window).decorView
            val image = Bitmap.createBitmap(results.width, results.height, Bitmap.Config.ARGB_8888)
            results.draw(Canvas(image))
            File(dir, "$prefix-Actor.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
        ctrl.pause().stop().destroy()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi")
class TabletTest : Capture() {
    @Test
    fun recommendationsUseGenresAndExcludeWatchedTitles() {
        val seen = Item("One", "one", 0, genre = "Drama, Action")
        val match = Item("Two", "two", 0, genre = "action")
        val news = Item("Three", "three", 0, genre = "Action", live = true)
        val other = Item("Four", "four", 0, genre = "Comedy")
        val library = listOf(seen, match, news, other)
        assertTrue(moreLikeThese(library, emptyList()).isEmpty())
        assertEquals(listOf(match), moreLikeThese(library, listOf(seen)))
    }

    @Test
    fun landscape() {
        runTablet("Tablet")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp-port-mdpi")
class PortraitTest : Capture() {
    @Test
    fun portrait() {
        runTablet("Portrait")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port-mdpi")
class PhoneTest : Capture() {
    @Test
    fun phone() {
        runTablet("Phone")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi")
class LargeTextTest : Capture() {
    @Test
    fun largeText() {
        RuntimeEnvironment.setFontScale(1.35f)
        runTablet("Large")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-port-mdpi")
class CompactLargeTextTest : Capture() {
    @Test
    fun compactLargeText() {
        RuntimeEnvironment.setFontScale(1.35f)
        runTablet("Compact")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CatalogSnapshotTest {
    @Test fun reuseAcrossTabsAndInvalidateOnReplacementOrPreferenceChange() {
        val ctrl = Robolectric.buildActivity(Main::class.java).setup()
        try {
            val a = ctrl.get()
            repeat(30) {
                if (!a.initialized) {
                    Thread.sleep(20)
                    Shadows.shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
                }
            }
            assertTrue(a.initialized)
            val p = a.p
            fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
            var active: HomeCatalog? = null
            a.setContent {
                active = a.rememberHomeCatalog()
                a.Lantern()
            }
            idle()
            val original = requireNotNull(active)
            a.go(1)
            idle()
            a.go(HOME_PAGE)
            idle()
            assertSame(original, active)
            val replacement = listOf(Item("Replacement", "replacement", 0))
            p.catalog = replacement
            idle()
            assertNotSame(original, active)
            assertSame(replacement, requireNotNull(active).items)
            val refreshed = active
            val clean = p.flag("cleanTitles", true)
            p.save("cleanTitles", !clean)
            idle()
            assertNotSame(refreshed, active)
        } finally {
            ctrl.pause().stop().destroy()
        }
    }
}
