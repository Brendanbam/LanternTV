package tv.lantern

import java.net.URLEncoder
import org.json.JSONObject

/**
 * Enriches VOD movies & TV shows with high-res artwork, age ratings, trailers,
 * synopsis, and cast using TMDB (if API key configured) or zero-key iTunes/TVmaze.
 */
object MetadataEnricher {
    internal fun fetchString(address: String): String =
        LanternHttp.fetchTextDeduped(
            url = address,
            ttlMs = 300_000L,
            userAgent = "LanternTV-Android/2.30",
        )

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    private fun org.json.JSONObject.safeStr(key: String): String =
        optString(key, "").trim().let { if (it.equals("null", true)) "" else it }

    private fun org.json.JSONArray.safeStr(index: Int): String =
        optString(index, "").trim().let { if (it.equals("null", true)) "" else it }

    private fun VodDetails.nonEmptyOrNull(): VodDetails? =
        if (
            plot.isEmpty() &&
                cast.isEmpty() &&
                director.isEmpty() &&
                genre.isEmpty() &&
                duration.isEmpty() &&
                releaseDate.isEmpty() &&
                rating.isEmpty() &&
                backdropUrl == null &&
                ageRating.isEmpty() &&
                trailerUrl == null
        ) {
            null
        } else {
            this
        }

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
        val rawArt =
            m.safeStr("artworkUrl100")
                .ifBlank { m.safeStr("artworkUrl600") }
                .ifBlank { m.safeStr("artworkUrl512") }
                .ifBlank { m.safeStr("artworkUrl60") }
        val art =
            rawArt
                .takeIf { it.isNotBlank() }
                ?.replace(Regex("""\d+x\d+bb"""), "1200x1200bb")
                ?.takeIf(::isWebAddress)
        val millis = m.optLong("trackTimeMillis", 0L)
        val duration = if (millis > 0L) formatRuntime("${millis / 60000L} min") else ""
        val plot = cleanSynopsis(m.safeStr("longDescription").ifBlank { m.safeStr("shortDescription") })
        return VodDetails(
            plot = plot,
            director = m.safeStr("artistName"),
            genre = m.safeStr("primaryGenreName"),
            duration = duration,
            releaseDate = m.safeStr("releaseDate").take(10),
            backdropUrl = art,
            ageRating = m.safeStr("contentAdvisoryRating"),
            trailerUrl = m.safeStr("previewUrl").takeIf(::isWebAddress),
        ).nonEmptyOrNull()
    }

    internal fun fetchTvMaze(q: ArtworkQuery, reader: (String) -> String): VodDetails? {
        val url = "https://api.tvmaze.com/singlesearch/shows?q=${enc(q.title)}&embed[]=cast&embed[]=images"
        return parseTvMaze(JSONObject(reader(url)))
    }

    internal fun parseTvMaze(obj: JSONObject): VodDetails? {
        val summary = cleanSynopsis(obj.safeStr("summary"))
        val genres =
            obj.optJSONArray("genres")?.let { g ->
                (0 until g.length()).mapNotNull { g.safeStr(it).takeIf { s -> s.isNotBlank() } }
                    .joinToString(" · ")
            }.orEmpty()
        val embedded = obj.optJSONObject("_embedded")
        val cast =
            embedded?.optJSONArray("cast")?.let { arr ->
                (0 until minOf(arr.length(), 10)).mapNotNull { idx ->
                    arr.optJSONObject(idx)?.optJSONObject("person")?.safeStr("name")
                        ?.takeIf { it.isNotBlank() }
                }.distinct()
            }.orEmpty()
        val rating = obj.optJSONObject("rating")?.optDouble("average", Double.NaN)
            ?.takeIf { !it.isNaN() }?.toString().orEmpty()
        val widescreenBg =
            embedded?.optJSONArray("images")?.let { imgs ->
                (0 until imgs.length())
                    .asSequence()
                    .mapNotNull { imgs.optJSONObject(it) }
                    .filter { it.safeStr("type").equals("background", ignoreCase = true) }
                    .mapNotNull { imgObj ->
                        val res = imgObj.optJSONObject("resolutions")
                        res?.optJSONObject("original")?.safeStr("url")?.takeIf(::isWebAddress)
                            ?: res?.optJSONObject("medium")?.safeStr("url")?.takeIf(::isWebAddress)
                    }
                    .firstOrNull()
            }
        val img =
            widescreenBg
                ?: obj.optJSONObject("image")?.safeStr("original")?.takeIf(::isWebAddress)
                ?: obj.optJSONObject("image")?.safeStr("medium")?.takeIf(::isWebAddress)
        val runtime = obj.optInt("averageRuntime", obj.optInt("runtime", 0))
        return VodDetails(
            plot = summary,
            cast = cast,
            genre = genres,
            duration = if (runtime > 0) formatRuntime("$runtime min") else "",
            releaseDate = obj.safeStr("premiered"),
            rating = rating,
            backdropUrl = img,
        ).nonEmptyOrNull()
    }

    internal fun fetchTmdb(q: ArtworkQuery, key: String, reader: (String) -> String): VodDetails? {
        val type = if (q.series) "tv" else "movie"
        val yearParam = if (q.year != null) {
            if (q.series) "&first_air_date_year=${q.year}" else "&year=${q.year}"
        } else ""
        val searchUrl =
            "https://api.themoviedb.org/3/search/$type?api_key=${enc(key)}&query=${enc(q.title)}$yearParam"
        val searchJson = JSONObject(reader(searchUrl))
        val results = searchJson.optJSONArray("results") ?: return null
        val id =
            (0 until results.length())
                .asSequence()
                .mapNotNull { results.optJSONObject(it) }
                .firstOrNull { cand ->
                    val name = cand.optString("title").ifBlank { cand.optString("name") }
                    name.equals(q.title, ignoreCase = true)
                }?.optInt("id", 0)
                ?: results.optJSONObject(0)?.optInt("id", 0)
                ?: 0
        if (id <= 0) return null
        val append = if (q.series) "credits,videos,content_ratings,images" else "credits,videos,release_dates,images"
        val detailUrl =
            "https://api.themoviedb.org/3/$type/$id?api_key=${enc(key)}&append_to_response=$append"
        return parseTmdbDetail(JSONObject(reader(detailUrl)), q.series).nonEmptyOrNull()
    }

    internal fun parseTmdbDetail(obj: JSONObject, series: Boolean): VodDetails {
        val galleryBackdrop =
            obj.optJSONObject("images")?.optJSONArray("backdrops")?.let { arr ->
                (0 until arr.length())
                    .asSequence()
                    .mapNotNull { arr.optJSONObject(it) }
                    .filter { it.optDouble("aspect_ratio", 0.0) >= 1.5 }
                    .maxByOrNull { it.optInt("width", 0) }
                    ?.safeStr("file_path")
                    ?.takeIf { it.startsWith("/") }
                    ?.let { "https://image.tmdb.org/t/p/w1280$it" }
            }
        val backdrop =
            galleryBackdrop
                ?: obj.safeStr("backdrop_path").takeIf { it.startsWith("/") }
                    ?.let { "https://image.tmdb.org/t/p/w1280$it" }
                ?: obj.safeStr("poster_path").takeIf { it.startsWith("/") }
                    ?.let { "https://image.tmdb.org/t/p/w780$it" }
        val genres =
            obj.optJSONArray("genres")?.let { g ->
                (0 until g.length()).mapNotNull {
                    g.optJSONObject(it)?.safeStr("name")?.takeIf { n -> n.isNotBlank() }
                }.joinToString(" · ")
            }.orEmpty()
        val credits = obj.optJSONObject("credits")
        val cast =
            credits?.optJSONArray("cast")?.let { c ->
                (0 until minOf(c.length(), 10)).mapNotNull {
                    c.optJSONObject(it)?.safeStr("name")?.takeIf { n -> n.isNotBlank() }
                }
            }.orEmpty()
        val director =
            credits?.optJSONArray("crew")?.let { crew ->
                (0 until crew.length()).mapNotNull { crew.optJSONObject(it) }
                    .firstOrNull { it.safeStr("job") == "Director" }
                    ?.safeStr("name").orEmpty()
            }.orEmpty()
        val runtime =
            obj.optInt("runtime", 0).takeIf { it > 0 }
                ?: obj.optJSONArray("episode_run_time")?.optInt(0, 0)?.takeIf { it > 0 }
                ?: 0
        val rating = obj.optDouble("vote_average", 0.0).takeIf { it.isFinite() && it > 0.0 }
            ?.let { String.format(java.util.Locale.US, "%.1f", it) }.orEmpty()
        val trailerKey =
            obj.optJSONObject("videos")?.optJSONArray("results")?.let { vids ->
                (0 until vids.length()).mapNotNull { vids.optJSONObject(it) }
                    .firstOrNull {
                        it.safeStr("site") == "YouTube" &&
                            it.safeStr("type") in setOf("Trailer", "Teaser")
                    }?.safeStr("key")?.takeIf { it.isNotBlank() }
            }
        val cert =
            if (series) {
                obj.optJSONObject("content_ratings")?.optJSONArray("results")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        .firstOrNull { it.safeStr("iso_3166_1") == "US" }
                        ?.safeStr("rating").orEmpty()
                }.orEmpty()
            } else {
                obj.optJSONObject("release_dates")?.optJSONArray("results")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        .firstOrNull { it.safeStr("iso_3166_1") == "US" }
                        ?.optJSONArray("release_dates")
                        ?.let { rd ->
                            (0 until rd.length()).mapNotNull {
                                rd.optJSONObject(it)?.safeStr("certification")
                                    ?.takeIf { c -> c.isNotBlank() }
                            }.firstOrNull().orEmpty()
                        }.orEmpty()
                }.orEmpty()
            }
        return VodDetails(
            plot = cleanSynopsis(obj.safeStr("overview")),
            cast = cast,
            director = director,
            genre = genres,
            duration = if (runtime > 0) formatRuntime("$runtime min") else "",
            releaseDate = obj.safeStr("release_date").ifBlank { obj.safeStr("first_air_date") },
            rating = rating,
            backdropUrl = backdrop,
            ageRating = cert,
            trailerUrl = trailerKey?.let { "https://www.youtube.com/watch?v=$it" },
        )
    }
}

private fun normalizeMergedDetails(details: VodDetails): VodDetails =
    details.copy(
        plot = cleanSynopsis(details.plot),
        duration = formatRuntime(details.duration).ifBlank {
            details.duration.trim().takeUnless {
                it.equals("N/A", ignoreCase = true) ||
                    it.equals("unknown", ignoreCase = true) ||
                    it == "0" ||
                    it == "00:00:00"
            }.orEmpty()
        },
        backdropUrl = details.backdropUrl?.trim()?.takeIf { it.isNotBlank() },
        trailerUrl = details.trailerUrl?.trim()?.takeIf { it.isNotBlank() },
    )

fun mergeVodDetails(primary: VodDetails?, enriched: VodDetails?): VodDetails? {
    val cleanPrimary = primary?.let(::normalizeMergedDetails)
    val cleanEnriched = enriched?.let(::normalizeMergedDetails)
    if (cleanPrimary == null) return cleanEnriched
    if (cleanEnriched == null) return cleanPrimary
    return VodDetails(
        plot = cleanPrimary.plot.ifBlank { cleanEnriched.plot },
        cast = (cleanPrimary.cast + cleanEnriched.cast).distinctBy { it.lowercase() },
        director = cleanPrimary.director.ifBlank { cleanEnriched.director },
        genre = cleanPrimary.genre.ifBlank { cleanEnriched.genre },
        duration = cleanPrimary.duration.ifBlank { cleanEnriched.duration },
        releaseDate = cleanPrimary.releaseDate.ifBlank { cleanEnriched.releaseDate },
        rating = cleanPrimary.rating.ifBlank { cleanEnriched.rating },
        backdropUrl = cleanPrimary.backdropUrl ?: cleanEnriched.backdropUrl,
        ageRating = cleanPrimary.ageRating.ifBlank { cleanEnriched.ageRating },
        trailerUrl = cleanPrimary.trailerUrl ?: cleanEnriched.trailerUrl,
    )
}
