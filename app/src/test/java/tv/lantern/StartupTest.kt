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
    fun largeHomeRefreshLeavesCallerFreeAndLimitsRows() = runBlocking {
        val caller = Thread.currentThread()
        val gate = CountDownLatch(1)
        val started = CompletableDeferred<Unit>()
        val rows = async {
            computeLibraryResult {
                assertNotSame(caller, Thread.currentThread())
                started.complete(Unit)
                assertTrue(gate.await(5, TimeUnit.SECONDS))
                val movies = (1..500).map { Item("Film number $it", "movie/$it", 0, addedAt = it.toLong()) }
                val show = Item("Episode", "series", 0, show = "Test series")
                buildHomeShelves(movies + movies + show + Item("News", "live", 0, live = true))
            }
        }
        try {
            withTimeout(5000) { started.await() }
        } finally {
            gate.countDown()
        }
        val result = rows.await()
        assertEquals((500L downTo 487L).toList(), result.movies.map { it.addedAt })
        assertEquals(listOf("Test series"), result.shows.map { it.show })
    }

    @Test
    fun blockedSavedGuideDoesNotHoldUpOtherStartupResults() = runBlocking {
        val gate = CountDownLatch(1)
        try {
            val guide = async { startupRead(200) { gate.await(10, TimeUnit.SECONDS) } }
            val live = async { startupRead(3000) { "channels" } }
            assertNull(guide.await())
            assertEquals("channels", live.await())
            assertTrue(isActive)
        } finally {
            gate.countDown()
        }
    }

    @Test
    fun skippingStartupCacheInterruptsWorkerAndKeepsParentActive() = runBlocking {
        val started = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val cache = async(Dispatchers.IO) {
            startupRead(8000) {
                started.countDown()
                try { Thread.sleep(10000) } finally { stopped.countDown() }
            }
        }
        assertTrue(started.await(3, TimeUnit.SECONDS))
        cache.cancelAndJoin()
        assertTrue(stopped.await(2, TimeUnit.SECONDS))
        assertTrue(isActive)
    }

    @Test
    fun staleGuideCannotReplaceCurrentAccountGuide() {
        val dir = org.robolectric.RuntimeEnvironment.getApplication().cacheDir
        val target = java.io.File(dir, "startup-guide")
        val temp = java.io.File(dir, "startup-guide.part")
        val xml = """<tv><programme channel="abc.us" start="20261221180000Z" stop="20261221190000Z"><title>News</title></programme></tv>"""
        try {
            target.writeText("current guide")
            val error = runCatching {
                GuideSync.replace(temp, target, xml.byteInputStream(),
                    java.time.Instant.parse("2026-12-21T18:30:00Z").toEpochMilli()) {
                    error("stale session")
                }
            }.exceptionOrNull()
            assertEquals("stale session", error?.message)
            assertEquals("current guide", target.readText())
            assertFalse(temp.exists())
        } finally {
            target.delete()
            temp.delete()
        }
    }

    @Test
    fun libraryEffectKeysNeverWalkTheContents() {
        val huge = object : AbstractList<Int>() {
            override val size = 100_000
            override fun get(index: Int): Int = error("UI key traversed library")
        }
        assertEquals(LibraryKey(huge), LibraryKey(huge))
        assertNotEquals(LibraryKey(huge), LibraryKey(List(2) { it }))
        assertEquals(System.identityHashCode(huge), LibraryKey(huge).hashCode())
    }

    @Test
    fun concurrentLibraryUpdatesKeepBothSectionsAndDiscardDismissedEpisodes() {
        val ctrl = org.robolectric.Robolectric.buildActivity(Main::class.java).setup()
        val a = ctrl.get()
        try {
            val api = Xtream(Account.parse("https://example.invalid", "", "u", "p"))
            val movie = Item("Movie", "", 0, version = "movie")
            val series = Item("Show", "", 0, show = "Show", seriesId = "1", version = "series")
            a.provider = api
            a.p.catalog = emptyList()
            runBlocking {
                val movies = async { a.mergeSection(api, false, CatalogLoad(listOf(movie), 0)) }
                val shows = async { a.mergeSection(api, true, CatalogLoad(listOf(series), 0)) }
                movies.await()
                shows.await()
                assertEquals(setOf(movie, series), a.p.catalog.toSet())
                val before = a.p.catalog
                a.mergeSection(api, true, CatalogLoad(listOf(series), 0))
                assertSame(before, a.p.catalog)
                val request = a.episodeRequest
                a.dismissPendingSeries()
                assertFalse(a.replaceEpisodes(api, series, emptyList(), request))
                assertSame(before, a.p.catalog)
            }
        } finally {
            ctrl.pause().stop().destroy()
        }
    }

    @Test
    fun timedOutWorkerIsInterrupted() {
        val stopped = CountDownLatch(1)
        val failure = runCatching {
            runBlocking {
                boundedRead(500) {
                    try {
                        Thread.sleep(10000)
                    } finally {
                        stopped.countDown()
                    }
                }
            }
        }.exceptionOrNull()
        assertTrue(failure is java.net.SocketTimeoutException)
        assertTrue(stopped.await(2, TimeUnit.SECONDS))
    }

    @Test
    fun sameTitleShowsAndNetworkPollingStayIndependent() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val playback = Playback(ctx, scope)
        val tv = Television(playback)
        try {
            val first = Item("Pilot", "", 0, show = "Same", parentSeriesId = "1", version = "acct:episode:7", episode = 1)
            val other = first.copy(parentSeriesId = "2", version = "acct:episode:8")
            val next = first.copy(episode = 2, version = "acct:episode:9")
            playback.catalog = listOf(first, other, next)
            assertEquals(next, playback.next(first))
            assertNull(playback.next(other))
            assertEquals(first.seriesKey, first.copy(seriesId = "1", parentSeriesId = "", version = "acct:series:1").seriesKey)
            for (protocol in CastProtocol.values()) {
                val receiver = NetworkReceiver("id", "Living room", protocol, "", "")
                tv.activeNetworkReceiver = receiver
                playback.destination = receiver.name
                repeat(8) { tv.poll() }
                assertSame(receiver, tv.activeNetworkReceiver)
                assertEquals(receiver.name, playback.destination)
            }
        } finally {
            playback.destination = ""
            tv.close()
            scope.cancel()
        }
    }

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
    fun notificationWaitsForChannelsAndDeniedAlarmsStayUnset() {
        val ctrl = org.robolectric.Robolectric.buildActivity(Main::class.java).setup()
        val a = ctrl.get()
        val looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        try {
            repeat(80) {
                if (!a.initialized) {
                    Thread.sleep(15)
                    looper.idleFor(50, TimeUnit.MILLISECONDS)
                }
            }
            assertTrue(a.initialized)
            val channels = a.channels
            a.channels = emptyList()
            a.sectionsLoading = setOf("live")
            a.pendingReminder = "Game" to channels.first().title
            looper.idleFor(500, TimeUnit.MILLISECONDS)
            assertNotNull(a.pendingReminder)
            a.channels = channels
            a.sectionsLoading = emptySet()
            looper.idleFor(500, TimeUnit.MILLISECONDS)
            assertNull(a.pendingReminder)
            assertEquals(0, a.page)
            assertTrue(a.full)
            val app = org.robolectric.RuntimeEnvironment.getApplication()
            org.robolectric.Shadows.shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            val start = System.currentTimeMillis() + 600000
            val failed = runCatching { GameReminderManager.toggle(app, a.p, "Game", "TV", start) }
            assertTrue(failed.isFailure)
            assertFalse(GameReminderManager.isReminded(a.p, "Game", start))
        } finally {
            ctrl.pause().stop().destroy()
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
