package tv.lantern

import java.net.URLEncoder
import java.text.Normalizer
import org.json.JSONArray
import org.json.JSONObject

internal fun catalogCast(row: JSONObject): List<String> {
    val names = linkedSetOf<String>()
    for (field in listOf("cast", "actors")) {
        when (val raw = row.opt(field)) {
            is String -> raw.split(',', ';', '|').forEach { names.add(it.trim()) }
            is JSONArray -> for (i in 0 until raw.length()) {
                val value = raw.opt(i)
                if (value is JSONObject) names.add(value.optString("name").trim())
                if (value is String) names.add(value.trim())
            }
        }
    }
    return names.filter { it.length in 2..100 && !it.equals("null", true) && !it.contains("://") }
}

internal fun withCatalogCast(details: VodDetails?, item: Item): VodDetails? {
    if (item.castNames.isEmpty()) return details
    return (details ?: VodDetails()).copy(cast = (details?.cast.orEmpty() + item.castNames).distinctBy { it.lowercase() })
}

private fun canonical(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)
    .lowercase().filter { it.isLetterOrDigit() }

internal data class Credit(val name: String, val year: Int?, val show: Boolean)
internal data class Credits(val titles: Set<Credit>, val incomplete: Boolean = false)

private fun JSONArray?.rows() = sequence {
    val a = this@rows ?: return@sequence
    for (i in 0 until a.length()) a.optJSONObject(i)?.let { yield(it) }
}

private fun fetchCreditsJson(url: String): String =
    LanternHttp.fetchTextDeduped(
        url = url,
        ttlMs = 300_000L,
        userAgent = "LanternTV-Android/2.30",
    )

internal fun lookupCredits(
    actor: String, key: String, read: (String) -> String = ::fetchCreditsJson,
): Credits {
    val name = canonical(actor)
    if (name.length < 2) return Credits(emptySet())
    val q = URLEncoder.encode(actor.trim(), "UTF-8")
    val titles = mutableSetOf<Credit>()
    fun add(title: String, date: String, show: Boolean) {
        if (title.isNotBlank()) titles.add(Credit(canonical(title), date.take(4).toIntOrNull(), show))
    }
    if (key.isNotBlank()) {
        val token = URLEncoder.encode(key.trim(), "UTF-8")
        val api = "https://api.themoviedb.org/3"
        runCatching {
            val person = JSONObject(read("$api/search/person?api_key=$token&query=$q"))
                .optJSONArray("results").rows().firstOrNull { canonical(it.optString("name")) == name }
            val id = person?.optInt("id") ?: 0
            if (id > 0) {
                JSONObject(read("$api/person/$id/combined_credits?api_key=$token"))
                    .optJSONArray("cast").rows().forEach { row ->
                        val tv = row.optString("media_type") == "tv"
                        val field = if (tv) "name" else "title"
                        val date = row.optString(if (tv) "first_air_date" else "release_date")
                        add(row.optString(field), date, tv)
                        add(row.optString("original_$field"), date, tv)
                    }
            }
        }
        if (titles.isNotEmpty()) return Credits(titles)
    }
    var incomplete = false
    runCatching {
        val url = "https://itunes.apple.com/search?media=movie&entity=movie&attribute=actorTerm&limit=200&term=$q"
        JSONObject(read(url)).optJSONArray("results").rows().forEach {
            add(it.optString("trackName"), it.optString("releaseDate"), false)
        }
    }.onFailure { incomplete = true }
    runCatching {
        val api = "https://api.tvmaze.com"
        val person = JSONArray(read("$api/search/people?q=$q")).rows()
            .mapNotNull { it.optJSONObject("person") }.firstOrNull { canonical(it.optString("name")) == name }
        val id = person?.optInt("id") ?: 0
        if (id > 0) JSONArray(read("$api/people/$id/castcredits?embed=show")).rows().forEach {
            val show = it.optJSONObject("_embedded")?.optJSONObject("show") ?: return@forEach
            add(show.optString("name"), show.optString("premiered"), true)
        }
    }.onFailure { incomplete = true }
    return Credits(titles, incomplete)
}

internal fun castMatches(
    query: String, catalog: List<Item>, details: Map<String, VodDetails>,
    credits: Set<Credit>, scope: String, actorOnly: Boolean,
): List<Item> {
    val target = canonical(query)
    if (target.isBlank()) return emptyList()
    val index = credits.groupBy { it.name }
    return catalog.asSequence().filter { item ->
        val show = item.show.isNotBlank()
        if (item.live || (scope == "Movies" && show) || (scope == "TV Shows" && !show)) return@filter false
        val d = details[item.id]
        fun matches(s: String) = if (actorOnly) canonical(s) == target else canonical(s).contains(target)
        if (item.castNames.any(::matches) || d?.cast?.any(::matches) == true) return@filter true
        if (!actorOnly && d != null && (matches(d.director) || matches(d.genre))) return@filter true
        if (index.isEmpty()) return@filter false
        val raw = if (show) item.show else item.title
        // Some providers put quality tags before the year, others after it.
        val title = scrubTitle(scrubTitle(raw, true, item.releaseYear).title).title
        index[canonical(title)]?.any {
            it.show == show && (it.year == null || item.releaseYear == 0 || kotlin.math.abs(it.year - item.releaseYear) <= 1)
        } == true
    }.distinctBy { it.seriesKey.ifBlank { it.id } }.toList()
}
