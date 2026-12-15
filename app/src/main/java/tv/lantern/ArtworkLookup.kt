package tv.lantern

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal data class ArtworkMatch(val imageUrl: String, val creditUrl: String, val source: String)

internal data class ArtworkQuery(val title: String, val year: Int?, val series: Boolean)

private val catalogYear = Regex("""\s*\(((?:18|19|20)\d{2})\)(?:\s*\([A-Z]{2,3}\))*\s*$""")
private val regionSuffix = Regex("""(?:\s+\([A-Z]{2,3}\))+$""")

internal fun Item.artworkQuery(): ArtworkQuery? {
    if (local || live) return null
    val label = if (show.isBlank()) displayTitle else displayShow
    val year = catalogYear.find(label)
    val title =
        if (year != null) label.substring(0, year.range.first).trim()
        else label.replace(regionSuffix, "").trim()
    return title
        .takeIf { it.any(Char::isLetterOrDigit) }
        ?.let { ArtworkQuery(it, year?.groupValues?.get(1)?.toInt(), show.isNotBlank()) }
}

private fun urlPart(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

private fun matchName(value: String) = value.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun readArtworkJson(address: String): String {
    val connection = URL(address).openConnection() as HttpURLConnection
    connection.connectTimeout = 4500
    connection.readTimeout = 6000
    connection.setRequestProperty("User-Agent", "LanternTV-Android/1.0")
    try {
        if (connection.responseCode != 200) throw java.io.IOException("Artwork lookup failed")
        return connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val buffer = CharArray(4096)
            buildString {
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    if (length + count > 256 * 1024)
                        throw java.io.IOException("Artwork response too large")
                    append(buffer, 0, count)
                }
            }
        }
    } finally {
        connection.disconnect()
    }
}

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
