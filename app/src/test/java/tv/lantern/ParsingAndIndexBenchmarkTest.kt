package tv.lantern

import java.io.ByteArrayInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.system.measureNanoTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ParsingAndIndexBenchmarkTest {

    private fun buildXtreamVodJson(count: Int): String {
        val genres = arrayOf("Action", "Comedy", "Drama", "Sci-Fi", "Thriller", "Documentary")
        val sb = StringBuilder(count * 320)
        sb.append('[')
        for (i in 1..count) {
            if (i > 1) sb.append(',')
            val g = genres[i % genres.size]
            val yr = 1985 + (i % 40)
            sb.append(
                """{"num":$i,"stream_id":$i,"name":"Movie Title $i ($yr)","stream_type":"movie",""" +
                    """"stream_icon":"https://cdn.example.invalid/posters/$i.jpg",""" +
                    """"rating":"7.${i % 10}","added":"${1700000000 + i}","category_id":"1",""" +
                    """"container_extension":"mp4","genre":"$g","plot":"A gripping $g story #$i.",""" +
                    """"cast":"Actor One, Actor Two","country":"US","duration":"01:45:00","extra_blob":{"a":1,"b":[1,2,3]}}"""
            )
        }
        sb.append(']')
        return sb.toString()
    }

    @Test
    fun benchmark5000ItemXtreamStreamingParse() {
        val count = 5000
        val payload = buildXtreamVodJson(count)
        val account = Account.parse("https://example.invalid", "", "benchuser", "benchpass")
        val api =
            Xtream(account) { url ->
                when (url.substringAfter("&action=")) {
                    "get_vod_categories" -> """[{"category_id":"1","category_name":"US | Movies"}]"""
                    "get_vod_streams" -> payload
                    else -> "[]"
                }
            }

        // Warmup once, then measure 5,000-item streaming JsonReader parse
        val warmup = api.loadCatalog("vod")
        assertEquals(count, warmup.items.size)

        lateinit var result: CatalogLoad
        val elapsedNs = measureNanoTime { result = api.loadCatalog("vod") }
        val elapsedMs = elapsedNs / 1_000_000.0
        println("BENCHMARK Xtream 5,000-item streaming JsonReader parse: %.2f ms".format(elapsedMs))

        assertEquals(count, result.items.size)
        assertEquals(0, result.hiddenByRegion)
        val first = result.items.first()
        assertEquals("Movie Title 1 (1986)", first.title)
        assertEquals(1986, first.releaseYear)
        assertEquals("Comedy", first.genre)
        assertEquals(listOf("Actor One", "Actor Two"), first.castNames)
        assertEquals("https://cdn.example.invalid/posters/1.jpg", first.artworkUrl)
        assertTrue(elapsedMs < 10_000.0)
    }

    @Test
    fun streamingHttpInputStreamAndParallelCategoryLoading() {
        val categoryCount = 8
        val itemsPerCategory = 250
        val categoryJson =
            (1..categoryCount).joinToString(prefix = "[", postfix = "]") { c ->
                """{"category_id":$c,"category_name":"|EN| Category $c"}"""
            }
        val categoryPayloads =
            (1..categoryCount).associate { c ->
                c.toString() to
                    (1..itemsPerCategory).joinToString(prefix = "[", postfix = "]") { j ->
                        val id = (c - 1) * 1000 + j
                        """{"stream_id":$id,"name":"Stream $id","category_id":$c,"stream_icon":"https://cdn.example.invalid/$id.jpg"}"""
                    }
            }

        val addr = InetAddress.getByName("127.0.0.1")
        ServerSocket(0, 32, addr).use { server ->
            server.soTimeout = 10000
            val executor = Executors.newCachedThreadPool()
            val serverTask =
                executor.submit {
                    // 1 categories call + 8 category stream calls = 9 requests
                    repeat(1 + categoryCount) {
                        val socket = server.accept()
                        executor.submit {
                            socket.use { s ->
                                val reader = s.getInputStream().bufferedReader()
                                val requestLine = reader.readLine().orEmpty()
                                while (!reader.readLine().isNullOrEmpty()) Unit
                                val query = requestLine.substringAfter(' ').substringBefore(' ')
                                val action = query.substringAfter("action=", "").substringBefore('&')
                                val catId = query.substringAfter("category_id=", "").substringBefore('&')
                                val bodyStr =
                                    if (action == "get_vod_categories") categoryJson
                                    else {
                                        Thread.sleep(100)
                                        categoryPayloads.getValue(catId)
                                    }
                                val body = bodyStr.toByteArray(Charsets.UTF_8)
                                val header =
                                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                                s.getOutputStream().apply {
                                    write(header.toByteArray(Charsets.US_ASCII))
                                    write(body)
                                    flush()
                                }
                            }
                        }
                    }
                }

            val account = Account.parse("http://127.0.0.1", server.localPort.toString(), "u", "p")
            val api = Xtream(account)
            lateinit var load: CatalogLoad
            val elapsedNs = measureNanoTime { load = api.loadCatalog("vod") }
            val elapsedMs = elapsedNs / 1_000_000.0
            println("BENCHMARK Parallel 4-thread HTTP streaming (8 x 100ms categories): %.2f ms".format(elapsedMs))

            serverTask.get(10, TimeUnit.SECONDS)
            executor.shutdownNow()

            assertEquals(categoryCount * itemsPerCategory, load.items.size)
            assertFalse(load.partial)
            // Deterministic order preserved across categories 1..8
            assertEquals("Stream 1", load.items.first().title)
            assertEquals("Stream 7250", load.items.last().title)
            // 8 * 100ms serialized = 800ms+; 4-thread pool should finish well under 650ms
            assertTrue("Expected parallel speedup, took $elapsedMs ms", elapsedMs < 650.0)
        }
    }

    @Test
    fun parallelCategoryLoadRespectsCurrentReadCancellation() {
        val account = Account.parse("https://example.invalid", "", "u", "p")
        val started = CountDownLatch(2)
        val handle = ReadHandle()
        val api =
            Xtream(account) { url ->
                val action = url.substringAfter("&action=")
                if (action == "get_vod_categories") {
                    """[{"category_id":1,"category_name":"|EN| One"},
                        {"category_id":2,"category_name":"|EN| Two"},
                        {"category_id":3,"category_name":"|EN| Three"},
                        {"category_id":4,"category_name":"|EN| Four"}]"""
                } else {
                    started.countDown()
                    Thread.sleep(500)
                    "[]"
                }
            }
        val worker = Executors.newSingleThreadExecutor()
        try {
            val future =
                worker.submit<CatalogLoad> {
                    currentRead.set(handle)
                    try {
                        api.loadCatalog("vod")
                    } finally {
                        currentRead.remove()
                    }
                }
            assertTrue(started.await(2, TimeUnit.SECONDS))
            handle.cancelled = true
            val failure = runCatching { future.get(3, TimeUnit.SECONDS) }.exceptionOrNull()
            assertNotNull(failure)
            assertTrue(failure?.cause is CancellationException)
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun fileCatalogStreamingParseWithBomAndMarkers() {
        val tmp = File.createTempFile("catalog_stream", ".json")
        try {
            val json =
                "\uFEFF" +
                    """[
                    {"country":"CA","title":"Skip Me"},
                    {"origin_country":[{"iso_3166_1":"US"}],"title":"First Movie","url":"https://example.invalid/1.mp4","version":"v1","genre":"Action","cast":"Alice, Bob","actors":["Charlie",{"name":"Dana"}],"introMs":[0,5000],"creditsMs":[90000,95000],"postMs":96000,"artworkUrl":"https://example.invalid/art.jpg"},
                    {"country":"US","show":"Show A","season":1,"episode":2,"title":"Ep 2","url":"https://example.invalid/e2.mp4","version":"v2"},
                    {"country":"US","show":"Show A","season":1,"episode":1,"title":"Ep 1","url":"https://example.invalid/e1.mp4","version":"v3"}
                    ]"""
            tmp.writeText(json, Charsets.UTF_8)
            val items = FileCatalog(tmp).titles()
            assertEquals(listOf("First Movie", "Ep 1", "Ep 2"), items.map { it.title })
            val movie = items.first()
            assertEquals(Span(0, 5000), movie.intro)
            assertEquals(Span(90000, 95000), movie.credits)
            assertEquals(96000L, movie.post)
            assertEquals(listOf("Alice", "Bob", "Charlie", "Dana"), movie.castNames)
            assertEquals("https://example.invalid/art.jpg", movie.artworkUrl)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun benchmark20000ProgrammeXmltvParseAndTimestampParity() {
        val refFmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")
        fun refParse(s: String): Long? =
            runCatching {
                    val t = s.trim()
                    OffsetDateTime.parse(if (t.length == 14) "$t +0000" else t, refFmt)
                        .toInstant()
                        .toEpochMilli()
                }
                .getOrNull()

        val timeSamples =
            listOf(
                "20261214110000 +0100",
                "20261214110000 -0500",
                "20261214110000 +0000",
                "20261214110000",
                "  20240229235959 -0800  ",
                "20250229120000 +0000",
                "19700101000000 +0000",
                "20000101000000 +0530",
                "invalid",
                "",
            )
        for (sample in timeSamples) {
            assertEquals("Mismatch for '$sample'", refParse(sample), parseXmltvTime(sample))
        }
        assertNull(parseXmltvTime(null))

        val channelsCount = 200
        val progsPerChannel = 100 // 20,000 programmes total
        val clock = Instant.parse("2026-12-14T10:00:00Z").toEpochMilli()
        val fmt = refFmt.withZone(ZoneOffset.UTC)
        val sb = StringBuilder(20000 * 140)
        sb.append("<tv>")
        for (c in 1..channelsCount) {
            val ch = "ch$c.us"
            for (p in 0 until progsPerChannel) {
                val startMs = clock + p * 600_000L
                val stopMs = startMs + 600_000L
                val startStr = fmt.format(Instant.ofEpochMilli(startMs))
                val stopStr = fmt.format(Instant.ofEpochMilli(stopMs))
                sb.append(
                    """<programme channel="$ch" start="$startStr" stop="$stopStr"><title>Show $c-$p</title><category>News</category></programme>"""
                )
            }
        }
        sb.append("</tv>")
        val xmlBytes = sb.toString().toByteArray(Charsets.UTF_8)

        // Warmup
        val warm = guide(ByteArrayInputStream(xmlBytes), clock)
        assertEquals(channelsCount, warm.size)

        lateinit var parsed: Map<String, List<Program>>
        val elapsedNs = measureNanoTime {
            parsed = guide(ByteArrayInputStream(xmlBytes), clock)
        }
        val elapsedMs = elapsedNs / 1_000_000.0
        println("BENCHMARK XMLTV 20,000-programme parse: %.2f ms".format(elapsedMs))

        assertEquals(channelsCount, parsed.size)
        assertEquals(20_000, parsed.values.sumOf { it.size })
        assertTrue(elapsedMs < 10_000.0)
    }

    @Test
    fun isWebAddressAndHotHelpersMatchReference() {
        val urls =
            listOf(
                "https://example.com/live/u/p/123.m3u8" to true,
                "http://192.168.1.50:8080/movie/42.mp4?token=abc&x=1#top" to true,
                "HTTP://CDN-1.EXAMPLE.ORG/stream" to true,
                "https://[::1]:8080/stream" to true,
                "https://example.com/@channel/live" to true,
                "http://user:pass@example.com/stream" to false,
                "https://user@example.com/stream" to false,
                "file:///sdcard/guide.xml" to false,
                "rtsp://example.com/stream" to false,
                "http:///missing-host" to false,
                "http://bad_host/path" to false,
                "http://a..b/path" to false,
                "http://-bad/path" to false,
                "https://example.com/has space" to false,
                "" to false,
            )
        for ((url, expected) in urls) {
            assertEquals("Failed for '$url'", expected, isWebAddress(url))
        }

        // Verify ThreadLocal SHA-256 hash matches standard MessageDigest across threads
        val expectedHash =
            java.security.MessageDigest.getInstance("SHA-256")
                .digest("lantern-test".toByteArray())
                .joinToString("") { "%02x".format(it) }
        assertEquals(expectedHash, hash("lantern-test"))
        assertEquals("espn hd", normalizeChannelName("US| ESPN HD (2024)"))
    }

    @Test
    fun benchmarkCatalogIndexVsLinearScan() {
        val genres = listOf("Action", "Comedy", "Drama", "Sci-Fi", "Thriller")
        val catNames = listOf("US | Sports", "US | News", "US | Entertainment", "US | Kids")
        val channels =
            (1..500).map { i ->
                Item(
                    title = "Channel $i",
                    url = "https://example.invalid/live/$i.m3u8",
                    art = R.drawable.field,
                    live = true,
                    channel = "epg.${i % 250}",
                    genre = catNames[i % catNames.size],
                    version = "acct:live:$i:m3u8:0",
                )
            }
        val movies =
            (1..5000).map { i ->
                Item(
                    title = "Movie $i (${1990 + (i % 35)})",
                    url = "https://example.invalid/movie/$i.mp4",
                    art = R.drawable.ridge,
                    genre = genres[i % genres.size],
                    version = "acct:vod:$i:mp4:$i",
                    addedAt = i.toLong(),
                )
            }
        val episodes =
            (1..500).flatMap { s ->
                (1..10).reversed().map { ep ->
                    Item(
                        title = "Show $s Ep $ep",
                        url = "https://example.invalid/series/${s}_$ep.mp4",
                        art = R.drawable.harbor,
                        genre = genres[s % genres.size],
                        show = "Show $s",
                        season = if (ep > 5) 2 else 1,
                        episode = ep,
                        parentSeriesId = s.toString(),
                        version = "acct:episode:${s * 100 + ep}:mp4:0",
                    )
                }
            }
        val catalog = movies + episodes

        val index = runBlocking { CatalogIndex.buildAsync(channels, catalog) }

        // Correctness assertions
        assertEquals(5000, index.movies.size)
        assertEquals(500, index.shows.size)
        assertEquals(genres.sorted(), index.movieGenres)
        assertEquals(genres.sorted(), index.showGenres)
        assertEquals(1000, index.moviesForGenre("Action").size)
        assertEquals(100, index.showsForGenre("Comedy").size)
        assertEquals(500, index.channelsById.size)
        assertEquals(2, index.channelsForEpgId("epg.10").size)
        assertEquals(125, index.channelsForCategory("US | Sports").size)

        val targetSeriesKey = episodes.first().seriesKey
        val indexedEps = index.episodesFor(targetSeriesKey)
        assertEquals(10, indexedEps.size)
        assertEquals((1..10).toList(), indexedEps.map { it.episode })
        assertEquals(movies[1234], index.findById(movies[1234].id))
        assertEquals(channels[42], index.findById(channels[42].id))

        // Benchmark 1,000 O(1) index lookups vs 1,000 linear scans
        val sampleMovieId = movies[4500].id
        val sampleEpg = "epg.200"
        val sampleGenre = "Thriller"
        val sampleCat = "US | Kids"

        var linearSum = 0
        val linearNs = measureNanoTime {
            repeat(1000) {
                linearSum += catalog.count { !it.live && it.show.isBlank() && it.genre == sampleGenre }
                linearSum += catalog.count { it.seriesKey == targetSeriesKey }
                linearSum += if (catalog.firstOrNull { it.id == sampleMovieId } != null) 1 else 0
                linearSum += channels.count { it.channel == sampleEpg }
                linearSum += channels.count { it.genre.trim() == sampleCat }
            }
        }

        var indexSum = 0
        val indexNs = measureNanoTime {
            repeat(1000) {
                indexSum += index.moviesForGenre(sampleGenre).size
                indexSum += index.episodesFor(targetSeriesKey).size
                indexSum += if (index.findById(sampleMovieId) != null) 1 else 0
                indexSum += index.channelsForEpgId(sampleEpg).size
                indexSum += index.channelsForCategory(sampleCat).size
            }
        }

        assertEquals(linearSum, indexSum)
        val linearMs = linearNs / 1_000_000.0
        val indexMs = indexNs / 1_000_000.0
        println(
            "BENCHMARK CatalogIndex 1,000x lookups: index=%.3f ms vs linear=%.2f ms (%.1fx faster)"
                .format(indexMs, linearMs, linearMs / indexMs.coerceAtLeast(0.001))
        )
        assertTrue("Expected CatalogIndex lookups to beat linear scan", indexNs < linearNs)
    }
}
