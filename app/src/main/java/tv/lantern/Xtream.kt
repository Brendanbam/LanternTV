package tv.lantern

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.net.*
import java.net.HttpURLConnection
import java.security.KeyStore
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import org.json.*

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

class Account(val base: String, val user: String, val password: String) {
    private val query = "username=" + enc(user) + "&password=" + enc(password)
    val guide
        get() = "$base/xmltv.php?$query"

    val key = hash("$base|$user")

    fun api(action: String = "") =
        "$base/player_api.php?$query" + if (action.isEmpty()) "" else "&action=$action"

    fun media(type: String, id: String, ext: String) =
        "$base/$type/" + enc(user) + "/" + enc(password) + "/$id.$ext"

    companion object {
        fun parse(server: String, port: String, user: String, pass: String): Account {
            val host = server.trim().trimEnd('/')
            val uri = URI(if ("://" in host) host else "https://$host")
            val scheme = uri.scheme?.lowercase()
            require(
                scheme in setOf("http", "https") &&
                    uri.host != null &&
                    uri.userInfo == null &&
                    uri.query == null &&
                    uri.fragment == null &&
                    uri.path.orEmpty().isEmpty() &&
                    !host.endsWith(':')
            )
            val n =
                if (port.isBlank()) uri.port
                else
                    port.trim().toInt().also {
                        require(it in 1..65535 && (uri.port == -1 || it == uri.port))
                    }
            require(n == -1 || n in 1..65535)
            require(user.isNotBlank() && pass.isNotEmpty())
            val defaultPort = if (scheme == "https") 443 else 80
            return Account(
                "$scheme://" + uri.host + (if (n == -1 || n == defaultPort) "" else ":$n"),
                user.trim(),
                pass,
            )
        }
    }
}

object Vault {
    private const val alias = "LanternXtream"

    internal fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.getKey(alias, null) as? SecretKey
            ?: KeyGenerator.getInstance("AES", "AndroidKeyStore")
                .apply {
                    init(
                        KeyGenParameterSpec.Builder(
                                alias,
                                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                            )
                            .setBlockModes("GCM")
                            .setEncryptionPaddings("NoPadding")
                            .build()
                    )
                }
                .generateKey()
    }

    private fun prefs(c: Context) = c.getSharedPreferences("xtream", 0)

    fun saved(c: Context) = prefs(c).contains("account")

    fun write(c: Context, a: Account?) {
        if (a == null) {
            check(prefs(c).edit().clear().commit())
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = JSONArray().put(a.base).put(a.user).put(a.password).toString().toByteArray()
        val value = Base64.encodeToString(cipher.iv + cipher.doFinal(data), Base64.NO_WRAP)
        check(prefs(c).edit().putString("account", value).commit())
    }

    fun read(c: Context): Account {
        val bytes =
            Base64.decode(requireNotNull(prefs(c).getString("account", null)), Base64.NO_WRAP)
        if (bytes.size <= 12) throw java.security.GeneralSecurityException("Corrupted vault data")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        val a = JSONArray(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
        return Account.parse(a.getString(0), "", a.getString(1), a.getString(2))
    }
}

class Rejected(val reason: Reason = Reason.DENIED) : Exception() {
    enum class Reason(val explanation: String) {
        UNAUTHORIZED("Server returned HTTP 401. Verify the server address and Xtream login."),
        FORBIDDEN("Server returned HTTP 403. Ask your provider whether this app and network are allowed."),
        EXPIRED("Your provider reported an expired subscription."),
        DISABLED("Your provider reported a disabled or suspended account."),
        INACTIVE("Your provider did not report an active account. Check your subscription status."),
        UNKNOWN("The server sent an unrecognized sign-in response. Verify the Xtream server address."),
        DENIED("Provider declined the login. Check the username and password, including spaces."),
    }
}

class ProviderHttp(val status: Int) : java.io.IOException()

private const val MAX_CATALOG_BYTES = 48 * 1024 * 1024

private val activeWorkerConnections = ThreadLocal<MutableSet<HttpURLConnection>>()

private class BoundedCancelableInputStream(
    private val upstream: InputStream,
    private val handle: ReadHandle?,
    private val maxBytes: Int = MAX_CATALOG_BYTES,
) : InputStream() {
    private var total = 0

    override fun read(): Int {
        handle?.checkActive()
        val b = upstream.read()
        if (b >= 0) {
            total++
            require(total <= maxBytes)
        }
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        handle?.checkActive()
        val n = upstream.read(b, off, len)
        if (n > 0) {
            total += n
            require(total <= maxBytes)
        }
        return n
    }

    override fun close() {
        upstream.close()
    }
}

internal class AccountConnectTimeout : java.net.SocketTimeoutException()
internal class AccountResponseTimeout : java.net.SocketTimeoutException()

private inline fun <T> openHttpStream(address: String, block: (InputStream) -> T): T {
    val handle = currentRead.get()
    handle?.checkActive()
    val action = address.substringAfter("&action=", "").substringBefore('&')
    val accountCheck = action.isEmpty() && address.contains("/player_api.php?")
    var connected = false
    val onDemandListing = action == "get_vod_streams" || action == "get_series"
    val conn = URL(address).openConnection() as HttpURLConnection
    val workerConns = activeWorkerConnections.get()
    workerConns?.add(conn)
    try {
        if (workerConns == null) handle?.connection = conn
        handle?.checkActive()
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 10000
        conn.readTimeout = if (onDemandListing) 65000 else 25000
        conn.useCaches = false
        if (accountCheck) {
            conn.connect()
            connected = true
            handle?.checkActive()
        }
        when (val code = conn.responseCode) {
            200 -> Unit
            401 -> throw Rejected(Rejected.Reason.UNAUTHORIZED)
            403 -> throw Rejected(Rejected.Reason.FORBIDDEN)
            else -> throw ProviderHttp(code)
        }
        return BoundedCancelableInputStream(conn.inputStream, handle).use(block)
    } catch (timeout: java.net.SocketTimeoutException) {
        if (!accountCheck) throw timeout
        if (!connected) throw AccountConnectTimeout()
        throw AccountResponseTimeout()
    } finally {
        workerConns?.remove(conn)
        if (workerConns == null) handle?.connection = null
        conn.disconnect()
    }
}

private fun request(address: String): String =
    openHttpStream(address) { input ->
        val handle = currentRead.get()
        input.bufferedReader().use { reader ->
            val buf = CharArray(16384)
            buildString {
                while (true) {
                    handle?.checkActive()
                    val n = reader.read(buf)
                    if (n < 0) break
                    require(length + n <= MAX_CATALOG_BYTES)
                    append(buf, 0, n)
                }
            }
        }
    }

private val defaultFetch: (String) -> String = ::request
private val extRegex = Regex("[a-zA-Z0-9]{1,8}")
private val whitespaceRegex = Regex("""\s+""")
private val wrapperArrayKeys =
    setOf("data", "results", "items", "categories", "streams", "movies", "series")
private val categoryThreadCounter = AtomicInteger(1)
private val categoryPool =
    ThreadPoolExecutor(
            4,
            4,
            30L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(),
            ThreadFactory { r ->
                Thread(r, "xtream-cat-${categoryThreadCounter.getAndIncrement()}").apply {
                    isDaemon = true
                }
            },
        )
        .apply { allowCoreThreadTimeOut(true) }

private fun JSONArray.objects() = (0 until length()).asSequence().mapNotNull { optJSONObject(it) }

private fun JSONObject.field(k: String) = optString(k, "").takeUnless { it == "null" }.orEmpty()

private fun JSONObject.countryKey() =
    listOf(
            "country",
            "country_code",
            "origin_country",
            "countries",
            "countryCode",
            "originCountry",
            "production_countries",
        )
        .any { field(it).isNotBlank() && field(it) != "[]" }

private fun JSONObject.artwork(vararg fields: String): String? =
    fields.asSequence().map { field(it).trim() }.firstOrNull(::isWebAddress)

private fun JSONObject.extension() =
    field("container_extension").takeIf { extRegex.matches(it) } ?: "mp4"

private fun String.numeric() = isNotEmpty() && all { it in '0'..'9' }

data class VodCategory(val id: String, val name: String)

class CatalogRequestException(val categories: List<VodCategory>, cause: Exception) :
    Exception(cause)

data class CatalogLoad(
    val items: List<Item>,
    val hiddenByRegion: Int,
    val partial: Boolean = false,
    val categories: List<VodCategory> = emptyList(),
)

private val regionSeparator = Regex("""[|:/•»–—]|\s+-\s+""")
private val vodLabel =
    Regex(
        """(?i)^(?:(?:VOD|Movies|Films|Series|TV Shows)\s+)?(?:US|USA|United States)(?:\s+(?:VOD|Movies|Films|Series|TV Shows))?$"""
    )

private fun isUSVodGroup(group: String): Boolean =
    group.split(regionSeparator).any { segment ->
        vodLabel.matches(segment.trim().trim('[', ']', '(', ')').replace(".", "").trim())
    }

private val englishPrefix =
    Regex("""(?i)^\s*(?:[|\[(]\s*EN\s*[|\])]|(?:EN|ENGLISH)(?=\s|[|:/–—-]|$))""")
private val englishCollections =
    setOf(
        "4K NETFLIX MOVIES",
        "APPLE+ KIDS",
        "APPLE+ MOVIES",
        "DISNEY+ KIDS",
        "DISNEY+ MOVIES",
        "NETFLIX KIDS",
        "NETFLIX MOVIES",
        "RATED R",
        "TOP IMDB/OSCAR MOVIES",
    )

private val excludedEnglishVodGroups =
    setOf(
        "[EN] TURKISH SERIES",
        "[EN] KOREAN SERIES",
        "[EN] WORLD CUP 2026",
        "[EN] 3D MOVIES",
        "[EN] YOGA/EXERCISE/FITNESS",
        "[EN] QUIBI ORIGINALS",
    )

internal fun isEnglishVodGroup(name: String): Boolean {
    val label = name.trim().uppercase(java.util.Locale.ROOT).replace(whitespaceRegex, " ")
    if (label in excludedEnglishVodGroups) return false
    return englishPrefix.containsMatchIn(label) || label in englishCollections
}

internal fun vodCategorySortRank(name: String, series: Boolean): Int {
    val norm =
        name.trim()
            .uppercase(java.util.Locale.ROOT)
            .replace(Regex("""^\[EN\]\s*"""), "")
            .replace(whitespaceRegex, " ")
            .trim()
    return if (series) {
        when {
            norm == "SERIES 4K" || norm == "4K" || norm == "LATEST SERIES" -> 0
            norm.startsWith("NETFLIX") ||
                norm.startsWith("AMAZON PRIME") ||
                norm.startsWith("HULU") ||
                norm.startsWith("HBO") ||
                norm.startsWith("APPLE") ||
                norm.startsWith("DISNEY") -> 1
            norm in setOf("SERIES", "TVSHOWS", "TV SHOWS", "UK SERIES", "CLASSIC SERIES") -> 2
            norm in setOf("DOCUMENTARY", "KIDS") -> 3
            else -> 4
        }
    } else {
        when {
            norm == "MOVIES 4K" || norm == "4K" || norm == "NEW RELEASES" -> 0
            norm.startsWith("NETFLIX") ||
                norm.startsWith("HBO") ||
                norm.startsWith("AMAZON PRIME") ||
                norm.startsWith("DISNEY") && !norm.contains("SHORTS") ||
                norm.startsWith("APPLE") -> 1
            norm in
                setOf(
                    "ACTION/WAR",
                    "THRILLER",
                    "COMEDY",
                    "DRAMA/ROMANCE",
                    "CRIME/MYSTERY",
                    "SCI-FI/FANTASY",
                    "ADVENTURE",
                    "SUPER HEROS",
                ) -> 2
            norm in
                setOf(
                    "CLASSIC",
                    "WESTERN",
                    "FAMILY/CHILDREN",
                    "DOCUMENTARY",
                    "HORROR",
                    "STAND-UP COMEDY",
                    "BRITISH",
                ) -> 3
            else -> 4
        }
    }
}

class Xtream(
    val account: Account,
    private val includeUntaggedVod: Boolean = false,
    private val fetch: (String) -> String = defaultFetch,
) {
    var hls = true
    private val fetchLock = Any()

    fun authenticate() {
        val user = JSONObject(fetch(account.api())).getJSONObject("user_info")
        // Require explicit success. Never use a subscription status alone as authorization.
        val status = user.optString("status", "Active").trim().lowercase()
        when (status) {
            "expired" -> throw Rejected(Rejected.Reason.EXPIRED)
            "disabled", "banned", "suspended" -> throw Rejected(Rejected.Reason.DISABLED)
        }
        when (user.opt("auth")?.toString()?.trim()?.lowercase()) {
            "1", "true" -> Unit
            "0", "false" -> throw Rejected()
            else -> throw Rejected(Rejected.Reason.UNKNOWN)
        }
        if (status != "active") throw Rejected(Rejected.Reason.INACTIVE)
        val types = user.optJSONArray("allowed_output_formats")?.toString().orEmpty()
        hls = !types.contains("\"ts\"") || types.contains("\"m3u8\"")
    }

    private inline fun <T> withCatalogReader(
        action: String,
        syncFetch: Boolean = false,
        block: (JsonReader) -> T,
    ): T {
        currentRead.get()?.checkActive()
        val address = account.api(action)
        if (fetch === defaultFetch) {
            return openHttpStream(address) { rawStream ->
                JsonReader(utf8ReaderSkippingBom(BufferedInputStream(rawStream, 32768))).use { reader ->
                    reader.isLenient = true
                    block(reader)
                }
            }
        }
        val body = if (syncFetch) synchronized(fetchLock) { fetch(address) } else fetch(address)
        val sr = StringReader(body)
        if (body.startsWith('\uFEFF')) sr.skip(1)
        return JsonReader(sr).use { reader ->
            reader.isLenient = true
            block(reader)
        }
    }

    private inline fun streamCatalogObjects(
        reader: JsonReader,
        onObject: (JsonReader) -> Unit,
    ) {
        val handle = currentRead.get()
        when (reader.peek()) {
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray()
                while (reader.hasNext()) {
                    handle?.checkActive()
                    if (reader.peek() == JsonToken.BEGIN_OBJECT) onObject(reader)
                    else reader.skipValue()
                }
                reader.endArray()
            }
            JsonToken.BEGIN_OBJECT -> {
                var handledWrapperArray = false
                var sawNumericObject = false
                var sawUnexpectedEntry = false
                reader.beginObject()
                while (reader.hasNext()) {
                    handle?.checkActive()
                    val key = reader.nextName()
                    if (
                        !handledWrapperArray &&
                            key in wrapperArrayKeys &&
                            reader.peek() == JsonToken.BEGIN_ARRAY
                    ) {
                        handledWrapperArray = true
                        reader.beginArray()
                        while (reader.hasNext()) {
                            handle?.checkActive()
                            if (reader.peek() == JsonToken.BEGIN_OBJECT) onObject(reader)
                            else reader.skipValue()
                        }
                        reader.endArray()
                    } else if (
                        !handledWrapperArray &&
                            key.numeric() &&
                            reader.peek() == JsonToken.BEGIN_OBJECT
                    ) {
                        sawNumericObject = true
                        onObject(reader)
                    } else {
                        sawUnexpectedEntry = true
                        reader.skipValue()
                    }
                }
                reader.endObject()
                if (!handledWrapperArray && (!sawNumericObject || sawUnexpectedEntry)) {
                    throw JSONException("Unexpected catalog response shape")
                }
            }
            else -> throw JSONException("Unexpected catalog response shape")
        }
    }

    private fun fetchCategoryMap(kind: String): Map<String, String> =
        runCatching {
                val out = LinkedHashMap<String, String>()
                withCatalogReader("get_${kind}_categories") { reader ->
                    streamCatalogObjects(reader) { objReader ->
                        var catId = ""
                        var catName = ""
                        objReader.beginObject()
                        while (objReader.hasNext()) {
                            when (objReader.nextName()) {
                                "category_id" -> catId = objReader.nextScalarString()
                                "category_name" -> catName = objReader.nextScalarString()
                                else -> objReader.skipValue()
                            }
                        }
                        objReader.endObject()
                        if (catId.isNotBlank()) out[catId] = catName
                    }
                }
                out
            }
            .getOrDefault(emptyMap())

    fun library(kind: String): List<Item> = loadCatalog(kind).items

    private data class CategoryResult(
        val index: Int,
        val items: List<Item>,
        val hidden: Int,
        val error: Exception? = null,
    )

    fun loadCatalog(
        kind: String,
        categoryFirst: Boolean = false,
        category: VodCategory? = null,
    ): CatalogLoad {
        val groups =
            if (category != null) mapOf(category.id to category.name)
            else fetchCategoryMap(kind)
        val series = kind == "series"
        val live = kind == "live"
        val action = if (series) "get_series" else "get_${kind}_streams"
        val eligible =
            if (live) groups.entries.filter { (id, name) ->
                id.numeric() && usChannel(mapOf("group-title" to name), "", "")
            }
            else
                groups.entries
                    .filter { (id, name) ->
                        id.numeric() &&
                            (includeUntaggedVod || isUSVodGroup(name) || isEnglishVodGroup(name))
                    }
                    .sortedBy { (_, name) -> vodCategorySortRank(name, series) }

        val available = eligible.map { VodCategory(it.key, it.value) }
        val englishCatalog = !live && available.any { isEnglishVodGroup(it.name) }
        var hidden = 0
        // Keep parsed titles only. Each category's JSON is streamed object-by-object without a DOM tree.
        val items = linkedMapOf<String, Item>()

        fun parseAndConsumeAction(
            queryAction: String,
            requestedGroup: String?,
            syncFetch: Boolean,
            onItem: (Item) -> Unit,
        ): Int {
            var localHidden = 0
            val country = CountryTracker()
            val handle = currentRead.get()
            withCatalogReader(queryAction, syncFetch = syncFetch) { reader ->
                streamCatalogObjects(reader) { r ->
                    handle?.checkActive()
                    country.reset()
                    var streamId = ""
                    var seriesIdVal = ""
                    var name = ""
                    var titleVal = ""
                    var categoryId = ""
                    var categoryIds: MutableList<String>? = null
                    var categoryName = ""
                    var epgChannelId = ""
                    var containerExtension = ""
                    var genre = ""
                    var cover = ""
                    var coverBig = ""
                    var streamIcon = ""
                    var movieImage = ""
                    var added = ""
                    var lastModified = ""
                    var plot = ""
                    var year = ""
                    var releaseDate = ""
                    var duration = ""
                    var rating = ""
                    var castTokens: MutableList<String>? = null
                    var actorTokens: MutableList<String>? = null

                    r.beginObject()
                    while (r.hasNext()) {
                        val key = r.nextName()
                        val cIdx = countryKeyIndex(key)
                        if (cIdx >= 0) {
                            country.readField(cIdx, r)
                            continue
                        }
                        when (key) {
                            "series_id" -> seriesIdVal = r.nextScalarString()
                            "stream_id" -> streamId = r.nextScalarString()
                            "name" -> name = r.nextScalarString()
                            "title" -> titleVal = r.nextScalarString()
                            "category_id" -> categoryId = r.nextScalarString()
                            "category_ids" -> {
                                if (r.peek() == JsonToken.BEGIN_ARRAY) {
                                    val list = ArrayList<String>(4)
                                    r.beginArray()
                                    while (r.hasNext()) {
                                        val v = r.nextScalarString()
                                        if (v.isNotEmpty()) list.add(v)
                                    }
                                    r.endArray()
                                    if (list.isNotEmpty()) categoryIds = list
                                } else {
                                    r.skipValue()
                                }
                            }
                            "category_name" -> categoryName = r.nextScalarString()
                            "epg_channel_id" -> epgChannelId = r.nextScalarString()
                            "container_extension" -> containerExtension = r.nextScalarString()
                            "genre" -> genre = r.nextScalarString()
                            "cover" -> cover = r.nextScalarString()
                            "cover_big" -> coverBig = r.nextScalarString()
                            "stream_icon" -> streamIcon = r.nextScalarString()
                            "movie_image" -> movieImage = r.nextScalarString()
                            "added" -> added = r.nextScalarString()
                            "last_modified" -> lastModified = r.nextScalarString()
                            "plot" -> plot = r.nextScalarString()
                            "year" -> year = r.nextScalarString()
                            "releaseDate" -> releaseDate = r.nextScalarString()
                            "duration" -> duration = r.nextScalarString()
                            "rating" -> rating = r.nextScalarString()
                            "cast" -> castTokens = r.readCastTokens(castTokens)
                            "actors" -> actorTokens = r.readCastTokens(actorTokens)
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()

                    val id = if (series) seriesIdVal else streamId
                    val title = name.ifBlank { titleVal }
                    if (!id.numeric() || title.isBlank() || title.contains("://")) return@streamCatalogObjects

                    val groupNames = buildList {
                        groups[categoryId]?.let(::add)
                        categoryIds?.forEach { cid -> groups[cid]?.let(::add) }
                        if (categoryName.isNotBlank()) add(categoryName)
                        if (requestedGroup != null) add(requestedGroup)
                    }
                    val group = groupNames.firstOrNull().orEmpty()
                    val english = !live && groupNames.any(::isEnglishVodGroup)
                    val allowed =
                        if (english) true
                        else if (country.hasCountryKey()) country.isUs()
                        else if (live)
                            groupNames
                                .ifEmpty { listOf("") }
                                .any { usChannel(mapOf("group-title" to it), title, epgChannelId) }
                        else
                            includeUntaggedVod ||
                                groupNames.any(::isUSVodGroup) ||
                                usChannel(emptyMap(), title, "")
                    if (!allowed) {
                        localHidden++
                        return@streamCatalogObjects
                    }
                    val ext =
                        if (live) {
                            if (hls) "m3u8" else "ts"
                        } else {
                            containerExtension.takeIf { extRegex.matches(it) } ?: "mp4"
                        }
                    val type = if (live) "live" else "movie"
                    val streamUrl = if (series) "" else account.media(type, id, ext)
                    if (!series && !isWebAddress(streamUrl)) return@streamCatalogObjects
                    val artworkUrl =
                        if (series) {
                            cover.trim().takeIf(::isWebAddress)
                                ?: coverBig.trim().takeIf(::isWebAddress)
                                ?: streamIcon.trim().takeIf(::isWebAddress)
                                ?: movieImage.trim().takeIf(::isWebAddress)
                        } else {
                            streamIcon.trim().takeIf(::isWebAddress)
                                ?: cover.trim().takeIf(::isWebAddress)
                                ?: movieImage.trim().takeIf(::isWebAddress)
                        }
                    onItem(
                        Item(
                            title,
                            streamUrl,
                            if (live) R.drawable.field
                            else if (series) R.drawable.harbor else R.drawable.ridge,
                            live,
                            epgChannelId,
                            genre = genre.ifBlank { group },
                            castNames = finishCastList(castTokens, actorTokens),
                            englishVod = english,
                            artworkUrl = artworkUrl,
                            show = if (series) title else "",
                            seriesId = if (series) id else "",
                            version = "${account.key}:$kind:$id:$ext:$added",
                            description = plot,
                            addedAt = added.toLongOrNull() ?: lastModified.toLongOrNull() ?: 0,
                            year = year.ifBlank { releaseDate },
                            duration = duration,
                            rating = rating,
                        )
                    )
                }
            }
            return localHidden
        }

        var partial = false
        var failure: Exception? = null
        var hadResponse = false

        fun fetchBulk() {
            try {
                hidden +=
                    parseAndConsumeAction(action, null, syncFetch = false) { item ->
                        items.putIfAbsent(item.id, item)
                    }
                hadResponse = true
                partial = false
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                failure = error
            }
        }

        fun fetchCategories() {
            val start = System.nanoTime()
            val budgetNs = if (live) 40_000_000_000L else 85_000_000_000L
            val parentRead = currentRead.get()
            if (eligible.size <= 1 || (eligible.size <= 2 && fetch !== defaultFetch)) {
                var succeeded = 0
                for ((id, name) in eligible) {
                    parentRead?.checkActive()
                    val elapsed = System.nanoTime() - start
                    if (items.isNotEmpty() && elapsed > budgetNs) break
                    try {
                        hidden +=
                            parseAndConsumeAction("$action&category_id=$id", name, syncFetch = false) {
                                item ->
                                items.putIfAbsent(item.id, item)
                            }
                        hadResponse = true
                        succeeded++
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        failure = error
                    }
                }
                partial = succeeded < eligible.size
                return
            }

            val completion = ExecutorCompletionService<CategoryResult>(categoryPool)
            val futures = ArrayList<Future<CategoryResult>>(eligible.size)
            val results = arrayOfNulls<CategoryResult>(eligible.size)
            val conns = ConcurrentHashMap.newKeySet<HttpURLConnection>()
            var completed = 0
            var hasAnyItems = false
            try {
                eligible.forEachIndexed { idx, (id, name) ->
                    futures.add(
                        completion.submit {
                            currentRead.set(parentRead)
                            activeWorkerConnections.set(conns)
                            try {
                                parentRead?.checkActive()
                                val localItems = ArrayList<Item>()
                                val localHidden =
                                    parseAndConsumeAction(
                                        "$action&category_id=$id",
                                        name,
                                        syncFetch = (fetch !== defaultFetch),
                                    ) { item ->
                                        localItems.add(item)
                                    }
                                CategoryResult(idx, localItems, localHidden)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                CategoryResult(idx, emptyList(), 0, e)
                            } finally {
                                activeWorkerConnections.remove()
                                currentRead.remove()
                            }
                        }
                    )
                }

                while (completed < eligible.size) {
                    parentRead?.checkActive()
                    if (Thread.currentThread().isInterrupted) {
                        throw CancellationException("Provider request interrupted")
                    }
                    val elapsed = System.nanoTime() - start
                    if (hasAnyItems && elapsed > budgetNs) break
                    val remainingMs =
                        if (hasAnyItems) ((budgetNs - elapsed) / 1_000_000L).coerceIn(1L, 250L)
                        else 250L
                    val finished =
                        try {
                            completion.poll(remainingMs, TimeUnit.MILLISECONDS)
                        } catch (e: InterruptedException) {
                            Thread.currentThread().interrupt()
                            throw CancellationException("Provider request interrupted")
                        }
                    if (finished != null) {
                        completed++
                        val res =
                            try {
                                finished.get()
                            } catch (e: java.util.concurrent.ExecutionException) {
                                val cause = e.cause
                                if (cause is CancellationException) throw cause
                                CategoryResult(-1, emptyList(), 0, (cause as? Exception) ?: e)
                            }
                        if (res.index >= 0) {
                            results[res.index] = res
                            if (res.items.isNotEmpty()) hasAnyItems = true
                        }
                    }
                }
            } finally {
                futures.forEach { it.cancel(true) }
                conns.forEach { conn -> runCatching { conn.disconnect() } }
            }

            var succeeded = 0
            for (res in results) {
                if (res == null) continue
                hidden += res.hidden
                if (res.error != null) {
                    failure = res.error
                } else {
                    hadResponse = true
                    succeeded++
                    for (item in res.items) {
                        items.putIfAbsent(item.id, item)
                    }
                }
            }
            partial = succeeded < eligible.size
        }

        if (category != null) {
            require(!live && category in available)
            try {
                hidden +=
                    parseAndConsumeAction(
                        "$action&category_id=${category.id}",
                        category.name,
                        syncFetch = false,
                    ) { item ->
                        items.putIfAbsent(item.id, item)
                    }
                hadResponse = true
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                failure = error
            }
        } else if ((categoryFirst || englishCatalog) && eligible.isNotEmpty()) {
            fetchCategories()
            if (items.isEmpty() && failure !is Rejected) fetchBulk()
        } else {
            fetchBulk()
            if (live && items.isEmpty() && failure is java.io.IOException) {
                val http = failure as? ProviderHttp
                if (http == null || http.status >= 500 || http.status == 429) {
                    Thread.sleep(1000)
                    fetchBulk()
                }
            }
            if (items.isEmpty() && eligible.isNotEmpty() && failure !is Rejected) {
                if (live && failure != null) Thread.sleep(2000)
                fetchCategories()
            }
        }
        if (items.isEmpty() && (!hadResponse || partial))
            failure?.let { throw CatalogRequestException(available, it) }
        return CatalogLoad(items.values.toList(), hidden, partial, available)
    }

    // A series response already contains both the episode list and the show metadata.
    private val showInfo = java.util.concurrent.ConcurrentHashMap<String, java.util.Optional<VodDetails>>()

    fun episodes(m: Item): List<Item> {
        require(m.seriesId.numeric())
        val data = JSONObject(fetch(account.api("get_series_info&series_id=" + m.seriesId)))
        val info = data.optJSONObject("info")
        if (!m.englishVod && info != null && info.countryKey() && !usTitle(info)) throw NoUS()
        showInfo[m.seriesId] = java.util.Optional.ofNullable(runCatching { parseVodDetails(info) }.getOrNull())
        val all = data.optJSONObject("episodes") ?: throw NoUS()
        return all.keys()
            .asSequence()
            .flatMap { key ->
                val group = all.optJSONArray(key) ?: JSONArray()
                group.objects().mapNotNull { e ->
                    val id = e.field("id")
                    val ep = e.optInt("episode_num")
                    val season = e.optInt("season", key.toIntOrNull() ?: 0)
                    val meta = e.optJSONObject("info")
                    if (
                        !id.numeric() ||
                            ep < 1 ||
                            season < 0 ||
                            (!m.englishVod &&
                                ((e.countryKey() && !usTitle(e)) ||
                                    (meta != null && meta.countryKey() && !usTitle(meta))))
                    )
                        return@mapNotNull null
                    val ext = e.extension()
                    val episodeUrl = account.media("series", id, ext)
                    if (!isWebAddress(episodeUrl)) return@mapNotNull null
                    m.copy(
                        title = e.field("title").ifBlank { "Episode $ep" },
                        url = episodeUrl,
                        season = season,
                        episode = ep,
                        seriesId = "",
                        parentSeriesId = m.seriesId,
                        artworkUrl =
                            meta?.artwork("movie_image", "cover", "stream_icon")
                                ?: e.artwork("movie_image", "cover", "stream_icon")
                                ?: info?.artwork("cover", "cover_big", "stream_icon")
                                ?: m.artworkUrl,
                        version = "${account.key}:episode:$id:$ext:${e.field("added")}",
                    )
                }
            }
            .sortedWith(compareBy({ it.season }, { it.episode }))
            .toList()
            .also { require(it.isNotEmpty()) }
    }

    fun vodInfo(m: Item): VodDetails? {
        val streamId =
            m.version.split(":").getOrNull(2)?.takeIf { it.numeric() }
                ?: m.url.substringAfterLast('/').substringBefore('.').takeIf { it.numeric() }
                ?: return null
        val raw = fetch(account.api("get_vod_info&vod_id=$streamId")).trim()
        if (!raw.startsWith("{")) return null
        val data = JSONObject(raw)
        return parseVodDetails(data.optJSONObject("info") ?: data.optJSONObject("movie_data") ?: data)
    }

    fun seriesDetails(m: Item): VodDetails? {
        val sid = m.parentSeriesId.ifBlank { m.seriesId }.takeIf { it.numeric() } ?: return null
        showInfo[sid]?.let { return it.orElse(null) }
        val raw = fetch(account.api("get_series_info&series_id=$sid")).trim()
        if (!raw.startsWith("{")) return null
        val data = JSONObject(raw)
        return parseVodDetails(data.optJSONObject("info") ?: data)
    }
}

data class VodDetails(
    val plot: String = "",
    val cast: List<String> = emptyList(),
    val director: String = "",
    val genre: String = "",
    val duration: String = "",
    val releaseDate: String = "",
    val rating: String = "",
    val backdropUrl: String? = null,
    val ageRating: String = "",
    val trailerUrl: String? = null,
)

fun parseVodDetails(info: JSONObject?): VodDetails? {
    if (info == null) return null
    val plot =
        info.field("plot")
            .ifBlank { info.field("description") }
            .ifBlank { info.field("overview") }
            .trim()
    val cast = catalogCast(info)
    val trailer = listOf("youtube_trailer", "trailer_url", "trailer", "trailerUrl")
        .asSequence().map { info.field(it).trim() }
        .firstOrNull { trailerSource(it) != null }
    val director = info.field("director").trim()
    val genre = info.field("genre").trim()
    val duration = info.field("duration").trim()
    val releaseDate =
        info.field("releasedate")
            .ifBlank { info.field("releaseDate") }
            .ifBlank { info.field("year") }
            .trim()
    val rating = info.field("rating").trim()
    val backdropArray = info.optJSONArray("backdrop_path")
    val backdropUrl =
        (0 until (backdropArray?.length() ?: 0))
            .asSequence()
            .mapNotNull { i ->
                backdropArray?.optString(i)?.trim()?.takeUnless { it.equals("null", true) }
            }
            .firstOrNull { isWebAddress(it) }
            ?: info.field("backdrop_path").trim().takeIf { isWebAddress(it) }
            ?: info.field("backdrop").trim().takeIf { isWebAddress(it) }

    if (plot.isEmpty() && cast.isEmpty() && director.isEmpty() && backdropUrl == null && trailer == null) return null
    return VodDetails(
        plot = plot,
        cast = cast,
        director = director,
        genre = genre,
        duration = duration,
        releaseDate = releaseDate,
        rating = rating,
        backdropUrl = backdropUrl,
        trailerUrl = trailer,
    )
}
