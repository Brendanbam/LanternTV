package tv.lantern

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetworkTuningTest {
    @Before
    fun setUp() {
        LanternHttp.resetForTest()
    }

    @After
    fun tearDown() {
        LanternHttp.resetForTest()
    }

    @Test
    fun clientAndPosterClientTuningParametersMatchSpec() {
        assertEquals(48, LanternHttp.client.dispatcher.maxRequests)
        assertEquals(12, LanternHttp.client.dispatcher.maxRequestsPerHost)
        assertEquals(2500, LanternHttp.posterClient.connectTimeoutMillis)
        assertEquals(3500, LanternHttp.posterClient.readTimeoutMillis)
        assertEquals(5000, LanternHttp.posterClient.callTimeoutMillis)
        assertEquals(false, LanternHttp.posterClient.retryOnConnectionFailure)

        val context = RuntimeEnvironment.getApplication()
        LanternHttp.init(context)
        val cache = LanternHttp.client.cache
        assertNotNull(cache)
        assertEquals(File(context.cacheDir, "http_cache"), cache!!.directory)
        assertEquals(25L * 1024L * 1024L, cache.maxSize())
    }

    @Test
    fun tenConcurrentIdenticalFetchTextDedupedCallsExecuteOnlyOneHttpRequest() {
        val requestCount = AtomicInteger(0)
        val running = AtomicBoolean(true)
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val serverThread =
            Thread {
                while (running.get()) {
                    try {
                        val socket = server.accept()
                        Thread {
                            socket.use { s ->
                                drainHttpRequest(s)
                                requestCount.incrementAndGet()
                                Thread.sleep(150)
                                writeHttpResponse(
                                    s,
                                    200,
                                    "application/json",
                                    """{"deduped":true}""".toByteArray(StandardCharsets.UTF_8),
                                )
                            }
                        }.start()
                    } catch (_: SocketException) {
                        break
                    }
                }
            }
        serverThread.start()

        val pool = Executors.newFixedThreadPool(10)
        try {
            val url = "http://127.0.0.1:${server.localPort}/vod/details.json"
            val ready = CountDownLatch(10)
            val start = CountDownLatch(1)
            val futures =
                (1..10).map {
                    pool.submit(
                        Callable {
                            ready.countDown()
                            assertTrue(start.await(5, TimeUnit.SECONDS))
                            LanternHttp.fetchTextDeduped(url, ttlMs = 0L, bypassHttpCache = true)
                        }
                    )
                }
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            val results = futures.map { it.get(10, TimeUnit.SECONDS) }
            assertTrue(results.all { it == """{"deduped":true}""" })
            assertEquals(1, requestCount.get())
        } finally {
            running.set(false)
            server.close()
            pool.shutdownNow()
        }
    }

    @Test
    fun concurrentIdenticalFetchBytesDedupedCallsExecuteOnlyOneHttpRequest() {
        val requestCount = AtomicInteger(0)
        val running = AtomicBoolean(true)
        val payload = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val serverThread =
            Thread {
                while (running.get()) {
                    try {
                        val socket = server.accept()
                        Thread {
                            socket.use { s ->
                                drainHttpRequest(s)
                                requestCount.incrementAndGet()
                                Thread.sleep(120)
                                writeHttpResponse(s, 200, "application/octet-stream", payload)
                            }
                        }.start()
                    } catch (_: SocketException) {
                        break
                    }
                }
            }
        serverThread.start()

        val pool = Executors.newFixedThreadPool(6)
        try {
            val url = "http://127.0.0.1:${server.localPort}/poster.bin"
            val ready = CountDownLatch(6)
            val start = CountDownLatch(1)
            val futures =
                (1..6).map {
                    pool.submit(
                        Callable {
                            ready.countDown()
                            assertTrue(start.await(5, TimeUnit.SECONDS))
                            LanternHttp.fetchBytesDeduped(url, bypassHttpCache = true)
                        }
                    )
                }
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            futures.forEach { assertArrayEquals(payload, it.get(10, TimeUnit.SECONDS)) }
            assertEquals(1, requestCount.get())
        } finally {
            running.set(false)
            server.close()
            pool.shutdownNow()
        }
    }

    @Test
    fun deadPosterUrlAndDeadHostCircuitBreakerFailFastUnderFiftyMillis() {
        // Part 1: Dead URL (HTTP 404) cached for 120s
        val notFoundHits = AtomicInteger(0)
        val notFoundRunning = AtomicBoolean(true)
        val notFoundServer = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        Thread {
            while (notFoundRunning.get()) {
                try {
                    val socket = notFoundServer.accept()
                    socket.use { s ->
                        drainHttpRequest(s)
                        notFoundHits.incrementAndGet()
                        writeHttpResponse(s, 404, "text/plain", ByteArray(0))
                    }
                } catch (_: SocketException) {
                    break
                }
            }
        }.start()

        try {
            val deadUrl = "http://127.0.0.1:${notFoundServer.localPort}/missing-poster.jpg"
            assertNull(LanternHttp.fetchPosterBytes(deadUrl))
            assertEquals(1, notFoundHits.get())
            assertTrue(LanternHttp.isDeadUrl(deadUrl))

            val t0 = System.nanoTime()
            repeat(5) { assertNull(LanternHttp.fetchPosterBytes(deadUrl)) }
            val repeatElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0)
            assertEquals(1, notFoundHits.get())
            assertTrue("Expected repeat dead URL calls < 50ms, took ${repeatElapsedMs}ms", repeatElapsedMs < 50L)
        } finally {
            notFoundRunning.set(false)
            notFoundServer.close()
        }

        // Part 2: Dead Host Circuit Breaker (>= 4 consecutive timeouts trips host for 60s)
        val acceptCount = AtomicInteger(0)
        val tarpitRunning = AtomicBoolean(true)
        val tarpitServer = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val heldSockets = java.util.Collections.synchronizedList(mutableListOf<java.net.Socket>())
        Thread {
            while (tarpitRunning.get()) {
                try {
                    val socket = tarpitServer.accept()
                    acceptCount.incrementAndGet()
                    heldSockets.add(socket)
                } catch (_: SocketException) {
                    break
                }
            }
        }.start()

        val pool = Executors.newFixedThreadPool(4)
        try {
            val base = "http://127.0.0.1:${tarpitServer.localPort}"
            val futures =
                (1..4).map { idx ->
                    pool.submit(Callable { LanternHttp.fetchPosterBytes("$base/timeout-$idx.jpg") })
                }
            futures.forEach { assertNull(it.get(15, TimeUnit.SECONDS)) }
            assertEquals(4, acceptCount.get())
            assertTrue(LanternHttp.isHostCircuitOpen("127.0.0.1"))

            val startNs = System.nanoTime()
            val blocked = LanternHttp.fetchPosterBytes("$base/brand-new-poster.jpg")
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
            assertNull(blocked)
            assertEquals(4, acceptCount.get())
            assertTrue("Expected circuit-open call < 50ms, took ${elapsedMs}ms", elapsedMs < 50L)
        } finally {
            tarpitRunning.set(false)
            tarpitServer.close()
            heldSockets.forEach { runCatching { it.close() } }
            pool.shutdownNow()
        }
    }

    @Test
    fun responseTtlCacheHitsWithoutExtraNetworkTraffic() {
        val hits = AtomicInteger(0)
        val running = AtomicBoolean(true)
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        Thread {
            while (running.get()) {
                try {
                    val socket = server.accept()
                    socket.use { s ->
                        drainHttpRequest(s)
                        val count = hits.incrementAndGet()
                        writeHttpResponse(
                            s,
                            200,
                            "application/json",
                            """{"seq":$count}""".toByteArray(StandardCharsets.UTF_8),
                        )
                    }
                } catch (_: SocketException) {
                    break
                }
            }
        }.start()

        try {
            val url = "http://127.0.0.1:${server.localPort}/standings.json"
            val first = LanternHttp.fetchTextDeduped(url, ttlMs = 15_000L, bypassHttpCache = true)
            assertEquals("""{"seq":1}""", first)
            assertEquals(1, hits.get())

            val startNs = System.nanoTime()
            repeat(5) {
                val cached =
                    LanternHttp.fetchTextDeduped(url, ttlMs = 15_000L, bypassHttpCache = true)
                assertEquals("""{"seq":1}""", cached)
            }
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
            assertEquals(1, hits.get())
            assertTrue("Expected 5 TTL cache hits < 50ms, took ${elapsedMs}ms", elapsedMs < 50L)
        } finally {
            running.set(false)
            server.close()
        }
    }

    private fun drainHttpRequest(socket: java.net.Socket) {
        val reader = socket.getInputStream().bufferedReader(StandardCharsets.US_ASCII)
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
        }
    }

    private fun writeHttpResponse(
        socket: java.net.Socket,
        code: Int,
        contentType: String,
        body: ByteArray,
    ) {
        val reason = if (code == 200) "OK" else "Not Found"
        val headers =
            "HTTP/1.1 $code $reason\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n"
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(StandardCharsets.US_ASCII))
        if (body.isNotEmpty()) out.write(body)
        out.flush()
    }
}
