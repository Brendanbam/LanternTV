package tv.lantern

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class XtreamTest {
    private val a = Account.parse("example.invalid", "8443", "sample user", "a+&/b")

    @Test
    fun explicitXtreamSuccessFormatsAndDefaultHttpPort() {
        val account = Account.parse("http://example.invalid/", "", "u", "p")
        for (auth in listOf("true", "1", "\"1\"", "\"true\"")) {
            Xtream(account) { address ->
                assertEquals("http://example.invalid/player_api.php?username=u&password=p", address)
                """{"user_info":{"auth":$auth,"status":" Active "}}"""
            }.authenticate()
        }
    }

    @Test
    fun authorizationStillRequiresExplicitSuccessAndActiveStatus() {
        fun reason(fields: String): Rejected.Reason {
            val failure = runCatching {
                Xtream(a) { """{"user_info":{$fields}}""" }.authenticate()
            }.exceptionOrNull()
            return (failure as Rejected).reason
        }
        assertEquals(Rejected.Reason.EXPIRED, reason("\"auth\":true,\"status\":\"Expired\""))
        assertEquals(Rejected.Reason.DISABLED, reason("\"auth\":1,\"status\":\"Banned\""))
        assertEquals(Rejected.Reason.DENIED, reason("\"auth\":false,\"status\":\"Active\""))
        assertEquals(Rejected.Reason.UNKNOWN, reason("\"status\":\"Active\""))
        assertEquals(Rejected.Reason.INACTIVE, reason("\"auth\":1,\"status\":\"Pending\""))
    }

    @Test
    fun liveFallbackAfterInterruptedDownload() {
        var attempts = 0
        val api = Xtream(a) { url ->
            when {
                "get_live_categories" in url -> """[{"category_id":"5","category_name":"US | Sports"},{"category_id":"7","category_name":"CA | Sports"}]"""
                "category_id=5" in url -> """[{"stream_id":123,"name":"US Sports","country":"US"}]"""
                "category_id=" in url -> error("Unexpected category")
                else -> {
                    attempts++
                    throw java.net.SocketException()
                }
            }
        }
        assertEquals("US Sports", api.library("live").single().title)
        assertEquals(2, attempts)
    }

    @Test
    fun endpoint() {
        assertEquals("https://example.invalid:8443", a.base)
        assertTrue(a.api().contains("sample%20user&password=a%2B%26%2Fb"))
        assertTrue(a.guide.contains("/xmltv.php?"))
        assertEquals(
            "https://example.invalid",
            Account.parse("https://example.invalid/", "", "u", "p").base,
        )
        val http = Account.parse("http://example.invalid", "8080", "u", "p")
        assertEquals("http://example.invalid:8080", http.base)
        assertTrue(http.api().startsWith("http://example.invalid:8080/player_api.php"))
        assertTrue(http.guide.startsWith("http://example.invalid:8080/xmltv.php"))
        assertEquals(
            "http://example.invalid:8080/live/u/p/42.m3u8",
            http.media("live", "42", "m3u8"),
        )
        assertEquals(
            "http://example.invalid",
            Account.parse("http://example.invalid:80", "", "u", "p").base,
        )
        assertTrue(isWebAddress(http.guide))
        assertFalse(isWebAddress("file:///sdcard/guide.xml"))
        assertTrue(
            runCatching { Account.parse("example.invalid:8443", "8080", "u", "p") }.isFailure
        )
    }

    @Test
    fun httpLoginAndGuide() {
        val address = java.net.InetAddress.getByName("127.0.0.1")
        val format =
            java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")
                .withZone(java.time.ZoneOffset.UTC)
        val now = java.time.Instant.now()
        val start = format.format(now.minusSeconds(3600))
        val stop = format.format(now.plusSeconds(3600))
        java.net.ServerSocket(0, 2, address).use { server ->
            server.soTimeout = 5000
            val worker =
                java.util.concurrent.FutureTask {
                    val responses =
                        mapOf(
                            "/player_api.php" to """{"user_info":{"auth":1,"status":"Active"}}""",
                            "/xmltv.php" to
                                """<tv><programme channel="test" start="$start" stop="$stop"><title>Local test</title></programme></tv>""",
                        )
                    repeat(2) {
                        server.accept().use { socket ->
                            socket.soTimeout = 5000
                            val reader = socket.getInputStream().bufferedReader()
                            val path = reader.readLine().substringAfter(' ').substringBefore('?')
                            while (!reader.readLine().isNullOrEmpty()) Unit
                            val body = responses.getValue(path).toByteArray()
                            val header =
                                "HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                            socket.getOutputStream().apply {
                                write(header.toByteArray())
                                write(body)
                                flush()
                            }
                        }
                    }
                }
            Thread(worker, "xtream-http-fixture").apply { isDaemon = true }.start()
            val account = Account.parse("http://127.0.0.1", server.localPort.toString(), "u", "p")
            Xtream(account).authenticate()
            val context = org.robolectric.RuntimeEnvironment.getApplication()
            GuideSync.activate(context, account, remember = false, restore = false)
            try {
                val guide = requireNotNull(GuideSync.refresh(context))
                assertEquals("Local test", guide.getValue("test").single().name)
            } finally {
                GuideSync.disconnect(context)
            }
            worker.get(5, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    @Test
    fun vodRegionLabelsAndUntaggedOptIn() {
        val fetch: (String) -> String = { url ->
            when (url.substringAfter("&action=")) {
                "get_vod_categories",
                "get_series_categories" ->
                    """[{"category_id":"4","category_name":"Movies | [USA]"}]"""
                "get_vod_streams" ->
                    """[{"stream_id":1,"name":"US movie","category_ids":[4]},
                    {"stream_id":2,"name":"Untagged movie"},
                    {"stream_id":3,"name":"Canadian movie","country":"CA","category_id":"4"}]"""
                "get_series" ->
                    """[{"series_id":1,"name":"US show","category_name":"Series - United States"},
                    {"series_id":2,"name":"Untagged show"}]"""
                "get_live_streams" -> """[{"stream_id":3,"name":"Untagged channel"}]"""
                else -> "[]"
            }
        }
        val strict = Xtream(a, fetch = fetch)
        assertEquals(listOf("US movie"), strict.library("vod").map { it.title })
        assertEquals(2, strict.loadCatalog("vod").hiddenByRegion)
        assertEquals(listOf("US show"), strict.library("series").map { it.title })
        val expanded = Xtream(a, includeUntaggedVod = true, fetch = fetch)
        assertEquals(listOf("US movie", "Untagged movie"), expanded.library("vod").map { it.title })
        assertEquals(2, expanded.library("series").size)
        assertTrue(expanded.library("live").isEmpty())
    }

    @Test
    fun retriesVodByCategoryWhenBulkFails() {
        val actions = mutableListOf<String>()
        val api =
            Xtream(a) { url ->
                val action = url.substringAfter("&action=")
                actions.add(action)
                when (action) {
                    "get_vod_categories" ->
                        """{"data":[{"category_id":4,"category_name":"Movies | USA"},{"category_id":5,"category_name":"France"}]}"""
                    "get_vod_streams" -> throw ProviderHttp(502)
                    "get_vod_streams&category_id=4" ->
                        """{"7":{"stream_id":7,"title":"Movie from scoped catalog"}}"""
                    "get_series_categories" ->
                        """[{"category_id":8,"category_name":"USA | Series"}]"""
                    "get_series" -> "[]"
                    "get_series&category_id=8" ->
                        """{"items":[{"series_id":11,"name":"Series from scoped catalog"}]}"""
                    else -> error("Unexpected action")
                }
            }
        assertEquals("Movie from scoped catalog", api.library("vod").single().title)
        assertEquals("Series from scoped catalog", api.library("series").single().title)
        assertFalse(actions.contains("get_vod_streams&category_id=5"))
    }

    @Test
    fun manualVodRefreshUsesCategoriesBeforeBulk() {
        val actions = mutableListOf<String>()
        val api =
            Xtream(a) { url ->
                val action = url.substringAfter("&action=")
                actions.add(action)
                when (action) {
                    "get_vod_categories" ->
                        """[{"category_id":4,"category_name":"Movies | USA"},{"category_id":5,"category_name":"US Films"}]"""
                    "get_vod_streams&category_id=4" -> throw java.net.SocketTimeoutException()
                    "get_vod_streams&category_id=5" ->
                        """[{"stream_id":7,"name":"Available movie"}]"""
                    else -> error("Unexpected action")
                }
            }
        val result = api.loadCatalog("vod", categoryFirst = true)
        assertEquals(listOf("Available movie"), result.items.map { it.title })
        assertTrue(result.partial)
        assertEquals(
            listOf(
                "get_vod_categories",
                "get_vod_streams&category_id=4",
                "get_vod_streams&category_id=5",
            ),
            actions,
        )
    }

    @Test
    fun emptyEnglishGroupsFallBackToBulk() {
        val api = Xtream(a) { url ->
            when (url.substringAfter("&action=")) {
                "get_vod_categories" -> """[{"category_id":1,"category_name":"|EN| DRAMA"}]"""
                "get_vod_streams&category_id=1" -> "[]"
                "get_vod_streams" -> """[{"stream_id":9,"category_id":1,"name":"Recovered"}]"""
                else -> error("Unexpected action")
            }
        }
        assertEquals("Recovered", api.library("vod").single().title)
    }

    @Test
    fun providerEnglishCategoriesAreDirectlyBrowsable() {
        val calls = mutableListOf<String>()
        val api =
            Xtream(a) { url ->
                val action = url.substringAfter("&action=")
                calls.add(action)
                when (action) {
                    "get_vod_categories" ->
                        """[
                    {"category_id":1,"category_name":"APPLE+ MOVIES"},
                    {"category_id":2,"category_name":"NETFLIX ASIA"},
                    {"category_id":3,"category_name":"|EN| UK MOVIES"},
                    {"category_id":4,"category_name":"[EN] NEW RELEASED"},
                    {"category_id":5,"category_name":"|AF| AFRICAN MOVIES"}
                ]"""
                    "get_vod_streams&category_id=1" ->
                        """[{"stream_id":1,"name":"Apple movie","stream_icon":"https://example.invalid/apple.jpg"}]"""
                    "get_vod_streams&category_id=3" ->
                        """[{"stream_id":3,"name":"UK movie","country":"GB"}]"""
                    "get_vod_streams&category_id=4" -> """[{"stream_id":4,"name":"New movie"}]"""
                    "get_series_categories" ->
                        """[{"category_id":8,"category_name":"|EN| DRAMA"}]"""
                    "get_series&category_id=8" ->
                        """[{"series_id":9,"name":"EN - Drama 4K (2013)","country":"GB","cover":"https://example.invalid/series.jpg"}]"""
                    "get_series_info&series_id=9" ->
                        """{"info":{"country":"GB"},"episodes":{"1":[{"id":"10","episode_num":1,"info":{"movie_image":"https://example.invalid/episode.jpg"}}]}}"""
                    else -> error("Unexpected action")
                }
            }
        val movies = api.loadCatalog("vod")
        assertEquals(listOf("Apple movie", "UK movie", "New movie"), movies.items.map { it.title })
        assertEquals(listOf("1", "3", "4"), movies.categories.map { it.id })
        assertFalse(movies.partial)
        val chosen = api.loadCatalog("vod", category = movies.categories.last())
        assertEquals(listOf("New movie"), chosen.items.map { it.title })
        assertEquals(1, calls.count { it == "get_vod_categories" })
        assertFalse(calls.contains("get_vod_streams"))
        val show = api.loadCatalog("series").items.single()
        assertTrue(show.englishVod)
        assertEquals("Drama (2013)", show.displayShow)
        assertEquals("https://example.invalid/apple.jpg", movies.items.first().artworkUrl)
        assertEquals("https://example.invalid/series.jpg", show.artworkUrl)
        assertEquals("https://example.invalid/episode.jpg", api.episodes(show).single().artworkUrl)
    }

    @Test
    fun rejection() {
        assertTrue(
            runCatching { Xtream(a) { """{"user_info":{"auth":0}}""" }.authenticate() }
                .exceptionOrNull() is Rejected
        )
        assertTrue(
            runCatching {
                    Xtream(a) { """{"user_info":{"auth":1,"status":"Expired"}}""" }.authenticate()
                }
                .exceptionOrNull() is Rejected
        )
    }

    @Test
    fun listings() {
        val api =
            Xtream(a) { url ->
                when (url.substringAfter("&action=", "")) {
                    "" ->
                        """{"user_info":{"auth":"1","status":"Active","allowed_output_formats":["ts"]}}"""
                    "get_live_categories" ->
                        """[{"category_id":1,"category_name":"USA | Sports"}]"""
                    "get_live_streams" ->
                        """[{"stream_id":42,"name":"Channel","epg_channel_id":"network","category_id":1},{"stream_id":43,"name":"Hidden","country":"CA","category_id":1}]"""
                    "get_vod_streams" ->
                        """[{"stream_id":3,"country":"US","name":"Film","container_extension":"mkv"},{"stream_id":9,"name":"Unknown"}]"""
                    "get_series" -> """[{"series_id":2,"name":"Series","country":"USA"}]"""
                    "get_series_info&series_id=2" ->
                        """{"episodes":{"1":[{"episode_num":"2","id":"72","title":"Next"},{"episode_num":"1","id":"71","title":"Pilot"},{"episode_num":3,"id":73,"country":"GB"}]}}"""
                    else -> "[]"
                }
            }
        api.authenticate()
        val channel = api.library("live").single()
        assertTrue(channel.url.endsWith("/42.ts"))
        assertEquals("network", channel.channel)
        assertTrue(api.library("vod").single().url.endsWith("/3.mkv"))
        val episodes = api.episodes(api.library("series").single())
        assertEquals(listOf("Pilot", "Next"), episodes.map { it.title })
        assertTrue(episodes.first().url.endsWith("/71.mp4"))
    }

    @Test
    fun loginDialog() {
        val ctrl = org.robolectric.Robolectric.buildActivity(Main::class.java).setup()
        val a = ctrl.get()
        fun idle() {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(200, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        repeat(25) {
            if (!a.initialized) {
                Thread.sleep(15)
                idle()
            }
        }
        assertTrue(a.initialized)
        a.go(3)
        a.sheet = LOGIN
        idle()
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertTrue(dialog.isShowing)
        assertTrue(
            (dialog.window!!.attributes.flags and
                android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0
        )
        a.sheet = ""
        idle()
        ctrl.pause().stop().destroy()
    }
}
