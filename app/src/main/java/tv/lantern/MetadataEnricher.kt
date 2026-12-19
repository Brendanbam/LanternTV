package tv.lantern

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Enriches VOD movies & TV shows with high-res artwork, age ratings, trailers,
 * synopsis, and cast using TMDB (if API key configured) or zero-key iTunes/TVmaze.
 */
object MetadataEnricher {
    internal fun fetchString(address: String): String {
        val conn = URL(address).openConnection() as HttpURLConnection
        conn.connectTimeout = 4500
        conn.readTimeout = 6500
        conn.setRequestProperty("User-Agent", "LanternTV-Android/2.30")
        try {
            if (conn.responseCode != 200) throw java.io.IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    fun enrich(
        item: Item,
        tmdbKey: String = "",
        reader: (String) -> String = ::fetchString,
    ): VodDetails? {
        if (item.local || item.live) return null
        val q = item.artworkQuery() ?: return null
        if (tmdbKey.isNotBlank()) {
            runCatching { fetchTmdb(q, tmdbKey.trim(), reader) }.getOrNull()?.let { return it }
        }
        return if (q.series) {
            runCatching { fetchTvMaze(q, reader) }.getOrNull()
        } else {
            runCatching { fetchItunesMovie(q, reader) }.getOrNull()
        }
    }

    internal fun fetchItunesMovie(q: ArtworkQuery, reader: (String) -> String): VodDetails? {
        val url =
            "https://itunes.apple.com/search?media=movie&entity=movie&limit=5&term=${enc(q.title)}"
        return parseItunesMovie(JSONObject(reader(url)), q)
    }

    internal fun parseItunesMovie(root: JSONObject, q: ArtworkQuery): VodDetails? {
        val arr = root.optJSONArray("results") ?: return null
        var best: JSONObject? = null
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val track = obj.optString("trackName")
            val releaseYear = obj.optString("releaseDate").take(4).toIntOrNull()
            if (q.year != null && releaseYear != null && kotlin.math.abs(releaseYear - q.year) <= 1) {
                best = obj
                break
            }
            if (best == null && track.contains(q.title, ignoreCase = true)) {
                best = obj
            }
        }
        val m = best ?: arr.optJSONObject(0) ?: return null
        val art =
            m.optString("artworkUrl100")
                .takeIf { it.isNotBlank() }
                ?.replace("100x100bb", "1000x1000bb")
        val millis = m.optLong("trackTimeMillis", 0L)
        val mins = if (millis > 0L) "${millis / 60000L} min" else ""
        return VodDetails(
            plot = m.optString("longDescription").ifBlank { m.optString("shortDescription") },
            director = m.optString("artistName"),
            genre = m.optString("primaryGenreName"),
            duration = mins,
            releaseDate = m.optString("releaseDate").take(10),
            backdropUrl = art,
            ageRating = m.optString("contentAdvisoryRating"),
            trailerUrl = m.optString("previewUrl").takeIf { it.startsWith("http") },
        )
    }

    internal fun fetchTvMaze(q: ArtworkQuery, reader: (String) -> String): VodDetails? {
        val url = "https://api.tvmaze.com/singlesearch/shows?q=${enc(q.title)}&embed=cast"
        return parseTvMaze(JSONObject(reader(url)))
    }

    internal fun parseTvMaze(obj: JSONObject): VodDetails? {
        val summary =
            obj.optString("summary")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        val genres =
            obj.optJSONArray("genres")?.let { g ->
                (0 until g.length()).mapNotNull { g.optString(it).takeIf { s -> s.isNotBlank() } }
                    .joinToString(" · ")
            }.orEmpty()
        val cast =
            obj.optJSONObject("_embedded")?.optJSONArray("cast")?.let { arr ->
                (0 until minOf(arr.length(), 10)).mapNotNull { idx ->
                    arr.optJSONObject(idx)?.optJSONObject("person")?.optString("name")
                        ?.takeIf { it.isNotBlank() }
                }.distinct()
            }.orEmpty()
        val rating = obj.optJSONObject("rating")?.optDouble("average", Double.NaN)
            ?.takeIf { !it.isNaN() }?.toString().orEmpty()
        val img =
            obj.optJSONObject("image")?.optString("original")?.takeIf { it.startsWith("http") }
                ?: obj.optJSONObject("image")?.optString("medium")?.takeIf { it.startsWith("http") }
        val runtime = obj.optInt("averageRuntime", obj.optInt("runtime", 0))
        return VodDetails(
            plot = summary,
            cast = cast,
            genre = genres,
            duration = if (runtime > 0) "$runtime min" else "",
            releaseDate = obj.optString("premiered"),
            rating = rating,
            backdropUrl = img,
        )
    }

    internal fun fetchTmdb(q: ArtworkQuery, key: String, reader: (String) -> String): VodDetails? {
        val type = if (q.series) "tv" else "movie"
        val yearParam = if (q.year != null) {
            if (q.series) "&first_air_date_year=${q.year}" else "&year=${q.year}"
        } else ""
        val searchUrl =
            "https://api.themoviedb.org/3/search/$type?api_key=${enc(key)}&query=${enc(q.title)}$yearParam"
        val searchJson = JSONObject(reader(searchUrl))
        val id = searchJson.optJSONArray("results")?.optJSONObject(0)?.optInt("id", 0) ?: 0
        if (id <= 0) return null
        val append = if (q.series) "credits,videos,content_ratings" else "credits,videos,release_dates"
        val detailUrl =
            "https://api.themoviedb.org/3/$type/$id?api_key=${enc(key)}&append_to_response=$append"
        return parseTmdbDetail(JSONObject(reader(detailUrl)), q.series)
    }

    internal fun parseTmdbDetail(obj: JSONObject, series: Boolean): VodDetails {
        val backdrop =
            obj.optString("backdrop_path").takeIf { it.startsWith("/") }
                ?.let { "https://image.tmdb.org/t/p/w1280$it" }
        val genres =
            obj.optJSONArray("genres")?.let { g ->
                (0 until g.length()).mapNotNull { g.optJSONObject(it)?.optString("name") }
                    .joinToString(" · ")
            }.orEmpty()
        val credits = obj.optJSONObject("credits")
        val cast =
            credits?.optJSONArray("cast")?.let { c ->
                (0 until minOf(c.length(), 10)).mapNotNull {
                    c.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() }
                }
            }.orEmpty()
        val director =
            credits?.optJSONArray("crew")?.let { crew ->
                (0 until crew.length()).mapNotNull { crew.optJSONObject(it) }
                    .firstOrNull { it.optString("job") == "Director" }
                    ?.optString("name").orEmpty()
            }.orEmpty()
        val runtime = obj.optInt("runtime", 0)
        val rating = obj.optDouble("vote_average", 0.0).takeIf { it > 0.0 }
            ?.let { String.format(java.util.Locale.US, "%.1f", it) }.orEmpty()
        val trailerKey =
            obj.optJSONObject("videos")?.optJSONArray("results")?.let { vids ->
                (0 until vids.length()).mapNotNull { vids.optJSONObject(it) }
                    .firstOrNull {
                        it.optString("site") == "YouTube" &&
                            it.optString("type") in setOf("Trailer", "Teaser")
                    }?.optString("key")?.takeIf { it.isNotBlank() }
            }
        val cert =
            if (series) {
                obj.optJSONObject("content_ratings")?.optJSONArray("results")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        .firstOrNull { it.optString("iso_3166_1") == "US" }
                        ?.optString("rating").orEmpty()
                }.orEmpty()
            } else {
                obj.optJSONObject("release_dates")?.optJSONArray("results")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        .firstOrNull { it.optString("iso_3166_1") == "US" }
                        ?.optJSONArray("release_dates")
                        ?.let { rd ->
                            (0 until rd.length()).mapNotNull {
                                rd.optJSONObject(it)?.optString("certification")
                                    ?.takeIf { c -> c.isNotBlank() }
                            }.firstOrNull().orEmpty()
                        }.orEmpty()
                }.orEmpty()
            }
        return VodDetails(
            plot = obj.optString("overview"),
            cast = cast,
            director = director,
            genre = genres,
            duration = if (runtime > 0) "$runtime min" else "",
            releaseDate = obj.optString("release_date").ifBlank { obj.optString("first_air_date") },
            rating = rating,
            backdropUrl = backdrop,
            ageRating = cert,
            trailerUrl = trailerKey?.let { "https://www.youtube.com/watch?v=$it" },
        )
    }
}

fun mergeVodDetails(primary: VodDetails?, enriched: VodDetails?): VodDetails? {
    if (primary == null) return enriched
    if (enriched == null) return primary
    return VodDetails(
        plot = primary.plot.ifBlank { enriched.plot },
        cast = (primary.cast + enriched.cast).distinctBy { it.lowercase() },
        director = primary.director.ifBlank { enriched.director },
        genre = primary.genre.ifBlank { enriched.genre },
        duration = primary.duration.ifBlank { enriched.duration },
        releaseDate = primary.releaseDate.ifBlank { enriched.releaseDate },
        rating = primary.rating.ifBlank { enriched.rating },
        backdropUrl = primary.backdropUrl ?: enriched.backdropUrl,
        ageRating = primary.ageRating.ifBlank { enriched.ageRating },
        trailerUrl = primary.trailerUrl ?: enriched.trailerUrl,
    )
}
