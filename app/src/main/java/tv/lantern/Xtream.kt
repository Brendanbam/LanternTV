package tv.lantern

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.*
import java.net.HttpURLConnection
import java.security.KeyStore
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
            val scheme = uri.scheme.lowercase()
            require(
                scheme in setOf("http", "https") &&
                    uri.host != null &&
                    uri.userInfo == null &&
                    uri.query == null &&
                    uri.fragment == null &&
                    uri.path.isEmpty() &&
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
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        val a = JSONArray(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
        return Account.parse(a.getString(0), "", a.getString(1), a.getString(2))
    }
}

class Rejected : Exception()

class ProviderHttp(val status: Int) : java.io.IOException()

private fun request(address: String): String {
    val handle = currentRead.get()
    handle?.checkActive()
    val action = address.substringAfter("&action=", "").substringBefore('&')
    val onDemandListing = action == "get_vod_streams" || action == "get_series"
    val conn = URL(address).openConnection() as HttpURLConnection
    try {
        handle?.connection = conn
        handle?.checkActive()
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 10000
        conn.readTimeout = if (onDemandListing) 65000 else 25000
        conn.useCaches = false
        if (conn.responseCode in listOf(401, 403)) throw Rejected()
        if (conn.responseCode != 200) throw ProviderHttp(conn.responseCode)
        return conn.inputStream.bufferedReader().use { reader ->
            val buf = CharArray(16384)
            buildString {
                while (true) {
                    handle?.checkActive()
                    val n = reader.read(buf)
                    if (n < 0) break
                    require(length + n <= 48 * 1024 * 1024)
                    append(buf, 0, n)
                }
            }
        }
    } finally {
        handle?.connection = null
        conn.disconnect()
    }
}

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
    field("container_extension").takeIf { it.matches(Regex("[a-zA-Z0-9]{1,8}")) } ?: "mp4"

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

private fun isEnglishVodGroup(name: String): Boolean {
    val label = name.trim().uppercase(java.util.Locale.ROOT).replace(Regex("""\s+"""), " ")
    return englishPrefix.containsMatchIn(label) || label in englishCollections
}

class Xtream(
    val account: Account,
    private val includeUntaggedVod: Boolean = false,
    private val fetch: (String) -> String = ::request,
) {
    var hls = true

    fun authenticate() {
        val user = JSONObject(fetch(account.api())).getJSONObject("user_info")
        if (user.optInt("auth") != 1 || !user.optString("status", "Active").equals("active", true))
            throw Rejected()
        val types = user.optJSONArray("allowed_output_formats")?.toString().orEmpty()
        hls = !types.contains("\"ts\"") || types.contains("\"m3u8\"")
    }

    private fun array(action: String): JSONArray {
        currentRead.get()?.checkActive()
        val response = JSONTokener(fetch(account.api(action)).removePrefix("\uFEFF")).nextValue()
        if (response is JSONArray) return response
        if (response is JSONObject) {
            for (key in
                listOf("data", "results", "items", "categories", "streams", "movies", "series")) {
                response.optJSONArray(key)?.let {
                    return it
                }
            }
            val keys = response.keys().asSequence().toList()
            if (
                keys.isNotEmpty() && keys.all { it.numeric() && response.optJSONObject(it) != null }
            ) {
                return JSONArray(keys.map { response.getJSONObject(it) })
            }
        }
        throw JSONException("Unexpected catalog response shape")
    }

    fun library(kind: String): List<Item> = loadCatalog(kind).items

    fun loadCatalog(
        kind: String,
        categoryFirst: Boolean = false,
        category: VodCategory? = null,
    ): CatalogLoad {
        val groups =
            if (category != null) mapOf(category.id to category.name)
            else
                runCatching {
                        array("get_${kind}_categories").objects().associate {
                            it.field("category_id") to it.field("category_name")
                        }
                    }
                    .getOrDefault(emptyMap())
        val series = kind == "series"
        val live = kind == "live"
        val action = if (series) "get_series" else "get_${kind}_streams"
        val eligible =
            if (live) groups.entries.filter { (id, name) ->
                id.numeric() && usChannel(mapOf("group-title" to name), "", "")
            }
            else
                groups.entries.filter { (id, name) ->
                    id.numeric() &&
                        (includeUntaggedVod || isUSVodGroup(name) || isEnglishVodGroup(name))
                }

        val available = eligible.map { VodCategory(it.key, it.value) }
        val englishCatalog = !live && available.any { isEnglishVodGroup(it.name) }
        var hidden = 0
        // Keep parsed titles only. Each category's JSON can be freed before the next request.
        val items = linkedMapOf<String, Item>()
        fun consume(rows: JSONArray, requestedGroup: String?) {
            rows.objects()
                .mapNotNull { j ->
                    currentRead.get()?.checkActive()
                    val id = j.field(if (series) "series_id" else "stream_id")
                    val title = j.field("name").ifBlank { j.field("title") }
                    if (!id.numeric() || title.isBlank() || title.contains("://"))
                        return@mapNotNull null
                    val categories = j.optJSONArray("category_ids")
                    val groupNames = buildList {
                        groups[j.field("category_id")]?.let(::add)
                        if (categories != null) {
                            for (index in 0 until categories.length()) {
                                groups[categories.optString(index)]?.let(::add)
                            }
                        }
                        j.field("category_name").takeIf(String::isNotBlank)?.let(::add)
                        requestedGroup?.let(::add)
                    }
                    val group = groupNames.firstOrNull().orEmpty()
                    val guideId = j.field("epg_channel_id")
                    val english = !live && groupNames.any(::isEnglishVodGroup)
                    val allowed =
                        if (english) true
                        else if (j.countryKey()) usTitle(j)
                        else if (live)
                            groupNames
                                .ifEmpty { listOf("") }
                                .any { usChannel(mapOf("group-title" to it), title, guideId) }
                        else
                            includeUntaggedVod ||
                                groupNames.any(::isUSVodGroup) ||
                                usChannel(emptyMap(), title, "")
                    if (!allowed) {
                        hidden++
                        return@mapNotNull null
                    }
                    val ext = if (live) if (hls) "m3u8" else "ts" else j.extension()
                    val type = if (live) "live" else "movie"
                    Item(
                        title,
                        if (series) "" else account.media(type, id, ext),
                        if (live) R.drawable.field
                        else if (series) R.drawable.harbor else R.drawable.ridge,
                        live,
                        guideId,
                        genre = j.field("genre").ifBlank { group },
                        castNames = catalogCast(j),
                        englishVod = english,
                        artworkUrl =
                            if (series)
                                j.artwork("cover", "cover_big", "stream_icon", "movie_image")
                            else j.artwork("stream_icon", "cover", "movie_image"),
                        show = if (series) title else "",
                        seriesId = if (series) id else "",
                        version = "${account.key}:$kind:$id:$ext:${j.field("added")}",
                        description = j.field("plot"),
                        addedAt =
                            j.field("added").toLongOrNull()
                                ?: j.field("last_modified").toLongOrNull()
                                ?: 0,
                        year = j.field("year").ifBlank { j.field("releaseDate") },
                        duration = j.field("duration"),
                        rating = j.field("rating"),
                    )
                }
                .forEach { items.putIfAbsent(it.id, it) }
        }
        var partial = false
        var failure: Exception? = null
        var hadResponse = false

        fun fetchBulk() {
            try {
                consume(array(action), null)
                hadResponse = true
                partial = false
            } catch (error: Exception) {
                failure = error
            }
        }

        fun fetchCategories() {
            val start = System.nanoTime()
            var succeeded = 0
            for ((id, name) in eligible) {
                currentRead.get()?.checkActive()
                // Preserve partial results on slow servers without a category count cutoff.
                val elapsed = System.nanoTime() - start
                if (items.isNotEmpty() && elapsed > (if (live) 40_000_000_000L else 85_000_000_000L)) break
                try {
                    consume(array("$action&category_id=$id"), name)
                    hadResponse = true
                    succeeded++
                } catch (error: Exception) {
                    failure = error
                }
            }
            partial = succeeded < eligible.size
        }

        if (category != null) {
            require(!live && category in available)
            try {
                consume(array("$action&category_id=${category.id}"), category.name)
                hadResponse = true
            } catch (error: Exception) {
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
                    m.copy(
                        title = e.field("title").ifBlank { "Episode $ep" },
                        url = account.media("series", id, ext),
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
        val data = JSONObject(fetch(account.api("get_vod_info&vod_id=$streamId")))
        return parseVodDetails(data.optJSONObject("info") ?: data.optJSONObject("movie_data") ?: data)
    }

    fun seriesDetails(m: Item): VodDetails? {
        val sid = m.parentSeriesId.ifBlank { m.seriesId }.takeIf { it.numeric() } ?: return null
        showInfo[sid]?.let { return it.orElse(null) }
        val data = JSONObject(fetch(account.api("get_series_info&series_id=$sid")))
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
        info.optString("plot")
            .ifBlank { info.optString("description") }
            .ifBlank { info.optString("overview") }
            .trim()
    val cast = catalogCast(info)
    val trailer = listOf("youtube_trailer", "trailer_url", "trailer", "trailerUrl")
        .asSequence().map { info.field(it).trim() }
        .firstOrNull { trailerSource(it) != null }
    val director = info.optString("director").trim()
    val genre = info.optString("genre").trim()
    val duration = info.optString("duration").trim()
    val releaseDate =
        info.optString("releasedate")
            .ifBlank { info.optString("releaseDate") }
            .ifBlank { info.optString("year") }
            .trim()
    val rating = info.optString("rating").trim()
    val backdropArray = info.optJSONArray("backdrop_path")
    val backdropUrl =
        (0 until (backdropArray?.length() ?: 0))
            .asSequence()
            .mapNotNull { i -> backdropArray?.optString(i)?.trim() }
            .firstOrNull { isWebAddress(it) }
            ?: info.optString("backdrop_path").trim().takeIf { isWebAddress(it) }
            ?: info.optString("backdrop").trim().takeIf { isWebAddress(it) }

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
