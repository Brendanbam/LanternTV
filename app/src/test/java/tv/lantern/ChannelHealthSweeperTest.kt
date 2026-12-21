package tv.lantern

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChannelHealthSweeperTest {
    private val context
        get() = RuntimeEnvironment.getApplication()

    private fun liveChannel(
        title: String,
        url: String,
        epgId: String = "",
        version: String = url,
    ): Item =
        Item(
            title = title,
            url = url,
            art = 0,
            live = true,
            channel = epgId,
            version = version,
        )

    @Before
    fun setUp() {
        context.getSharedPreferences(ChannelHealthSweeper.PREFS_NAME, 0).edit().clear().commit()
        context.getSharedPreferences("mirror_health", 0).edit().clear().commit()
    }

    @Test
    fun `probeClient uses expected short timeouts and disabled cache`() {
        val sweeper = ChannelHealthSweeper(context)
        assertEquals(2000, sweeper.probeClient.connectTimeoutMillis)
        assertEquals(2500, sweeper.probeClient.readTimeoutMillis)
        assertEquals(false, sweeper.probeClient.retryOnConnectionFailure)
        assertEquals(null, sweeper.probeClient.cache)
    }

    @Test
    fun `stream and image TTL caching persists across instances and expires accurately`() = runBlocking {
        val now = AtomicLong(1_000_000L)
        val probeCalls = AtomicInteger(0)
        val healthyUrl = "https://stream.example.invalid/live_ok.m3u8"
        val deadUrl = "https://stream.example.invalid/live_dead.m3u8"
        val brokenImg = "https://img.example.invalid/poster_404.jpg"

        val sweeper =
            ChannelHealthSweeper(
                context = context,
                clockMs = { now.get() },
                prober = { url ->
                    probeCalls.incrementAndGet()
                    url == healthyUrl
                },
            )

        assertTrue(sweeper.probeStream(healthyUrl))
        assertFalse(sweeper.probeStream(deadUrl))
        assertFalse(sweeper.probeImage(brokenImg))
        assertEquals(3, probeCalls.get())
        assertTrue(sweeper.isImageKnownBroken(brokenImg))

        // Re-create sweeper to verify SharedPreferences persistence
        val reloaded =
            ChannelHealthSweeper(
                context = context,
                clockMs = { now.get() },
                prober = { url ->
                    probeCalls.incrementAndGet()
                    url == healthyUrl
                },
            )

        // Advance 29 minutes: DEAD stream (30m TTL), HEALTHY stream (2h TTL), and broken image (6h TTL) still cached
        now.addAndGet(29L * 60L * 1000L)
        assertTrue(reloaded.probeStream(healthyUrl))
        assertFalse(reloaded.probeStream(deadUrl))
        assertTrue(reloaded.isImageKnownBroken(brokenImg))
        assertEquals(3, probeCalls.get())

        // Advance +2 minutes (31m total): DEAD stream expires while HEALTHY stream and broken image stay cached
        now.addAndGet(2L * 60L * 1000L)
        assertEquals(StreamHealthStatus.UNKNOWN, reloaded.getStreamStatus(deadUrl))
        assertEquals(StreamHealthStatus.HEALTHY, reloaded.getStreamStatus(healthyUrl))
        assertTrue(reloaded.isImageKnownBroken(brokenImg))
        assertFalse(reloaded.probeStream(deadUrl))
        assertEquals(4, probeCalls.get())

        // Advance to 2h01m total: HEALTHY stream expires, broken image (6h TTL) remains cached
        now.addAndGet(90L * 60L * 1000L)
        assertEquals(StreamHealthStatus.UNKNOWN, reloaded.getStreamStatus(healthyUrl))
        assertTrue(reloaded.isImageKnownBroken(brokenImg))
        assertTrue(reloaded.probeStream(healthyUrl))
        assertEquals(5, probeCalls.get())

        // Advance +4h01m (total > 6h): broken image TTL expires
        now.addAndGet(4L * 60L * 60L * 1000L + 60_000L)
        assertFalse(reloaded.isImageKnownBroken(brokenImg))
    }

    @Test
    fun `bounded LRU evicts least recently used entries from memory and SharedPreferences`() {
        val now = AtomicLong(10_000L)
        val sweeper =
            ChannelHealthSweeper(
                context = context,
                clockMs = { now.get() },
                maxCacheEntries = 3,
            )

        sweeper.markStreamDead("c1", "https://example.invalid/1.m3u8")
        now.addAndGet(10)
        sweeper.markStreamDead("c2", "https://example.invalid/2.m3u8")
        now.addAndGet(10)
        sweeper.markStreamDead("c3", "https://example.invalid/3.m3u8")
        assertEquals(3, sweeper.cacheSize())

        // Access entry 1 to promote it to MRU; entry 2 is now LRU
        now.addAndGet(10)
        assertEquals(StreamHealthStatus.DEAD, sweeper.getStreamStatus("https://example.invalid/1.m3u8"))

        // Adding entry 4 must evict entry 2
        now.addAndGet(10)
        sweeper.markStreamHealthy("c4", "https://example.invalid/4.m3u8")
        assertEquals(3, sweeper.cacheSize())
        assertEquals(StreamHealthStatus.UNKNOWN, sweeper.getStreamStatus("https://example.invalid/2.m3u8"))
        assertEquals(StreamHealthStatus.DEAD, sweeper.getStreamStatus("https://example.invalid/1.m3u8"))
        assertEquals(StreamHealthStatus.DEAD, sweeper.getStreamStatus("https://example.invalid/3.m3u8"))
        assertEquals(StreamHealthStatus.HEALTHY, sweeper.getStreamStatus("https://example.invalid/4.m3u8"))

        // Verify prefs also stay bounded across reload
        val reloaded =
            ChannelHealthSweeper(
                context = context,
                clockMs = { now.get() },
                maxCacheEntries = 3,
            )
        assertEquals(3, reloaded.cacheSize())
        assertEquals(StreamHealthStatus.UNKNOWN, reloaded.getStreamStatus("https://example.invalid/2.m3u8"))
        assertEquals(StreamHealthStatus.HEALTHY, reloaded.getStreamStatus("https://example.invalid/4.m3u8"))
    }

    @Test
    fun `http probe falls back to Range bytes 0-0 GET on 405 and 501 without downloading media`() = runBlocking {
        val observedRequests = CopyOnWriteArrayList<String>()
        val running = AtomicBoolean(true)
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val serverThread =
            Thread {
                while (running.get()) {
                    try {
                        val socket = server.accept()
                        Thread {
                            handleProbeRequest(socket, observedRequests)
                        }.start()
                    } catch (_: SocketException) {
                        break
                    }
                }
            }
        serverThread.start()

        try {
            val sweeper = ChannelHealthSweeper(context = context)
            val base = "http://127.0.0.1:${server.localPort}"

            assertTrue(sweeper.probeStream("$base/head_ok.m3u8"))
            assertTrue(sweeper.probeStream("$base/fallback_405.m3u8"))
            assertTrue(sweeper.probeStream("$base/fallback_501.m3u8"))
            assertFalse(sweeper.probeStream("$base/missing_404.m3u8"))
            assertFalse(sweeper.probeImage("$base/poster_404.jpg"))
            assertTrue(sweeper.isImageKnownBroken("$base/poster_404.jpg"))

            assertTrue(observedRequests.any { it.startsWith("HEAD /head_ok.m3u8") })
            assertFalse(observedRequests.any { it.startsWith("GET /head_ok.m3u8") })

            assertTrue(observedRequests.any { it.startsWith("HEAD /fallback_405.m3u8") })
            assertTrue(
                observedRequests.any {
                    it.startsWith("GET /fallback_405.m3u8") && "range: bytes=0-0" in it.lowercase()
                }
            )

            assertTrue(observedRequests.any { it.startsWith("HEAD /fallback_501.m3u8") })
            assertTrue(
                observedRequests.any {
                    it.startsWith("GET /fallback_501.m3u8") && "range: bytes=0-0" in it.lowercase()
                }
            )

            assertTrue(observedRequests.any { it.startsWith("HEAD /missing_404.m3u8") })
            assertFalse(observedRequests.any { it.startsWith("GET /missing_404.m3u8") })
        } finally {
            running.set(false)
            server.close()
        }
    }

    @Test
    fun `sweepInBackground skips cached channels, respects maxProbes, and caps concurrency at 3`() = runBlocking {
        val activeProbes = AtomicInteger(0)
        val maxObservedConcurrency = AtomicInteger(0)
        val probedUrls = CopyOnWriteArrayList<String>()

        val sweeper =
            ChannelHealthSweeper(
                context = context,
                prober = { url ->
                    val current = activeProbes.incrementAndGet()
                    maxObservedConcurrency.updateAndGet { prev -> maxOf(prev, current) }
                    probedUrls.add(url)
                    delay(40)
                    activeProbes.decrementAndGet()
                    !url.contains("dead")
                },
            )

        val cachedHealthy = liveChannel("Cached Healthy", "https://example.invalid/cached_ok.m3u8")
        val cachedDead = liveChannel("Cached Dead", "https://example.invalid/cached_dead.m3u8")
        val localItem = liveChannel("Local Test", "android.resource://tv.lantern/raw/sample")
        sweeper.markStreamHealthy(cachedHealthy.id, cachedHealthy.url)
        sweeper.markStreamDead(cachedDead.id, cachedDead.url)

        val uncached =
            (1..12).map { i ->
                val suffix = if (i % 4 == 0) "dead_$i" else "ok_$i"
                liveChannel("Channel $i", "https://example.invalid/$suffix.m3u8")
            }
        val duplicateOfUncached1 = liveChannel("Channel 1 Mirror", "https://example.invalid/ok_1.m3u8")

        val allChannels = listOf(cachedHealthy, cachedDead, localItem) + uncached + duplicateOfUncached1
        val job = sweeper.sweepInBackground(allChannels, this, maxProbes = 10)
        // sweepInBackground returns immediately without blocking the caller
        assertTrue(probedUrls.size <= 10)
        job.join()

        assertEquals(10, probedUrls.size)
        assertFalse(cachedHealthy.url in probedUrls)
        assertFalse(cachedDead.url in probedUrls)
        assertFalse(localItem.url in probedUrls)
        assertEquals(1, probedUrls.count { it == "https://example.invalid/ok_1.m3u8" })
        assertTrue(
            "Expected max concurrency <= 3, was ${maxObservedConcurrency.get()}",
            maxObservedConcurrency.get() in 1..3,
        )
        assertEquals(StreamHealthStatus.DEAD, sweeper.getStreamStatus("https://example.invalid/dead_4.m3u8"))
        assertEquals(StreamHealthStatus.HEALTHY, sweeper.getStreamStatus("https://example.invalid/ok_1.m3u8"))
    }

    @Test
    fun `passive feedback hooks update stream and image health immediately`() {
        val sweeper = ChannelHealthSweeper(context)
        val url = "https://example.invalid/espn.m3u8"
        val img = "https://example.invalid/espn_logo.png"

        assertEquals(StreamHealthStatus.UNKNOWN, sweeper.getStreamStatus("ch1", url))
        sweeper.markStreamDead("ch1", url)
        assertEquals(StreamHealthStatus.DEAD, sweeper.getStreamStatus("ch1", url))

        sweeper.markStreamHealthy("ch1", url)
        assertEquals(StreamHealthStatus.HEALTHY, sweeper.getStreamStatus("ch1", url))

        assertFalse(sweeper.isImageKnownBroken(img))
        sweeper.markImageBroken(img)
        assertTrue(sweeper.isImageKnownBroken(img))
    }

    @Test
    fun `filterAndOrderChannels hides dead duplicates while preserving working primary and distinct subchannels`() {
        val sweeper = ChannelHealthSweeper(context)

        val espnDead4k = liveChannel("4K| ESPN UHD", "https://example.invalid/espn_4k.m3u8", epgId = "espn.us")
        val espnWorkingFhd = liveChannel("US| ESPN FHD", "https://example.invalid/espn_fhd.m3u8", epgId = "espn.us")
        val espnBackupDead = liveChannel("ESPN Backup", "https://example.invalid/espn_bkp.m3u8")
        val espn2Dead = liveChannel("ESPN 2", "https://example.invalid/espn2.m3u8")
        val cnnUnknown = liveChannel("CNN HD", "https://example.invalid/cnn.m3u8")

        sweeper.markStreamDead(espnDead4k.id, espnDead4k.url)
        sweeper.markStreamHealthy(espnWorkingFhd.id, espnWorkingFhd.url)
        sweeper.markStreamDead(espnBackupDead.id, espnBackupDead.url)
        // ESPN 2 is standalone dead (different channel from ESPN) so it must NOT be hidden as a duplicate
        sweeper.markStreamDead(espn2Dead.id, espn2Dead.url)

        val input = listOf(espnDead4k, espn2Dead, cnnUnknown, espnWorkingFhd, espnBackupDead)
        val filtered = sweeper.filterAndOrderChannels(input, hideDeadDuplicates = true)

        assertEquals(
            listOf(cnnUnknown.id, espnWorkingFhd.id, espn2Dead.id),
            filtered.map { it.id },
        )

        // When hideDeadDuplicates = false, dead mirrors are retained and pushed to the bottom
        val unfiltered = sweeper.filterAndOrderChannels(input, hideDeadDuplicates = false)
        assertEquals(
            listOf(cnnUnknown.id, espnWorkingFhd.id, espnDead4k.id, espn2Dead.id, espnBackupDead.id),
            unfiltered.map { it.id },
        )
    }

    @Test
    fun `filterAndOrderChannels ranks working ahead of degraded ahead of standalone dead and keeps all-dead families visible`() {
        val sweeper = ChannelHealthSweeper(context)
        val mirrorHealth = MirrorHealth(context)

        val standaloneDead = liveChannel("Discovery Science", "https://example.invalid/disc_dead.m3u8")
        val cbsDegraded = liveChannel("CBS (WBBM) FHD", "https://example.invalid/cbs_deg.m3u8")
        val cbsWorking = liveChannel("CBS", "https://example.invalid/cbs_ok.m3u8")
        val hboUnknown = liveChannel("HBO", "https://example.invalid/hbo_unk.m3u8")
        val hboHealthy = liveChannel("HBO FHD", "https://example.invalid/hbo_ok.m3u8")
        val allDead1 = liveChannel("Syfy 4K", "https://example.invalid/syfy1.m3u8")
        val allDead2 = liveChannel("Syfy FHD", "https://example.invalid/syfy2.m3u8")

        sweeper.markStreamDead(standaloneDead.id, standaloneDead.url)
        sweeper.markStreamHealthy(cbsWorking.id, cbsWorking.url)
        sweeper.markStreamHealthy(hboHealthy.id, hboHealthy.url)
        sweeper.markStreamDead(allDead1.id, allDead1.url)
        sweeper.markStreamDead(allDead2.id, allDead2.url)
        mirrorHealth.recordFailure(cbsDegraded.id) // score = -3 (degraded)

        val input =
            listOf(
                standaloneDead,
                cbsDegraded,
                hboUnknown,
                allDead1,
                cbsWorking,
                hboHealthy,
                allDead2,
            )

        val ordered = sweeper.filterAndOrderChannels(input, mirrorHealth = mirrorHealth, hideDeadDuplicates = true)

        assertEquals(
            listOf(
                hboHealthy.id,
                cbsWorking.id,
                hboUnknown.id,
                cbsDegraded.id,
                standaloneDead.id,
                allDead1.id,
                allDead2.id,
            ),
            ordered.map { it.id },
        )
    }

    @Test
    fun `filterAndOrderChannels never mutates Item url or Item id`() {
        val sweeper = ChannelHealthSweeper(context)
        val ch1 = liveChannel("4K| ESPN UHD", "https://example.invalid/1.m3u8?token=abc", epgId = "espn.us")
        val ch2 = liveChannel("US| ESPN FHD", "https://example.invalid/2.m3u8?token=xyz", epgId = "espn.us")
        val ch3 = liveChannel("BBC One", "https://example.invalid/3.m3u8", epgId = "bbc1.uk")

        val originalIds = mapOf(ch1 to ch1.id, ch2 to ch2.id, ch3 to ch3.id)
        val originalUrls = mapOf(ch1 to ch1.url, ch2 to ch2.url, ch3 to ch3.url)

        sweeper.markStreamHealthy(ch2.id, ch2.url)
        sweeper.markStreamDead(ch3.id, ch3.url)

        val result = sweeper.filterAndOrderChannels(listOf(ch1, ch2, ch3))
        assertEquals(3, result.size)
        for (item in result) {
            assertEquals(originalIds[item], item.id)
            assertEquals(originalUrls[item], item.url)
        }
        assertSame(ch2, result[0])
        assertSame(ch1, result[1])
        assertSame(ch3, result[2])
    }

    private fun handleProbeRequest(
        socket: Socket,
        observedRequests: MutableList<String>,
    ) {
        socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII))
            val requestLine = reader.readLine() ?: return
            val headers = mutableListOf<String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                headers.add(line)
            }
            observedRequests.add("$requestLine | ${headers.joinToString("; ")}")

            val parts = requestLine.split(' ')
            val method = parts.getOrElse(0) { "" }
            val path = parts.getOrElse(1) { "" }
            val out = s.getOutputStream()

            when {
                method == "HEAD" && path == "/head_ok.m3u8" -> {
                    out.write(
                        ("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                            .toByteArray(StandardCharsets.US_ASCII)
                    )
                }
                method == "HEAD" && (path == "/fallback_405.m3u8" || path == "/fallback_501.m3u8") -> {
                    val code = if (path == "/fallback_405.m3u8") "405 Method Not Allowed" else "501 Not Implemented"
                    out.write(
                        ("HTTP/1.1 $code\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                            .toByteArray(StandardCharsets.US_ASCII)
                    )
                }
                method == "GET" && path == "/fallback_405.m3u8" -> {
                    out.write(
                        ("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-0/1024\r\nContent-Length: 1\r\nConnection: close\r\n\r\n#")
                            .toByteArray(StandardCharsets.US_ASCII)
                    )
                }
                method == "GET" && path == "/fallback_501.m3u8" -> {
                    out.write(
                        ("HTTP/1.1 200 OK\r\nContent-Length: 5000000\r\nConnection: close\r\n\r\n#EXTM3U\n")
                            .toByteArray(StandardCharsets.US_ASCII)
                    )
                }
                else -> {
                    out.write(
                        ("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                            .toByteArray(StandardCharsets.US_ASCII)
                    )
                }
            }
            out.flush()
        }
    }
}
