package tv.lantern

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArtworkPerformanceTest {

    private lateinit var cacheDirRoot: File

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        cacheDirRoot = File(ctx.cacheDir, "artwork_v2")
        cacheDirRoot.deleteRecursively()
        ArtworkCache.clearMemoryCache()
        ArtworkCache.diskCacheMaxBytes = 120L * 1024L * 1024L
        ArtworkCache.networkBytesFetcher = null
        ArtworkCache.init(ctx)
    }

    @After
    fun tearDown() {
        ArtworkCache.networkBytesFetcher = null
        ArtworkCache.diskCacheMaxBytes = 120L * 1024L * 1024L
        ArtworkCache.clearMemoryCache()
        cacheDirRoot.deleteRecursively()
    }

    private fun encodeJpeg(width: Int, height: Int, color: Int = Color.rgb(210, 120, 40)): ByteArray {
        val src = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        src.eraseColor(color)
        val out = ByteArrayOutputStream()
        assertTrue(src.compress(Bitmap.CompressFormat.JPEG, 85, out))
        src.recycle()
        return out.toByteArray()
    }

    @Test
    fun rejectedPosterDoesNotRetryOutsideConfiguredClient() = runBlocking {
        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val bypasses = AtomicInteger()
            val attempts = AtomicInteger()
            val listener = kotlin.concurrent.thread(isDaemon = true) {
                try {
                    server.accept().use { socket ->
                        bypasses.incrementAndGet()
                        socket.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    }
                } catch (_: java.net.SocketException) {
                    // Closing the unused listener interrupts accept().
                }
            }
            try {
                ArtworkCache.networkBytesFetcher = { attempts.incrementAndGet(); null }
                val url = "http://127.0.0.1:${server.localPort}/unavailable.jpg"
                repeat(2) { assertNull(ArtworkCache.load(url, 360)) }
                assertEquals(1, attempts.get())
                assertEquals(0, bypasses.get())
            } finally {
                server.close()
                listener.join(1000)
            }
        }
    }

    @Test
    fun downsamples4kPosterToTargetMaxDimAndRgb565() = runBlocking {
        val jpeg4k = encodeJpeg(3840, 2160)
        val url = "https://example.invalid/posters/4k-movie.jpg"
        ArtworkCache.networkBytesFetcher = { requested ->
            if (requested == url) jpeg4k else null
        }

        val bitmap = ArtworkCache.load(url, maxDim = 360)
        assertNotNull("Expected decoded bitmap", bitmap)
        bitmap!!
        assertTrue(
            "Expected longest dimension <= 360, got ${bitmap.width}x${bitmap.height}",
            maxOf(bitmap.width, bitmap.height) <= 360,
        )
        assertEquals(360, bitmap.width)
        assertEquals(203, bitmap.height)
        assertEquals(Bitmap.Config.RGB_565, bitmap.config)
    }

    @Test
    fun diskCacheHitSurvivesRamClearWithoutNetwork() = runBlocking {
        val jpeg = encodeJpeg(1200, 1800, Color.rgb(30, 90, 180))
        val url = "https://example.invalid/posters/persistent.jpg"
        val fetches = AtomicInteger(0)
        ArtworkCache.networkBytesFetcher = { requested ->
            fetches.incrementAndGet()
            if (requested == url) jpeg else null
        }

        val first = ArtworkCache.load(url, maxDim = 360)
        assertNotNull(first)
        assertEquals(1, fetches.get())
        val expectedDiskFile = File(cacheDirRoot, hash("360|$url"))
        assertTrue("Expected SHA-256 disk cache file at $expectedDiskFile", expectedDiskFile.isFile)
        assertTrue(expectedDiskFile.length() > 0L)

        // Evict RAM cache completely and block network
        ArtworkCache.clearMemoryCache()
        assertNull(ArtworkCache.peek(url, 360))
        ArtworkCache.networkBytesFetcher = {
            fetches.incrementAndGet()
            error("Network should not be called on disk cache hit")
        }

        val second = ArtworkCache.load(url, maxDim = 360)
        assertNotNull("Expected disk cache hit after RAM clear", second)
        second!!
        assertEquals(1, fetches.get())
        assertTrue(maxOf(second.width, second.height) <= 360)
        assertEquals(Bitmap.Config.RGB_565, second.config)
        assertNotNull("Disk cache hit should repopulate RAM cache", ArtworkCache.peek(url, 360))
    }

    @Test
    fun concurrentLoadAndPrefetchDeduplicateToSingleFetch() = runBlocking {
        val jpeg = encodeJpeg(1000, 1500, Color.rgb(160, 40, 80))
        val url = "https://example.invalid/posters/dedup.jpg"
        val fetches = AtomicInteger(0)
        val fetchStarted = CountDownLatch(1)
        val allowFetchFinish = CountDownLatch(1)

        ArtworkCache.networkBytesFetcher = { requested ->
            if (requested == url) {
                fetches.incrementAndGet()
                fetchStarted.countDown()
                allowFetchFinish.await(3, TimeUnit.SECONDS)
                jpeg
            } else {
                null
            }
        }

        val item = Item("Dedup Movie", "https://example.invalid/stream.mp4", 0, artworkUrl = url)
        val prefetchJob = SupervisorJob()
        val prefetchScope = CoroutineScope(coroutineContext + prefetchJob)
        try {
            // Launch prefetch with duplicate items and concurrent load() calls
            ArtworkCache.prefetch(listOf(item, item.copy(title = "Dedup Movie Copy")), maxDim = 360, scope = prefetchScope)
            assertTrue("Fetch should start quickly", fetchStarted.await(3, TimeUnit.SECONDS))

            val concurrentLoads =
                (1..6).map { async { ArtworkCache.load(url, maxDim = 360) } }
            // Also call prefetch again while in-flight
            ArtworkCache.prefetch(listOf(item), maxDim = 360, scope = prefetchScope)

            allowFetchFinish.countDown()
            val results = concurrentLoads.awaitAll()
            prefetchJob.children.forEach { it.join() }

            assertEquals("Expected exactly 1 network fetch for concurrent load/prefetch", 1, fetches.get())
            assertTrue(results.all { it != null && maxOf(it.width, it.height) <= 360 })
        } finally {
            prefetchScope.cancel()
        }
    }

    @Test
    fun diskCacheEvictsLeastRecentlyUsedWhenOverLimit() = runBlocking {
        val jpeg1 = encodeJpeg(720, 1080, Color.RED)
        val jpeg2 = encodeJpeg(720, 1080, Color.GREEN)
        val jpeg3 = encodeJpeg(720, 1080, Color.BLUE)
        val url1 = "https://example.invalid/posters/lru1.jpg"
        val url2 = "https://example.invalid/posters/lru2.jpg"
        val url3 = "https://example.invalid/posters/lru3.jpg"

        ArtworkCache.networkBytesFetcher = { u ->
            when (u) {
                url1 -> jpeg1
                url2 -> jpeg2
                url3 -> jpeg3
                else -> null
            }
        }

        assertNotNull(ArtworkCache.load(url1, 360))
        val file1 = File(cacheDirRoot, hash("360|$url1"))
        val singleSize = file1.length()
        assertTrue(singleSize > 0L)
        file1.setLastModified(1_000L)

        // Cap disk cache to slightly less than 2.5 files so inserting 3 files triggers LRU eviction
        ArtworkCache.diskCacheMaxBytes = (singleSize * 2) + 10
        assertNotNull(ArtworkCache.load(url2, 360))
        val file2 = File(cacheDirRoot, hash("360|$url2"))
        file2.setLastModified(2_000L)

        assertNotNull(ArtworkCache.load(url3, 360))
        val file3 = File(cacheDirRoot, hash("360|$url3"))

        assertFalse("Oldest entry should be evicted by LRU", file1.exists())
        assertTrue("Newest entry should remain on disk", file3.exists())
    }
}
