package tv.lantern

import org.json.JSONArray
import org.json.JSONObject

const val HOME_PAGE = 4
const val LIST_PAGE = 5
const val SPORTS_PAGE = 6

private fun bookKey(m: Item) = if (m.show.isBlank()) m.id else "series:" + m.seriesKey

private fun JSONObject.savedKey(): String {
    val parent = optString("seriesId")
    return if (parent.isBlank()) optString("key")
    else "series:xtream:${optString("version").substringBefore(':')}:$parent"
}

/** Stream URLs for saved provider items are built only in memory. */
class LibraryState(private val playback: Playback) {
    private fun storage(key: String, account: Account?) = key + (account?.key ?: "local")

    private fun records(key: String, account: Account?): List<JSONObject> =
        runCatching {
                val a = JSONArray(playback.text(storage(key, account), "[]"))
                (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            }
            .getOrDefault(emptyList())

    fun saved(item: Item, account: Account?) =
        records("myList", account).any { it.savedKey() == bookKey(item) }

    fun toggle(item: Item, account: Account?) {
        val list = records("myList", account)
        val key = bookKey(item)
        val next =
            if (list.any { it.savedKey() == key })
                list.filterNot { it.savedKey() == key }
            else listOf(snapshot(item, account)) + list
        playback.save(storage("myList", account), JSONArray(next.take(120)).toString())
    }

    fun started(item: Item, account: Account?) {
        if (item.live || item.url.isBlank()) return
        val list = records("recentVod", account).filterNot { it.savedKey() == bookKey(item) }
        playback.save(
            storage("recentVod", account),
            JSONArray((listOf(snapshot(item, account)) + list).take(30)).toString(),
        )
    }

    private fun snapshot(m: Item, account: Account?): JSONObject {
        val data = JSONObject().put("key", bookKey(m)).put("id", m.id)
        if (account == null || !m.version.startsWith(account.key + ":")) return data
        data
            .put("version", m.version)
            .put("title", m.title)
            .put("show", m.show)
            .put("season", m.season)
            .put("episode", m.episode)
            .put("seriesId", m.seriesId.ifEmpty { m.parentSeriesId })
            .put("english", m.englishVod)
        val host = runCatching { java.net.URI(account.base).host }.getOrNull()
        m.artworkUrl?.let { url ->
            val uri = runCatching { java.net.URI(url) }.getOrNull()
            if (
                uri?.scheme == "https" &&
                    uri.host != host &&
                    uri.rawQuery == null &&
                    uri.rawFragment == null &&
                    uri.userInfo == null
            )
                data.put("artwork", url)
        }
        return data
    }

    private fun resolve(data: JSONObject, byId: Map<String, Item>, account: Account?): Item? {
        byId[data.optString("id")]?.let {
            return it
        }
        if (account == null) return null
        val version = data.optString("version")
        val parts = version.split(':', limit = 5)
        if (parts.size < 4 || parts[0] != account.key) return null
        val kind = parts[1]
        val id = parts[2]
        val ext = parts[3]
        if (!id.matches(Regex("[0-9]+")) || !ext.matches(Regex("[a-zA-Z0-9]{1,8}"))) return null
        val url =
            when (kind) {
                "vod" -> account.media("movie", id, ext)
                "episode" -> account.media("series", id, ext)
                "series" -> ""
                else -> return null
            }
        return Item(
            title = data.getString("title"),
            url = url,
            art = if (kind == "vod") R.drawable.ridge else R.drawable.harbor,
            show = data.optString("show"),
            season = data.optInt("season"),
            episode = data.optInt("episode"),
            seriesId = if (kind == "series") id else "",
            parentSeriesId = data.optString("seriesId"),
            englishVod = data.optBoolean("english"),
            version = version,
            artworkUrl = data.optString("artwork").takeIf(::isWebAddress),
        )
    }

    fun bookmarks(catalog: List<Item>, account: Account?): List<Item> {
        val recs = records("myList", account)
        if (recs.isEmpty()) return emptyList()
        val byId = catalog.associateBy(Item::id)
        val byShow =
            catalog
                .asSequence()
                .filter { it.show.isNotBlank() }
                .distinctBy(Item::seriesKey)
                .associateBy(::bookKey)
        return recs.mapNotNull {
            byShow[it.savedKey()] ?: runCatching { resolve(it, byId, account) }.getOrNull()
        }
    }

    fun continuing(catalog: List<Item>, account: Account?): List<Item> {
        val recentRecs = records("recentVod", account)
        val recent =
            if (recentRecs.isEmpty()) emptyList()
            else {
                val byId = catalog.associateBy(Item::id)
                recentRecs.mapNotNull {
                    runCatching { resolve(it, byId, account) }.getOrNull()
                }
            }
        return (recent.asSequence() + catalog.asSequence())
            .filter {
                it.url.isNotBlank() && playback.progress(it) > 0L && !playback.flag("done" + it.id)
            }
            .distinctBy(::bookKey)
            .take(18)
            .toList()
    }
}
