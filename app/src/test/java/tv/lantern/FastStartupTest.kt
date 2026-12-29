package tv.lantern

import android.content.Context
import android.os.Looper
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStore
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.Security
import java.security.cert.Certificate
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import org.junit.After
import org.junit.Assert.*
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
class FastStartupTest {
    @Before
    fun installKeyStore() {
        store.clear()
        store["LanternXtream"] = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        Security.removeProvider("AndroidKeyStore")
        Security.addProvider(provider)
    }

    @After
    fun removeKeyStore() {
        store.clear()
        Security.removeProvider("AndroidKeyStore")
    }

    companion object {
        private val store = ConcurrentHashMap<String, Key>()

        @Suppress("DEPRECATION")
        private val provider =
            object : Provider("AndroidKeyStore", 1.0, "Robolectric test AndroidKeyStore") {
                init {
                    putService(
                        object :
                            Service(
                                this,
                                "KeyStore",
                                "AndroidKeyStore",
                                TestKeyStoreSpi::class.java.name,
                                null,
                                null,
                            ) {
                            override fun newInstance(constructorParameter: Any?): Any = TestKeyStoreSpi()
                        }
                    )
                }
            }

        class TestKeyStoreSpi : KeyStoreSpi() {
            override fun engineGetKey(alias: String, password: CharArray?): Key? = store[alias]
            override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
            override fun engineGetCertificate(alias: String): Certificate? = null
            override fun engineGetCreationDate(alias: String): Date? = null
            override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<Certificate>?) {
                store[alias] = key
            }
            override fun engineSetKeyEntry(alias: String, key: ByteArray, chain: Array<Certificate>?) = Unit
            override fun engineSetCertificateEntry(alias: String, cert: Certificate) = Unit
            override fun engineDeleteEntry(alias: String) {
                store.remove(alias)
            }
            override fun engineAliases(): Enumeration<String> = Collections.enumeration(store.keys)
            override fun engineContainsAlias(alias: String): Boolean = store.containsKey(alias)
            override fun engineSize(): Int = store.size
            override fun engineIsKeyEntry(alias: String): Boolean = store.containsKey(alias)
            override fun engineIsCertificateEntry(alias: String): Boolean = false
            override fun engineGetCertificateAlias(cert: Certificate): String? = null
            override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
            override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
        }
    }

    private val account = Account.parse("https://provider.example", "8443", "viewer", "secret123")

    private fun idleUntil(timeoutMs: Long = 5000, condition: () -> Boolean) {
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            looper.idleFor(25, TimeUnit.MILLISECONDS)
            if (condition()) return
            Thread.sleep(10)
        }
        looper.idleFor(25, TimeUnit.MILLISECONDS)
        assertTrue("Timed out waiting for condition", condition())
    }

    @Test
    fun catalogCacheRoundTripAndClear() {
        val ctx = RuntimeEnvironment.getApplication()
        CatalogCache.clear(ctx, account)

        val vodCategories = listOf(VodCategory("10", "US | Action"), VodCategory("11", "US | Comedy"))
        val seriesCategories = listOf(VodCategory("20", "US | Drama"))

        val movie =
            Item(
                title = "Midnight Signal",
                url = account.media("movie", "101", "mkv"),
                art = R.drawable.ridge,
                channel = "",
                genre = "Action",
                version = "${account.key}:vod:101:mkv:1700000100",
                description = "A signal intercepts a quiet station.",
                englishVod = true,
                artworkUrl = "https://art.example/movie101.jpg",
                addedAt = 1700000100L,
                year = "2024",
                duration = "118 min",
                rating = "8.1",
                castNames = listOf("Alice Reed", "Ben Cole"),
            )
        val series =
            Item(
                title = "Harbor Lights",
                url = "",
                art = R.drawable.harbor,
                genre = "Drama",
                show = "Harbor Lights",
                seriesId = "202",
                version = "${account.key}:series:202:mp4:1700000200",
                description = "Dockside mystery series.",
                englishVod = false,
                artworkUrl = "https://art.example/series202.jpg",
                addedAt = 1700000200L,
                year = "2023",
                duration = "45 min",
                rating = "8.7",
                castNames = listOf("Claire Vance"),
            )

        CatalogCache.save(ctx, account, "vod", listOf(movie), vodCategories)
        CatalogCache.save(ctx, account, "series", listOf(series), seriesCategories)

        val restored = CatalogCache.read(ctx, account)
        assertEquals(listOf(movie), restored.vod)
        assertEquals(listOf(series), restored.series)
        assertEquals(movie.id, restored.vod.single().id)
        assertEquals(series.seriesKey, restored.series.single().seriesKey)
        assertEquals(vodCategories, restored.categories["vod"])
        assertEquals(seriesCategories, restored.categories["series"])

        // Different account does not see cached items.
        val otherAccount = Account.parse("https://other.example", "", "other", "pass")
        val otherRestored = CatalogCache.read(ctx, otherAccount)
        assertTrue(otherRestored.vod.isEmpty())
        assertTrue(otherRestored.series.isEmpty())

        // Tampered ciphertext fails AES/GCM authentication.
        val vodFile = File(ctx.cacheDir, "catalog-vod-${account.key}")
        assertTrue(vodFile.exists())
        val raw = vodFile.readBytes()
        raw[raw.lastIndex] = (raw[raw.lastIndex].toInt() xor 0xFF).toByte()
        vodFile.writeBytes(raw)
        assertTrue(runCatching { CatalogCache.read(ctx, account) }.exceptionOrNull() is AEADBadTagException)

        CatalogCache.clear(ctx, account)
        val cleared = CatalogCache.read(ctx, account)
        assertTrue(cleared.vod.isEmpty())
        assertTrue(cleared.series.isEmpty())
        assertTrue(cleared.categories.isEmpty())
    }

    @Test
    fun cacheFirstLaunchHydratesBeforeBlockedAuthenticateReturns() {
        val app = RuntimeEnvironment.getApplication()
        Vault.write(app, account)

        val cachedChannel =
            Item(
                title = "Cached Sports US",
                url = account.media("live", "1", "m3u8"),
                art = R.drawable.field,
                live = true,
                channel = "sports1",
                genre = "Sports",
                version = "${account.key}:live:1:m3u8:1700000001",
                artworkUrl = "https://art.example/ch1.png",
            )
        val cachedMovie =
            Item(
                title = "Cached Movie",
                url = account.media("movie", "11", "mp4"),
                art = R.drawable.ridge,
                genre = "Thriller",
                version = "${account.key}:vod:11:mp4:1700000011",
                addedAt = 1700000011L,
            )
        val cachedShow =
            Item(
                title = "Cached Show",
                url = "",
                art = R.drawable.harbor,
                genre = "Drama",
                show = "Cached Show",
                seriesId = "22",
                version = "${account.key}:series:22:mp4:1700000022",
                addedAt = 1700000022L,
            )
        val vodCats = listOf(VodCategory("1", "US | Thriller"))
        val seriesCats = listOf(VodCategory("2", "US | Drama"))

        LiveCache.save(app, account, listOf(cachedChannel))
        CatalogCache.save(app, account, "vod", listOf(cachedMovie), vodCats)
        CatalogCache.save(app, account, "series", listOf(cachedShow), seriesCats)

        val fmt =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z").withZone(ZoneOffset.UTC)
        val now = Instant.now()
        val start = fmt.format(now.minusSeconds(1800))
        val stop = fmt.format(now.plusSeconds(1800))
        File(app.filesDir, "guide")
            .writeText(
                """<tv><programme channel="sports1" start="$start" stop="$stop"><title>Cached Pregame</title></programme></tv>"""
            )
        app.getSharedPreferences("lantern", Context.MODE_PRIVATE)
            .edit()
            .putString("guideUri", XGUIDE)
            .putLong("guideOK", now.toEpochMilli())
            .putLong("guideTry", now.toEpochMilli())
            .commit()

        val authGate = CountDownLatch(1)
        val authStarted = CountDownLatch(1)
        val ctrl = Robolectric.buildActivity(Main::class.java)
        val a = ctrl.get()
        a.xtreamFactory = { acc, untagged ->
            Xtream(acc, untagged) { url ->
                val action = url.substringAfter("&action=", "").substringBefore('&')
                when (action) {
                    "" -> {
                        authStarted.countDown()
                        authGate.await(10, TimeUnit.SECONDS)
                        """{"user_info":{"auth":1,"status":"Active","allowed_output_formats":["m3u8"]}}"""
                    }
                    "get_live_categories" -> """[{"category_id":"5","category_name":"US | Sports"}]"""
                    "get_live_streams" -> """[{"stream_id":1,"name":"Fresh Sports US","category_id":"5","epg_channel_id":"sports1"}]"""
                    "get_vod_categories" -> """[{"category_id":"1","category_name":"US | Thriller"}]"""
                    "get_vod_streams" -> """[{"stream_id":11,"name":"Fresh Movie","category_id":"1"}]"""
                    "get_series_categories" -> """[{"category_id":"2","category_name":"US | Drama"}]"""
                    "get_series" -> """[{"series_id":22,"name":"Fresh Show","category_id":"2"}]"""
                    else -> "[]"
                }
            }
        }

        try {
            ctrl.setup()
            // Let the main looper deliver cache results while the network gate stays closed.
            idleUntil { authStarted.count == 0L }
            idleUntil { a.initialized }

            // Home is initialized with local cache while network authenticate() is still blocked.
            assertEquals(1L, authGate.count)
            assertTrue(a.initialized)
            assertEquals("", a.sheet)
            assertEquals(account.key, a.provider?.account?.key)
            assertEquals(listOf("Cached Sports US"), a.channels.map { it.title })
            assertEquals(setOf("Cached Movie", "Cached Show"), a.p.catalog.map { it.title }.toSet())
            assertEquals(vodCats, a.vodCategories["vod"])
            assertEquals(seriesCats, a.vodCategories["series"])
            assertEquals("Cached Pregame", a.programs["sports1"]?.singleOrNull()?.name)

            // Release blocked network auth and verify silent background refresh succeeds.
            authGate.countDown()
            idleUntil {
                a.sectionsLoading.isEmpty() &&
                    a.channels.any { it.title == "Fresh Sports US" } &&
                    a.p.catalog.any { it.title == "Fresh Movie" } &&
                    a.p.catalog.any { it.title == "Fresh Show" }
            }
            assertEquals(listOf("Fresh Sports US"), a.channels.map { it.title })
            assertEquals(setOf("Fresh Movie", "Fresh Show"), a.p.catalog.map { it.title }.toSet())
        } finally {
            authGate.countDown()
            LiveCache.clear(app, account)
            CatalogCache.clear(app, account)
            Vault.write(app, null)
            ctrl.pause().stop().destroy()
        }
    }

    @Test
    fun cachedLaunchStaysOnHomeOnNetworkErrorAndRedirectsOnRejected() {
        val app = RuntimeEnvironment.getApplication()
        Vault.write(app, account)
        val cachedMovie =
            Item(
                title = "Offline Movie",
                url = account.media("movie", "99", "mp4"),
                art = R.drawable.ridge,
                version = "${account.key}:vod:99:mp4:1700000099",
            )
        CatalogCache.save(app, account, "vod", listOf(cachedMovie), listOf(VodCategory("1", "US | Movies")))

        // 1) Network failure with cache -> stays initialized on Home, does NOT open Login.
        val offlineDone = CountDownLatch(1)
        val ctrl1 = Robolectric.buildActivity(Main::class.java)
        val a1 = ctrl1.get()
        a1.xtreamFactory = { acc, untagged ->
            Xtream(acc, untagged) {
                offlineDone.countDown()
                throw java.io.IOException("Offline")
            }
        }
        try {
            ctrl1.setup()
            assertTrue(offlineDone.await(5, TimeUnit.SECONDS))
            idleUntil { a1.initialized && a1.loginStatus.isNotBlank() }
            assertEquals("", a1.sheet)
            assertNotEquals(3, a1.page)
            assertEquals(listOf("Offline Movie"), a1.p.catalog.map { it.title })
        } finally {
            ctrl1.pause().stop().destroy()
        }

        // 2) Explicit Rejected with cache -> redirects to Login sheet.
        val ctrl2 = Robolectric.buildActivity(Main::class.java)
        val a2 = ctrl2.get()
        a2.xtreamFactory = { acc, untagged ->
            Xtream(acc, untagged) { """{"user_info":{"auth":0,"status":"Expired"}}""" }
        }
        try {
            ctrl2.setup()
            idleUntil { a2.initialized && a2.sheet == LOGIN }
            assertEquals(3, a2.page)
            assertEquals(LOGIN, a2.sheet)
        } finally {
            LiveCache.clear(app, account)
            CatalogCache.clear(app, account)
            Vault.write(app, null)
            ctrl2.pause().stop().destroy()
        }
    }

    @Test
    fun uncachedLaunchRedirectsToLoginWhenAuthFailsAndDisconnectClearsCache() {
        val app = RuntimeEnvironment.getApplication()
        Vault.write(app, account)
        LiveCache.clear(app, account)
        CatalogCache.clear(app, account)

        // 1) No cache + IOException -> redirects to Login.
        val ctrl1 = Robolectric.buildActivity(Main::class.java)
        val a1 = ctrl1.get()
        a1.xtreamFactory = { acc, untagged ->
            Xtream(acc, untagged) { throw java.io.IOException("Unreachable") }
        }
        try {
            ctrl1.setup()
            idleUntil { a1.initialized && a1.sheet == LOGIN }
            assertEquals(3, a1.page)
            assertEquals(LOGIN, a1.sheet)
        } finally {
            ctrl1.pause().stop().destroy()
        }

        // 2) loadSection saves CatalogCache and disconnect() clears it.
        val ctrl2 = Robolectric.buildActivity(Main::class.java)
        val a2 = ctrl2.get()
        a2.xtreamFactory = { acc, untagged ->
            Xtream(acc, untagged) { url ->
                when (url.substringAfter("&action=", "").substringBefore('&')) {
                    "" -> """{"user_info":{"auth":1,"status":"Active"}}"""
                    "get_live_categories" -> """[{"category_id":"5","category_name":"US | News"}]"""
                    "get_live_streams" -> """[{"stream_id":7,"name":"US News","category_id":"5"}]"""
                    "get_vod_categories" -> """[{"category_id":"8","category_name":"US | Sci-Fi"}]"""
                    "get_vod_streams" -> """[{"stream_id":17,"name":"Starlight","category_id":"8"}]"""
                    "get_series_categories" -> """[{"category_id":"9","category_name":"US | Mystery"}]"""
                    "get_series" -> """[{"series_id":27,"name":"Pier 9","category_id":"9"}]"""
                    else -> "[]"
                }
            }
        }
        try {
            ctrl2.setup()
            idleUntil {
                a2.initialized &&
                    a2.sectionsLoading.isEmpty() &&
                    a2.p.catalog.any { it.title == "Starlight" } &&
                    a2.p.catalog.any { it.title == "Pier 9" }
            }
            val saved = CatalogCache.read(app, account)
            assertEquals(listOf("Starlight"), saved.vod.map { it.title })
            assertEquals(listOf("Pier 9"), saved.series.map { it.title })
            assertEquals(listOf(VodCategory("8", "US | Sci-Fi")), saved.categories["vod"])

            a2.disconnect()
            idleUntil { a2.provider == null && !Vault.saved(app) }
            val afterDisconnect = CatalogCache.read(app, account)
            assertTrue(afterDisconnect.vod.isEmpty())
            assertTrue(afterDisconnect.series.isEmpty())
            assertTrue(LiveCache.read(app, account).isEmpty())
        } finally {
            LiveCache.clear(app, account)
            CatalogCache.clear(app, account)
            Vault.write(app, null)
            ctrl2.pause().stop().destroy()
        }
    }
}
