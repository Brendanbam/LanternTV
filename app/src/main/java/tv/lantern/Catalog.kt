package tv.lantern

import java.io.*
import java.security.MessageDigest
import java.time.*
import java.time.format.DateTimeFormatter
import javax.xml.parsers.SAXParserFactory
import org.json.JSONArray
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

fun hash(value: String) =
    buildString(64) {
        val table = "0123456789abcdef"
        for (byte in MessageDigest.getInstance("SHA-256").digest(value.toByteArray())) {
            append(table[(byte.toInt() and 255) ushr 4])
            append(table[byte.toInt() and 15])
        }
    }

data class Span(val start: Long, val end: Long) {
    fun valid(length: Long) = start >= 0 && start < end && end <= length

    operator fun contains(t: Long) = t >= start && t < end
}

data class Item(
    val title: String,
    val url: String,
    val art: Int,
    val live: Boolean = false,
    val channel: String = "",
    val now: String = "",
    val next: String = "",
    val genre: String = "",
    val show: String = "",
    val season: Int = 0,
    val episode: Int = 0,
    val version: String = url,
    val intro: Span? = null,
    val credits: Span? = null,
    val post: Long? = null,
    val description: String = "",
    val mime: String? = null,
    val seriesId: String = "",
    val englishVod: Boolean = false,
    val parentSeriesId: String = "",
    val artworkUrl: String? = null,
    val addedAt: Long = 0,
    val year: String = "",
    val duration: String = "",
    val rating: String = "",
    val castNames: List<String> = emptyList(),
) {
    // Provider series and their episodes share an account-scoped identity.
    val seriesKey: String
        get() {
            val parent = seriesId.ifBlank { parentSeriesId }
            return if (parent.isBlank()) show else "xtream:${version.substringBefore(':')}:$parent"
        }

    val releaseYear
        get() =
            year.take(4).toIntOrNull()
                ?: Regex("""[(]((?:19|20)[0-9]{2})[)]""")
                    .find(title)
                    ?.groupValues
                    ?.get(1)
                    ?.toIntOrNull()
                ?: 0

    val id = hash("$version|$live|$show|$season|$episode")
    val local = url.startsWith("android.resource:")
    val displayTitle
        get() = if (live || local) title else displayVodName(title)

    val displayShow
        get() = if (local) show else displayVodName(show)

    val label
        get() = if (show.isEmpty()) displayTitle else "S$season · E$episode   $displayTitle"

    fun safeCredits(span: Span?, length: Long): Span? {
        if (span == null || !span.valid(length)) return null
        return span.copy(end = minOf(post ?: length, span.end)).takeIf { it.valid(length) }
    }
}

private val providerTitlePrefix = Regex("""(?i)^\s*(?:EN|ENG|NF|US|USA|ENGLISH)\s*[-|:]\s*""")
private val titleResolution = Regex("""(?i)\s+(?:4K|UHD|2160p|1080p|720p)(?=\s*\(\d{4}\)|\s*$)""")

fun displayVodName(name: String): String =
    name.replace(providerTitlePrefix, "").replace(titleResolution, "").trim().ifEmpty { name }

fun isWebAddress(s: String) =
    runCatching {
            java.net.URI(s).let {
                it.scheme?.lowercase() in setOf("http", "https") &&
                    it.host != null &&
                    it.userInfo == null
            }
        }
        .getOrDefault(false)

interface Catalog {
    fun titles(): List<Item>
}

class FileCatalog(private val file: File) : Catalog {
    override fun titles(): List<Item> {
        val a = JSONArray(file.readText())
        val items =
            (0 until a.length()).mapNotNull { i ->
                val j = a.getJSONObject(i)
                if (!usTitle(j)) return@mapNotNull null
                fun marker(key: String): Span? =
                    j.optJSONArray(key)?.let { Span(it.getLong(0), it.getLong(1)) }
                val show = j.optString("show")
                val url = j.getString("url")
                require(isWebAddress(url))
                Item(
                        j.getString("title"),
                        url,
                        if (show.isEmpty()) R.drawable.ridge else R.drawable.harbor,
                        genre = j.optString("genre"),
                        castNames = catalogCast(j),
                        show = show,
                        season = j.optInt("season"),
                        episode = j.optInt("episode"),
                        version =
                            j.getString("version").also { require(it.isNotBlank()) } +
                                "|" +
                                hash(url),
                        intro = marker("introMs"),
                        credits = marker("creditsMs"),
                        post = if (j.has("postMs")) j.getLong("postMs") else null,
                        description = j.optString("description"),
                        mime = j.optString("mime").ifEmpty { null },
                        artworkUrl = j.optString("artworkUrl").trim().takeIf(::isWebAddress),
                    )
                    .also {
                        require(
                            it.title.isNotBlank() &&
                                (show.isBlank() || (it.season > 0 && it.episode > 0))
                        )
                    }
            }
        if (items.isEmpty()) throw NoUS()
        require(items.distinctBy { it.id }.size == items.size)
        return items.sortedWith(compareBy({ it.show }, { it.season }, { it.episode }))
    }
}

fun raw(id: Int) = "android.resource://tv.lantern.us/$id"

object Demo : Catalog {
    val art =
        listOf(
            R.drawable.blue,
            R.drawable.ridge,
            R.drawable.train,
            R.drawable.summer,
            R.drawable.river,
            R.drawable.harbor,
            R.drawable.tide,
            R.drawable.night,
            R.drawable.field,
        )
    val clips =
        listOf(
            R.raw.blue,
            R.raw.ridge,
            R.raw.train,
            R.raw.summer,
            R.raw.river,
            R.raw.harbor,
            R.raw.tide,
            R.raw.night,
            R.raw.field,
        )
    val channels =
        listOf("Sports One", "Local 8", "Discovery", "Classic TV").mapIndexed { i, s ->
            val k = listOf(8, 7, 0, 2)[i]
            Item(
                s,
                raw(clips[k]),
                art[k],
                true,
                "demo$i",
                listOf("Sunday Football", "Evening News", "Wild Coasts", "The Detectives")[i],
                listOf("Postgame Live", "Music Awards Special", "Ocean Giants", "The Western Hour")[
                    i],
            )
        }

    override fun titles() =
        listOf(
                "Deep Blue",
                "High Ridge",
                "The Last Train",
                "Summer Lights",
                "River Stone",
                "The Return",
                "High Tide",
                "Night Watch",
            )
            .mapIndexed { i, t ->
                Item(
                    t,
                    raw(clips[i]),
                    art[i],
                    genre = listOf("Family", "Action", "Action", "Comedy", "Family", "", "", "")[i],
                    show = if (i >= 5) "Harbor Patrol" else "",
                    season = if (i >= 5) 2 else 0,
                    episode = maxOf(0, i - 4),
                    intro = Span(0, 5000),
                    credits = Span(40000, 45000),
                    post = 45000,
                    description =
                        if (i >= 5)
                            "A coastal team keeps the harbor safe through big storms and higher stakes."
                        else
                            listOf(
                                "Follow a school of fish beneath the sunlit surface.",
                                "A quiet crossing beneath the peaks.",
                                "The evening express crosses the valley.",
                                "One last sail before sunset.",
                                "A journey between mountain shores.",
                            )[i],
                )
            }
            .let {
                it +
                    it.takeLast(3).mapIndexed { i, m ->
                        m.copy(
                            season = 1,
                            title = listOf("First Light", "The Crossing", "Home Port")[i],
                        )
                    }
            }
}

fun playlist(input: InputStream): List<Item> {
    val out = mutableListOf<Item>()
    var name = ""
    var id = ""
    var meta = emptyMap<String, String>()
    input.bufferedReader().useLines { lines ->
        lines.forEach { line ->
            val s = line.trim().removePrefix("\uFEFF")
            when {
                s.startsWith("#EXT-X-") -> error("Channel list required")
                s.startsWith("#EXTINF:") -> {
                    name = s.substringAfterLast(',', "").trim()
                    meta = tags(s)
                    id = meta["tvg-id"].orEmpty()
                }
                s.startsWith("#EXTGRP:") ->
                    meta = meta + ("group-title" to s.substringAfter(':').trim())
                s.isNotBlank() && !s.startsWith("#") -> {
                    if (isWebAddress(s) && usChannel(meta, name, id))
                        out +=
                            Item(
                                name.takeUnless { it.contains("://") || it.isBlank() }
                                    ?: "Channel ${out.size+1}",
                                s,
                                R.drawable.field,
                                true,
                                id,
                                genre = meta["group-title"].orEmpty(),
                                artworkUrl = meta["tvg-logo"]?.takeIf(::isWebAddress),
                            )
                    name = ""
                    id = ""
                    meta = emptyMap()
                }
            }
        }
    }
    return out.distinctBy { it.id }.also { if (it.isEmpty()) throw NoUS() }
}

data class Program(
    val start: Long,
    val stop: Long,
    val name: String,
    val subtitle: String = "",
    val category: String = "",
    val image: String? = null,
) {
    val label
        get() = if (subtitle.isBlank() || subtitle == name) name else "$name · $subtitle"
}

fun guide(input: InputStream, clock: Long): Map<String, List<Program>> {
    val groups = mutableMapOf<String, MutableList<Program>>()
    val fmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")
    fun time(s: String?) =
        runCatching {
                OffsetDateTime.parse(
                        s!!.trim().let { if (it.length == 14) "$it +0000" else it },
                        fmt,
                    )
                    .toInstant()
                    .toEpochMilli()
            }
            .getOrNull()
    val factory = SAXParserFactory.newInstance()
    runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
    factory
        .newSAXParser()
        .parse(
            input,
            object : DefaultHandler() {
                var key = ""
                var start: Long? = null
                var end: Long? = null
                var field = ""
                val buffer = StringBuilder()
                var name = ""
                var subtitle = ""
                var category = ""
                var image: String? = null

                override fun startElement(uri: String, l: String, q: String, a: Attributes) {
                    if (q == "programme") {
                        key = a.getValue("channel").orEmpty()
                        start = time(a.getValue("start"))
                        end = time(a.getValue("stop"))
                        name = ""
                        subtitle = ""
                        category = ""
                        image = null
                        field = ""
                        if ((start ?: Long.MAX_VALUE) >= clock + 172800000 || (end ?: 0L) <= clock)
                            key = ""
                    }
                    if (key.isEmpty()) return
                    when (q) {
                        "title",
                        "sub-title",
                        "category" -> {
                            field = q
                            buffer.clear()
                        }
                        "icon" ->
                            if (image == null)
                                image = a.getValue("src")?.trim()?.takeIf(::isWebAddress)
                    }
                }

                override fun characters(c: CharArray, s: Int, n: Int) {
                    if (field.isNotEmpty() && buffer.length < 300)
                        buffer.append(c, s, minOf(n, 300 - buffer.length))
                }

                override fun endElement(uri: String, l: String, q: String) {
                    if (key.isEmpty()) return
                    if (q == field) {
                        val value = buffer.toString().trim()
                        when (q) {
                            "title" -> if (name.isEmpty()) name = value
                            "sub-title" -> if (subtitle.isEmpty()) subtitle = value
                            "category" ->
                                if (category.length < 120)
                                    category = (category + " " + value).trim()
                        }
                        field = ""
                    }
                    if (q == "programme") {
                        val from = start
                        val to = end
                        if (from != null && to != null && to > from && name.isNotBlank())
                            groups
                                .getOrPut(key) { mutableListOf() }
                                .add(Program(from, to, name, subtitle, category, image))
                        key = ""
                    }
                }
            },
        )
    return groups.mapValues { it.value.sortedBy { p -> p.start } }
}

class BufferPlan(
    initialResilient: Boolean = false,
    initialLevel: Int = if (initialResilient) 1 else 0,
    val minLevel: Int = 0,
) {
    private val floor = minLevel.coerceIn(0, 3)
    var level: Int = initialLevel.coerceIn(floor, 3)
    var stalls = 0
    var tries = 0

    var resilient: Boolean
        get() = level >= 1
        set(value) {
            level = if (value) maxOf(level, 1) else floor
        }

    val label: String
        get() =
            when (level) {
                0 -> "Fast"
                1 -> "Balanced"
                2 -> "Deep"
                else -> "Extra Deep"
            }

    val minBufferMs: Int
        get() =
            when (level) {
                0 -> 12000
                1 -> 30000
                2 -> 50000
                else -> 75000
            }

    val maxBufferMs: Int
        get() =
            when (level) {
                0 -> 30000
                1 -> 60000
                2 -> 90000
                else -> 150000
            }

    val startBufferMs: Int
        get() =
            when (level) {
                0 -> 850
                1 -> 3500
                2 -> 6000
                else -> 8000
            }

    val rebufferMs: Int
        get() =
            when (level) {
                0 -> 2200
                1 -> 7500
                2 -> 12000
                else -> 16000
            }

    fun stall(): Boolean {
        if (resilient || ++stalls < 2) return false
        level = 1
        return true
    }

    fun escalate(): Boolean {
        stalls++
        return when {
            level == 0 && stalls >= 2 -> {
                level = 1
                true
            }
            level == 1 && stalls >= 4 -> {
                level = 2
                true
            }
            level == 2 && stalls >= 6 -> {
                level = 3
                true
            }
            else -> false
        }
    }

    fun escalateOnReconnect(): Boolean {
        if (level >= 3) return false
        level++
        stalls = 0
        return true
    }

    fun stepDown(): Boolean {
        if (level <= floor) return false
        level--
        stalls = 0
        return true
    }

    fun retry(): Long? = listOf(1000L, 2500L, 5000L).getOrNull(tries++)
}

internal fun normalizeChannelName(raw: String): String =
    scrubTitle(raw, enabled = true, includeRegionBadges = false)
        .title
        .lowercase()
        .replace(Regex("""[^a-z0-9]+"""), " ")
        .trim()

fun findBackupStream(
    failed: Item,
    channels: List<Item>,
    triedIds: Set<String>,
    health: MirrorHealth? = null,
): Item? {
    if (!failed.live) return null
    val targetName = normalizeChannelName(failed.title)
    val candidates =
        channels
            .filter {
                it.live && it.url.isNotBlank() && it.id != failed.id && it.id !in triedIds
            }
            .let { list ->
                if (health == null) list
                else list.sortedByDescending { health.score(it.id) }
            }
    if (candidates.isEmpty()) return null

    // 1. Exact normalized title match (e.g. "US| ESPN" -> "4K| ESPN UHD")
    if (targetName.isNotEmpty()) {
        candidates.firstOrNull { normalizeChannelName(it.title) == targetName }?.let {
            return it
        }
    }

    // 2. Same non-blank XMLTV/EPG channel ID
    if (failed.channel.isNotBlank()) {
        candidates.firstOrNull { it.channel.equals(failed.channel, ignoreCase = true) }?.let {
            return it
        }
    }

    // 3. Shared leading network name (e.g., "espn" <-> "espn backup")
    if (targetName.length >= 3) {
        candidates.firstOrNull { c ->
            val other = normalizeChannelName(c.title)
            other.length >= 3 &&
                (other.startsWith("$targetName ") || targetName.startsWith("$other "))
        }?.let {
            return it
        }
    }

    return null
}
