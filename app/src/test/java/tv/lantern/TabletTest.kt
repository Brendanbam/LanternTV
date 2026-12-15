package tv.lantern

import android.graphics.*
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
                a.go(page)
                idle()
                val v = a.window.decorView
                val bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
                v.draw(Canvas(bitmap))
                File(dir, "$prefix-$name.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                unique.add(File(dir, "$prefix-$name.png").readBytes().contentHashCode())
                bitmap.recycle()
            }
        assertEquals(7, unique.size)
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
        ctrl.pause().stop().destroy()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi")
class TabletTest : Capture() {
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
