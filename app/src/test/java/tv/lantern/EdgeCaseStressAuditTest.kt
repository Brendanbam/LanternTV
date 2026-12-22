@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.Key
import java.security.KeyStore
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.Security
import java.security.cert.Certificate
import java.time.Instant
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EdgeCaseStressAuditTest {

    private val context: Context
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        keyStoreEntries.clear()
        keyStoreEntries["LanternXtream"] = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        Security.removeProvider("AndroidKeyStore")
        Security.addProvider(testKeyStoreProvider)
        context.getSharedPreferences("lantern", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("xtream", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("mirror_health", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(ChannelHealthSweeper.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        keyStoreEntries.clear()
        Security.removeProvider("AndroidKeyStore")
    }

    companion object {
        private val keyStoreEntries = ConcurrentHashMap<String, Key>()

        @Suppress("DEPRECATION")
        private val testKeyStoreProvider =
            object : Provider("AndroidKeyStore", 1.0, "Robolectric test AndroidKeyStore") {
                init {
                    putService(
                        Service(
                            this,
                            "KeyStore",
                            "AndroidKeyStore",
                            TestKeyStoreSpi::class.java.name,
                            null,
                            null,
                        )
                    )
                }
            }

        class TestKeyStoreSpi : KeyStoreSpi() {
            override fun engineGetKey(alias: String?, password: CharArray?) =
                alias?.let { keyStoreEntries[it] }

            override fun engineGetCertificateChain(alias: String?): Array<Certificate>? = null

            override fun engineGetCertificate(alias: String?): Certificate? = null

            override fun engineGetCreationDate(alias: String?): Date? = null

            override fun engineSetKeyEntry(
                alias: String?,
                key: Key?,
                password: CharArray?,
                chain: Array<out Certificate>?,
            ) {
                if (alias != null && key != null) keyStoreEntries[alias] = key
            }

            override fun engineSetKeyEntry(
                alias: String?,
                key: ByteArray?,
                chain: Array<out Certificate>?,
            ) = Unit

            override fun engineSetCertificateEntry(alias: String?, cert: Certificate?) = Unit

            override fun engineDeleteEntry(alias: String?) {
                if (alias != null) keyStoreEntries.remove(alias)
            }

            override fun engineAliases(): Enumeration<String> =
                Collections.enumeration(keyStoreEntries.keys)

            override fun engineContainsAlias(alias: String?) =
                alias != null && keyStoreEntries.containsKey(alias)

            override fun engineSize() = keyStoreEntries.size

            override fun engineIsKeyEntry(alias: String?) = engineContainsAlias(alias)

            override fun engineIsCertificateEntry(alias: String?) = false

            override fun engineGetCertificateAlias(cert: Certificate?): String? = null

            override fun engineStore(stream: java.io.OutputStream?, password: CharArray?) = Unit

            override fun engineLoad(stream: java.io.InputStream?, password: CharArray?) = Unit
        }
    }

    private fun idleMainLooper(ms: Long = 100) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    private fun idleUntil(timeoutMs: Long = 5000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            idleMainLooper(25)
            Thread.sleep(10)
        }
        assertTrue("Condition timed out after ${timeoutMs}ms", condition())
    }

    private fun liveItem(
        title: String,
        suffix: String,
        epgId: String = "",
        url: String = raw(R.raw.river),
    ) =
        Item(
            title = title,
            url = url,
            art = R.drawable.river,
            live = true,
            channel = epgId,
            version = suffix,
        )

    private fun httpCodeException(code: Int): HttpDataSource.InvalidResponseCodeException =
        HttpDataSource.InvalidResponseCodeException(
            code,
            "HTTP $code",
            null,
            emptyMap(),
            DataSpec(Uri.parse("https://stream.example.invalid/live.m3u8")),
            ByteArray(0),
        )

    private fun loadErrorInfo(
        exception: IOException,
        errorCount: Int = 1,
        taskId: Long = 77L,
    ): androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo {
        val uri = Uri.parse("https://stream.example.invalid/live.m3u8")
        val spec = DataSpec(uri)
        return androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo(
            LoadEventInfo(taskId, spec, uri, emptyMap(), 1000L, 20L, 0L),
            MediaLoadData(C.DATA_TYPE_MEDIA),
            exception,
            errorCount,
        )
    }

    // =========================================================================
    // Scenario 1: Empty or expired M3U/Xtream credentials (HTTP 401/403/404/empty body)
    // =========================================================================

    @Test
    fun scenario1_xtreamHttp401_403_404_emptyBody_and_expiredAuth_handledCleanly() {
        val responses = mutableListOf<Pair<Int, String>>(
            401 to "Unauthorized",
            403 to "Forbidden",
            404 to "Not Found",
            200 to "",
            200 to """{"user_info":{"auth":1,"status":"Expired"}}""",
        )

        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            val serverThread =
                Thread {
                    for ((code, body) in responses) {
                        server.accept().use { socket ->
                            socket.soTimeout = 5000
                            val reader = socket.getInputStream().bufferedReader()
                            while (!reader.readLine().isNullOrEmpty()) Unit
                            val bytes = body.toByteArray(Charsets.UTF_8)
                            val statusText = when (code) {
                                401 -> "Unauthorized"
                                403 -> "Forbidden"
                                404 -> "Not Found"
                                else -> "OK"
                            }
                            val header =
                                "HTTP/1.1 $code $statusText\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                            socket.getOutputStream().apply {
                                write(header.toByteArray())
                                write(bytes)
                                flush()
                            }
                        }
                    }
                }.apply { isDaemon = true }
            serverThread.start()

            val account = Account.parse("http://127.0.0.1", server.localPort.toString(), "user", "pass")
            val api = Xtream(account)

            assertEquals(Rejected.Reason.UNAUTHORIZED, (runCatching { api.authenticate() }.exceptionOrNull() as Rejected).reason)
            assertEquals(Rejected.Reason.FORBIDDEN, (runCatching { api.authenticate() }.exceptionOrNull() as Rejected).reason)

            val err404 = runCatching { api.authenticate() }.exceptionOrNull()
            assertTrue(err404 is ProviderHttp && err404.status == 404)

            assertTrue(runCatching { api.authenticate() }.exceptionOrNull() is JSONException) // empty body
            assertTrue(runCatching { api.authenticate() }.exceptionOrNull() is Rejected) // Expired

            serverThread.join(3000)
        }
    }

    @Test
    fun manualAccountChecksRecoverOnceAndDistinguishConnectionFromResponseTimeouts() {
        val account = Account.parse("https://example.invalid", "", "user", "pass")
        val ctrl = Robolectric.buildActivity(Main::class.java).setup()
        val activity = ctrl.get()
        try {
            idleUntil { activity.initialized }
            var attempts = 0
            activity.xtreamFactory = { acc, untagged ->
                Xtream(acc, untagged) {
                    if (++attempts == 1) throw AccountConnectTimeout()
                    """{"user_info":{"auth":1,"status":"Active"}}"""
                }
            }
            activity.connect(account, persist = false, onlyTest = true)
            idleUntil { !activity.connecting }
            assertEquals(2, attempts)
            assertTrue(activity.loginStatus.contains("Connection successful"))
            assertNull(activity.provider)

            attempts = 0
            activity.xtreamFactory = { acc, untagged ->
                Xtream(acc, untagged) { attempts++; throw AccountResponseTimeout() }
            }
            activity.connect(account, persist = false)
            idleUntil { !activity.connecting }
            assertEquals(2, attempts)
            assertTrue(activity.loginStatus.contains("Connected, but"))
            assertNull(activity.provider)
        } finally {
            ctrl.pause().stop().destroy()
        }
    }

    @Test
    fun scenario1_signInReportsHttp404AndReleasesCachedPlayerOnRejectedRestore() {
        val account = Account.parse("https://example.invalid", "", "user", "pass")
        // 1) Test connect() with HTTP 404 surfaces HTTP 404 rather than generic Wi-Fi error
        val ctrl1 = Robolectric.buildActivity(Main::class.java).setup()
        val a1 = ctrl1.get()
        try {
            idleUntil { a1.initialized }
            a1.xtreamFactory = { acc, untagged ->
                Xtream(acc, untagged) { throw ProviderHttp(404) }
            }
            a1.connect(account, persist = false, onlyTest = true)
            idleUntil { !a1.connecting && a1.loginStatus.isNotBlank() }
            assertTrue(a1.loginStatus.contains("404"))
        } finally {
            ctrl1.pause().stop().destroy()
        }

        // 2) Cached live restore on page 0 -> liveChannel() starts player -> authenticate() throws Rejected -> releases player!
        Vault.write(context, account)
        val cachedCh =
            Item(
                title = "US| Sports One",
                url = account.media("live", "10", "m3u8"),
                art = R.drawable.field,
                live = true,
                channel = "sports1.us",
                version = "${account.key}:live:10:m3u8:0",
            )
        LiveCache.save(context, account, listOf(cachedCh))
        context.getSharedPreferences("lantern", Context.MODE_PRIVATE).edit().putString("page", "0").commit()
        val ctrl3 = Robolectric.buildActivity(Main::class.java)
        val a3 = ctrl3.get()
        val rejectGate = CountDownLatch(1)
        a3.xtreamFactory = { acc, untagged ->
            Xtream(acc, untagged) {
                rejectGate.await(3, TimeUnit.SECONDS)
                throw Rejected()
            }
        }
        try {
            ctrl3.setup()
            idleUntil { a3.initialized && a3.p.player != null }
            rejectGate.countDown()
            idleUntil { a3.sheet == LOGIN && a3.page == 3 }
            assertNull("Rejected restore must release background ExoPlayer", a3.p.player)
            assertEquals(0, a3.p.lifecycleGuard.activePlayerCount.get())
        } finally {
            rejectGate.countDown()
            LiveCache.clear(context, account)
            Vault.write(context, null)
            ctrl3.pause().stop().destroy()
        }
    }

    @Test
    fun scenario1_emptyAndInvalidM3uPlaylistsThrowNoUsOrErrorCleanly() {
        assertTrue(runCatching { playlist("".byteInputStream()) }.exceptionOrNull() is NoUS)
        assertTrue(runCatching { playlist("#EXTM3U\n\n".byteInputStream()) }.exceptionOrNull() is NoUS)
        assertTrue(
            runCatching {
                playlist(
                    """
                    #EXTM3U
                    #EXTINF:-1 tvg-country="CA",Canada Channel
                    https://example.invalid/ca.m3u8
                    #EXTINF:-1 tvg-country="US",Bad Scheme
                    file:///sdcard/stream.ts
                    """.trimIndent().byteInputStream()
                )
            }.exceptionOrNull() is NoUS
        )
        assertTrue(
            runCatching {
                playlist("#EXTM3U\n#EXT-X-TARGETDURATION:10\n".byteInputStream())
            }.isFailure
        )

        // #EXTINF without comma still creates safe fallback channel name when US-tagged
        val valid =
            playlist(
                """
                #EXTM3U
                #EXTINF:-1 tvg-id="espn.us" tvg-country="US"
                https://example.invalid/espn.m3u8
                """.trimIndent().byteInputStream()
            )
        assertEquals(1, valid.size)
        assertEquals("Channel 1", valid.single().title)
    }

    @Test
    fun scenario1_xtreamCatalogEmptyAndErrorResponsesHandledCleanly() {
        val acc = Account.parse("https://example.invalid", "", "u", "p")

        // Empty JSON arrays -> 0 items, no crash
        val emptyApi = Xtream(acc) { "[]" }
        val emptyLoad = emptyApi.loadCatalog("live")
        assertTrue(emptyLoad.items.isEmpty())
        assertFalse(emptyLoad.partial)

        // Empty body -> CatalogRequestException wrapping IOException/EOFException
        val blankApi = Xtream(acc) { "" }
        val blankErr = runCatching { blankApi.loadCatalog("vod") }.exceptionOrNull()
        assertTrue(blankErr is CatalogRequestException)
        assertEquals("The channel connection closed early. Try again.", catalogProblem(blankErr!!))

        // HTTP 403 -> CatalogRequestException wrapping Rejected
        val rejApi = Xtream(acc) { throw Rejected() }
        val rejErr = runCatching { rejApi.loadCatalog("series") }.exceptionOrNull()
        assertTrue(rejErr is CatalogRequestException)
        assertEquals("Your provider refused access to this section.", catalogProblem(rejErr!!))

        // HTTP 404 -> CatalogRequestException wrapping ProviderHttp(404)
        val err404Api = Xtream(acc) { throw ProviderHttp(404) }
        val err404 = runCatching { err404Api.loadCatalog("live") }.exceptionOrNull()
        assertTrue(err404 is CatalogRequestException)
        assertEquals("Your provider returned HTTP 404.", catalogProblem(err404!!))
    }

    // =========================================================================
    // Scenario 2: Missing or malformed XMLTV EPG data
    // =========================================================================

    @Test
    fun scenario2_malformedAndMissingXmltvEpgHandledSafelyWithoutCorruptingExistingGuide() {
        val now = Instant.parse("2026-12-21T18:00:00Z").toEpochMilli()

        // Empty / malformed XML / unclosed HTML throw SAXException cleanly; non-XMLTV well-formed HTML yields emptyMap
        assertTrue(runCatching { guide("".byteInputStream(), now) }.isFailure)
        assertTrue(runCatching { guide("<html><body><br>502 Bad Gateway</body></html>".byteInputStream(), now) }.isFailure)
        assertTrue(guide("<html><body>502 Bad Gateway</body></html>".byteInputStream(), now).isEmpty())
        assertTrue(runCatching { guide("<tv><programme channel=\"a\" start=\"20261221180000Z\" stop=\"20261221190000Z\"><title>Unclosed".byteInputStream(), now) }.isFailure)

        // Malformed individual programmes are skipped while valid ones survive
        val mixedXml =
            """
            <tv>
              <programme channel="" start="20261221180000Z" stop="20261221190000Z"><title>Blank Channel</title></programme>
              <programme channel="espn.us" start="bad-time" stop="20261221190000Z"><title>Bad Start</title></programme>
              <programme channel="espn.us" start="20261221190000Z" stop="20261221180000Z"><title>Reversed</title></programme>
              <programme channel="espn.us" start="20261221180000Z" stop="20261221190000Z"><title>   </title></programme>
              <programme channel="espn.us" start="20261221180000Z" stop="20261221190000Z"><title><b>Live</b> SportsCenter</title></programme>
            </tv>
            """.trimIndent()
        val parsed = guide(mixedXml.byteInputStream(), now)
        assertEquals(1, parsed.size)
        assertEquals("Live SportsCenter", parsed.getValue("espn.us").single().name)

        // GuideSync.replace preserves existing target guide when new payload is malformed or empty
        val tempFile = File(context.filesDir, "guide_test.part")
        val targetFile = File(context.filesDir, "guide_test")
        try {
            val validXml =
                """<tv><programme channel="abc.us" start="20261221180000Z" stop="20261221190000Z"><title>Valid News</title></programme></tv>"""
            GuideSync.replace(tempFile, targetFile, validXml.byteInputStream(), now)
            assertTrue(targetFile.exists())

            assertTrue(runCatching { GuideSync.replace(tempFile, targetFile, "<tv></tv>".byteInputStream(), now) }.isFailure)
            assertTrue(runCatching { GuideSync.replace(tempFile, targetFile, "not xml".byteInputStream(), now) }.isFailure)
            assertFalse(tempFile.exists())

            val preserved = targetFile.inputStream().use { guide(it, now) }
            assertEquals("Valid News", preserved.getValue("abc.us").single().name)
        } finally {
            tempFile.delete()
            targetFile.delete()
        }

        // EpgGuideProcessor gracefully degrades missing/corrupt data to full placeholders
        val wStart = now
        val wEnd = now + 2 * 3_600_000L
        val corruptPrograms = listOf(
            Program(wStart + 1000, wStart, "Reversed"),
            Program(wStart, wStart + 1000, "   "),
        )
        val slots = buildGuideTimelineSlots(corruptPrograms, wStart, wEnd)
        assertEquals(1, slots.size)
        assertTrue(slots.single().isPlaceholder)
        assertEquals(EPG_UNAVAILABLE_TITLE, slots.single().title)
        assertEquals(1.0f, slots.single().weightFraction, 1e-5f)

        val nowNext = computeNowAndNext(corruptPrograms, now)
        assertFalse(nowNext.isLiveProgram)
        assertEquals(EPG_UNAVAILABLE_TITLE, nowNext.nowTitle)
        assertEquals("", nowNext.upNextTitle)
    }

    // =========================================================================
    // Scenario 3: Zero live sports games / offline ESPN API
    // =========================================================================

    @Test
    fun scenario3_zeroLiveGamesAndOfflineEspnApiHandledGracefully() {
        val now = 1_700_000_000_000L

        // Empty / malformed ESPN scoreboard & schedule JSON
        assertTrue(parseBoard(JSONObject("{}"), "NFL", now).isEmpty())
        assertTrue(parseBoard(JSONObject("""{"events":[]}"""), "NBA", now).isEmpty())
        assertTrue(
            parseBoard(
                JSONObject("""{"events":[{"id":"123","competitions":[]}]}"""),
                "NHL",
                now,
            ).isEmpty()
        )
        assertTrue(parseSchedule(JSONObject("""{"events":[]}"""), "MLB").isEmpty())
        assertTrue(events(emptyList(), emptyMap(), now).isEmpty())

        // Zero sports matches with non-sports channels & empty EPG
        val nonSportsChannels = listOf(
            liveItem("--- NEWS ---", "sep", url = ""),
            liveItem("US| CNN HD", "cnn", epgId = "cnn.us"),
            liveItem("US| HGTV FHD", "hgtv", epgId = "hgtv.us"),
        )
        val rankedEmpty =
            enrichAndRankSportsMatches(
                espnMatches = emptyList(),
                channels = nonSportsChannels,
                programs = emptyMap(),
                nowMs = now,
                prefs = emptyMap<String, Any?>(),
            )
        assertTrue(rankedEmpty.isEmpty())

        // gameStats handles explicit JSON null scores without rendering literal "null"
        val statsJson = JSONObject(
            """
            {
              "header": {
                "competitions": [{
                  "status": {"type": {"state": "pre", "shortDetail": "7:00 PM"}},
                  "competitors": [
                    {"homeAway": "away", "score": null, "team": {"id": "1", "abbreviation": "DET", "displayName": "Detroit Lions"}},
                    {"homeAway": "home", "score": null, "team": {"id": "2", "abbreviation": "CHI", "displayName": "Chicago Bears"}}
                  ]
                }]
              }
            }
            """.trimIndent()
        )
        val stats = gameStats(statsJson)
        assertFalse(stats.score.contains("null", ignoreCase = true))
        assertTrue(stats.teamSummaries.all { it.score == "–" })

        // Offline ESPN API in Main.ensureScorePolling sets scoreNote = "Scores unavailable" with 0 crashes
        val offlineLatch = CountDownLatch(leagues.size)
        val ctrl = Robolectric.buildActivity(Main::class.java)
        val a = ctrl.get()
        a.sportsReader = { _, _ ->
            offlineLatch.countDown()
            throw UnknownHostException("site.api.espn.com")
        }
        try {
            ctrl.setup()
            idleUntil { a.initialized }
            a.channels = nonSportsChannels
            a.ensureScorePolling()
            idleUntil(10_000) { offlineLatch.count == 0L && a.scoreNote == "Scores unavailable" }
            assertEquals("Scores unavailable", a.scoreNote)
            assertTrue(a.liveMatches.isEmpty())
        } finally {
            ctrl.pause().stop().destroy()
        }
    }

    // =========================================================================
    // Scenario 4: Slow/offline Wi-Fi timeouts and error recovery
    // =========================================================================

    @Test
    fun scenario4_timeoutsRecoveryPolicyHealthSweeperAndMetadataEnricherOfflineResilience() = runBlocking {
        // 1) LoadErrorHandlingPolicy: permanent HTTP fails fast; transient timeouts/5xx get bounded non-negative backoff
        val livePolicy = LanternLoadErrorHandlingPolicy(isLive = true)
        for (permCode in listOf(400, 401, 403, 404, 410)) {
            assertEquals(C.TIME_UNSET, livePolicy.getRetryDelayMsFor(loadErrorInfo(httpCodeException(permCode))))
        }
        assertEquals(
            C.TIME_UNSET,
            livePolicy.getRetryDelayMsFor(loadErrorInfo(ParserException.createForMalformedManifest("bad", null))),
        )
        val timeoutDelay = livePolicy.getRetryDelayMsFor(loadErrorInfo(SocketTimeoutException("slow wifi"), errorCount = 2))
        assertTrue(timeoutDelay in 1000L..1250L)

        // 2) StreamReconnectManager + PlaybackWatchdog bounded recovery
        val reconnect = StreamReconnectManager(maxLiveRetries = 3, maxLiveEdgeSnaps = 2)
        repeat(3) {
            val action = reconnect.onError(SocketTimeoutException("timeout"), isLive = true)
            assertTrue(action is RecoveryAction.SilentReconnect)
            assertTrue((action as RecoveryAction.SilentReconnect).delayMs >= 0L)
        }
        assertEquals(RecoveryAction.FailoverOrFail, reconnect.onError(SocketTimeoutException("timeout"), isLive = true))
        reconnect.onHealthyPlayback(30_000L)
        assertFalse(reconnect.isExhausted)

        // 3) ChannelHealthSweeper handles offline/failing prober & keeps standalone dead channels visible at bottom
        val sweeper = ChannelHealthSweeper(context = context, prober = { throw SocketTimeoutException("offline") })
        val ch1 = liveItem("US| ESPN FHD", "espn1", url = "https://example.invalid/1.m3u8")
        val ch2 = liveItem("US| ESPN HD", "espn2", url = "https://example.invalid/2.m3u8")
        val ch3 = liveItem("US| CNN HD", "cnn1", url = "https://example.invalid/3.m3u8")
        assertFalse(sweeper.probeStream(ch1.url))
        assertFalse(sweeper.probeImage("https://example.invalid/broken.jpg"))
        assertTrue(sweeper.isImageKnownBroken("https://example.invalid/broken.jpg"))

        // Only ch1 is dead in ESPN family (ch2 is unknown) -> ch1 hidden; CNN (only channel in family) is dead -> kept at bottom
        sweeper.markStreamDead(ch3.id, ch3.url)
        val ordered = sweeper.filterAndOrderChannels(listOf(ch3, ch1, ch2))
        assertEquals(listOf(ch2.id, ch3.id), ordered.map { it.id })

        // 4) MetadataEnricher offline/empty/null JSON safety + TitleScrubber formatRating NaN/Infinity guard
        val vod = Item("Example Movie (2023)", "https://example.invalid/m.mp4", R.drawable.ridge, version = "v1")
        assertNull(MetadataEnricher.enrich(vod, tmdbKey = "key") { throw SocketTimeoutException("offline") })
        assertNull(MetadataEnricher.enrich(vod) { "" })
        assertNull(MetadataEnricher.parseTvMaze(JSONObject("""{"status":404,"summary":null,"premiered":null}""")))
        assertNull(MetadataEnricher.parseItunesMovie(JSONObject("""{"results":[{}]}"""), ArtworkQuery("Test", 2023, false)))
        assertNull(MetadataEnricher.enrich(vod, tmdbKey = "key") { url ->
            if ("/search/" in url) """{"results":[{"id":123,"title":"Example Movie"}]}""" else "{}"
        })

        assertEquals("", formatRating("NaN"))
        assertEquals("", formatRating("Infinity"))
        assertEquals("", formatRating("-Infinity"))
        assertEquals("", cleanChannelName("   ").displayTitle)
        assertEquals("", cleanChannelName("null").displayTitle)
        assertEquals("", cleanVodTitle("").title)
        assertEquals("", formatRuntime("999999999999"))
        assertEquals("", cleanSynopsis("<p>  </p>"))
        val fallbackVisual = buildFallbackVodVisual(Item("", "", 0), "")
        assertTrue(fallbackVisual.monogram.isNotEmpty())
        assertTrue(fallbackVisual.fallbackSynopsis.isNotEmpty())
    }

    // =========================================================================
    // Scenario 5: Rapid Channel Up/Down zapping & failover exhaustion
    // =========================================================================

    @Test
    fun scenario5_rapidZappingCoalescesWithoutPlayerLeaksAndFailoverExhaustsCleanly() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val p = Playback(context, scope)
        try {
            val espn4k = liveItem("4K| ESPN UHD", "espn_4k", epgId = "espn.us", url = raw(R.raw.river))
            val espnFhd = liveItem("US| ESPN FHD", "espn_fhd", epgId = "espn.us", url = raw(R.raw.field))
            val espnHd = liveItem("US| ESPN HD", "espn_hd", epgId = "espn.us", url = raw(R.raw.harbor))
            val espnRaw = liveItem("ESPN RAW", "espn_raw", epgId = "espn.us", url = raw(R.raw.night))
            val espnEast = liveItem("ESPN East", "espn_east", epgId = "espn.us", url = raw(R.raw.tide))
            val cnn = liveItem("US| CNN HD", "cnn", epgId = "cnn.us", url = raw(R.raw.blue))
            val channels = listOf(espn4k, espnFhd, espnHd, espnRaw, espnEast, cnn)
            p.channelsProvider = { channels }

            // Rapidly zap through 25 channel switches
            repeat(25) { step ->
                p.start(channels[step % channels.size])
                idleMainLooper(10)
                assertTrue(p.lifecycleGuard.activePlayerCount.get() <= 1)
            }
            assertEquals(1, p.lifecycleGuard.activePlayerCount.get())

            // Rapid zap coalescing via PlayerLifecycleGuard.scheduleZap executes only the final target
            val zapExecuted = AtomicInteger(0)
            var finalZappedId = ""
            repeat(15) { step ->
                val target = channels[(step + 1) % channels.size]
                p.lifecycleGuard.scheduleZap(scope, delayMs = 60L) {
                    zapExecuted.incrementAndGet()
                    finalZappedId = target.id
                    p.start(target)
                }
            }
            Thread.sleep(100)
            idleMainLooper(150)
            assertEquals(1, zapExecuted.get())
            assertEquals(channels[15 % channels.size].id, finalZappedId)
            assertEquals(1, p.lifecycleGuard.activePlayerCount.get())

            // Start on espn4k and drive failover exhaustion through max 3 auto hops
            p.start(espn4k)
            idleMainLooper(40)
            val err = PlaybackException("Stream failed", null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
            repeat(4) { hop ->
                repeat(3) {
                    p.recover(err)
                    idleMainLooper(20)
                    p.retry?.cancel()
                    p.retry = null
                }
                p.recover(err)
                idleMainLooper(40)
                if (hop < 3) {
                    assertFalse("Hop ${hop + 1} should auto-failover", p.failed)
                    assertEquals(hop + 1, p.failoverManager.autoFailoverHops)
                }
            }
            // After 3 auto hops, 4th failure stops cleanly without looping
            assertTrue(p.failed)
            assertEquals("Can’t play this stream.", p.status)
            assertEquals(3, p.failoverManager.autoFailoverHops)
            assertNull(p.player)
            assertEquals(0, p.lifecycleGuard.activePlayerCount.get())
            // Manual backup remains available even after auto-failover exhaustion
            assertNotNull(p.availableBackups().firstOrNull())

            // When all mirrors hit MIN_SCORE (-10), pickBestMirror stays stable and does not oscillate
            channels.forEach { ch -> repeat(5) { p.mirrorHealth.recordFailure(ch.id) } }
            val picked = pickBestMirror(espn4k, channels, p.mirrorHealth, enabled = true)
            assertEquals(espn4k.id, picked.id)

            // Pure-noise channel names do not crash analyzeChannelName
            val noiseSig = StreamFailoverManager.analyzeChannelName("4K| US| [FHD] ###")
            assertEquals("", noiseSig.exactNormalized)
            assertEquals("", noiseSig.regionalNormalized)
        } finally {
            p.release()
            idleMainLooper(50)
            assertEquals(0, p.lifecycleGuard.activePlayerCount.get())
            scope.cancel()
        }
    }
}
