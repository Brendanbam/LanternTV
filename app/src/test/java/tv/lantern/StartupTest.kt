package tv.lantern

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StartupTest {
    @Test
    fun timeoutDoesNotWaitForBlockedSocket() {
        val gate = CountDownLatch(1)
        try {
            val failure =
                runCatching { runBlocking { boundedRead(150) { gate.await(4, TimeUnit.SECONDS) } } }
                    .exceptionOrNull()
            assertTrue(failure is java.net.SocketTimeoutException)
            assertEquals("ready", runBlocking { boundedRead(2000) { "ready" } })
        } finally {
            gate.countDown()
        }
    }

    @Test
    fun slowLiveDoesNotBlockMovies() {
        val ctrl = org.robolectric.Robolectric.buildActivity(Main::class.java).setup()
        val a = ctrl.get()
        fun until(done: () -> Boolean) {
            repeat(100) {
                if (done()) return
                Thread.sleep(10)
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(20, TimeUnit.MILLISECONDS)
            }
            assertTrue(done())
        }
        until { a.initialized }
        a.go(3)
        val gate = CountDownLatch(1)
        val api =
            Xtream(Account.parse("example.invalid", "", "u", "p")) { url ->
                when {
                    "get_live_streams" in url -> {
                        gate.await(10, TimeUnit.SECONDS)
                        """[{"stream_id":1,"name":"US Sports","country":"US"}]"""
                    }
                    "get_vod_streams" in url ->
                        """[{"stream_id":2,"name":"Movie","country":"US"}]"""
                    else -> "[]"
                }
            }
        try {
            a.provider = api
            a.channels = emptyList()
            a.p.catalog = emptyList()
            a.loadSection(api, "live")
            a.loadSection(api, "vod")
            until { "vod" !in a.sectionsLoading }
            assertTrue("live" in a.sectionsLoading)
            assertEquals("Movie", a.p.catalog.single().title)
            a.go(1)
            gate.countDown()
            until { a.sectionsLoading.isEmpty() }
            assertEquals(1, a.page)
            assertEquals("US Sports", a.channels.single().title)
            assertNull(a.p.player)
        } finally {
            gate.countDown()
            ctrl.pause().stop().destroy()
        }
    }
}
