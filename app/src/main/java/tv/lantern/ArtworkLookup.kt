package tv.lantern

import java.net.URLEncoder
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal data class ArtworkMatch(val imageUrl: String, val creditUrl: String, val source: String)

internal data class ArtworkQuery(val title: String, val year: Int?, val series: Boolean)

private val seasonEpisodeTailRegex = Regex("""(?i)\s+(?:S\d{2}(?:\s*E\d{1,2})?|S\d{1,2}\s*E\d{1,2}|\d{1,2}x\d{2})\b.*$""")

internal fun Item.artworkQuery(): ArtworkQuery? {
    if (local || live) return null
    val explicitSeries = show.isNotBlank()
    val rawLabel = if (explicitSeries) show else title
    val cleaned = cleanVodTitle(rawLabel, fallbackYear = releaseYear)
    val epMatch = seasonEpisodeTailRegex.find(cleaned.title)
    val queryTitle =
        if (epMatch != null && epMatch.range.first > 0) {
            cleaned.title.substring(0, epMatch.range.first).trim()
        } else {
            cleaned.title
        }
    return queryTitle
        .takeIf { it.any(Char::isLetterOrDigit) }
        ?.let { ArtworkQuery(it, cleaned.year, explicitSeries || epMatch != null) }
}

private fun urlPart(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

private fun matchName(value: String) = value.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun readArtworkJson(address: String): String =
    LanternHttp.fetchTextDeduped(
        url = address,
        ttlMs = 300_000L,
        maxBytes = 256 * 1024,
        userAgent = "LanternTV-Android/1.0",
    )

internal class ArtworkLookup(private val read: (String) -> String = ::readArtworkJson) {
    fun find(query: ArtworkQuery): ArtworkMatch? {
        val title = urlPart(query.title)
        return if (query.series) {
            val url = "https://api.tvmaze.com/search/shows?q=$title"
            tvPoster(query, JSONArray(read(url)))
        } else {
            val term = urlPart("\"${query.title}\" film ${query.year ?: ""}".trim())
            val url =
                "https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2" +
                    "&generator=search&gsrnamespace=0&gsrlimit=8&gsrsearch=$term" +
                    "&prop=pageimages%7Ccategories&piprop=thumbnail%7Cname&pilicense=free&pithumbsize=600" +
                    "&cllimit=150"
            movieImage(query, JSONObject(read(url)))
        }
    }

    private fun tvPoster(query: ArtworkQuery, response: JSONArray): ArtworkMatch? {
        val candidates =
            response
                .objects()
                .mapNotNull { it.optJSONObject("show") }
                .filter {
                    matchName(it.optString("name")) == matchName(query.title) &&
                        (query.year == null ||
                            it.optString("premiered").take(4).toIntOrNull() == query.year)
                }
        val show = candidates.singleOrNull() ?: return null
        val image = show.optJSONObject("image") ?: return null
        val url =
            image.optString("original").takeIf(::isWebAddress)
                ?: image.optString("medium").takeIf(::isWebAddress)
                ?: return null
        val source = show.optString("url").takeIf(::isWebAddress) ?: return null
        return ArtworkMatch(url, source, "TVmaze")
    }

    private fun movieImage(query: ArtworkQuery, response: JSONObject): ArtworkMatch? {
        val candidates =
            response.optJSONObject("query")?.optJSONArray("pages").objects().filter { page ->
                val name =
                    page
                        .optString("title")
                        .replace(Regex("""\s+\((?:(?:\d{4}|[A-Za-z]+) )?film\)$"""), "")
                val years =
                    page.optJSONArray("categories").objects().mapNotNull {
                        Regex("""^Category:((?:18|19|20)\d{2}) films$""")
                            .matchEntire(it.optString("title"))
                            ?.groupValues
                            ?.get(1)
                            ?.toInt()
                    }
                matchName(name) == matchName(query.title) &&
                    if (query.year == null) years.isNotEmpty() else query.year in years
            }
        val page = candidates.singleOrNull() ?: return null
        val url =
            page.optJSONObject("thumbnail")?.optString("source")?.takeIf {
                isWebAddress(it) && java.net.URI(it).host == "upload.wikimedia.org"
            } ?: return null
        val file = page.optString("pageimage").takeIf(String::isNotBlank) ?: return null
        return ArtworkMatch(url, "https://en.wikipedia.org/wiki/File:${urlPart(file)}", "Wikimedia")
    }
}
