package tv.lantern

import android.util.JsonReader
import android.util.JsonToken
import java.io.*
import java.security.MessageDigest
import java.time.*
import java.time.format.DateTimeFormatter
import javax.xml.parsers.SAXParserFactory
import org.json.JSONException
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

private val sha256Digest = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-256") }
private val hexChars = "0123456789abcdef".toCharArray()

fun hash(value: String): String {
    val md = sha256Digest.get()!!
    md.reset()
    val bytes = md.digest(value.toByteArray(Charsets.UTF_8))
    val chars = CharArray(bytes.size * 2)
    for (i in bytes.indices) {
        val b = bytes[i].toInt() and 0xFF
        chars[i * 2] = hexChars[b ushr 4]
        chars[i * 2 + 1] = hexChars[b and 0x0F]
    }
    return String(chars)
}

private val releaseYearRegex = Regex("""[(]((?:19|20)[0-9]{2})[)]""")

private fun computeReleaseYear(year: String, title: String): Int {
    if (year.length >= 4) {
        val c0 = year[0] - '0'
        val c1 = year[1] - '0'
        val c2 = year[2] - '0'
        val c3 = year[3] - '0'
        if (c0 in 0..9 && c1 in 0..9 && c2 in 0..9 && c3 in 0..9) {
            return c0 * 1000 + c1 * 100 + c2 * 10 + c3
        }
        year.take(4).toIntOrNull()?.let { return it }
    } else if (year.isNotEmpty()) {
        year.toIntOrNull()?.let { return it }
    }
    if ('(' !in title) return 0
    return releaseYearRegex.find(title)?.groupValues?.get(1)?.toIntOrNull() ?: 0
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

    val releaseYear: Int = computeReleaseYear(year, title)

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

private val uriFallbackSchemes = setOf("http", "https")

private fun isWebAddressUriFallback(s: String): Boolean =
    runCatching {
            java.net.URI(s).let {
                it.scheme?.lowercase() in uriFallbackSchemes &&
                    it.host != null &&
                    it.userInfo == null
            }
        }
        .getOrDefault(false)

fun isWebAddress(s: String): Boolean {
    val len = s.length
    val hostStart =
        when {
            len > 7 && s.regionMatches(0, "http://", 0, 7, ignoreCase = true) -> 7
            len > 8 && s.regionMatches(0, "https://", 0, 8, ignoreCase = true) -> 8
            else -> return false
        }
    var i = hostStart
    var colonPos = -1
    var prevChar = '\u0000'
    var labelStart = true
    while (i < len) {
        val c = s[i]
        if (c == '/' || c == '?' || c == '#') break
        if (c == '@') return false
        if (c == ':') {
            if (colonPos >= 0 || i == hostStart || prevChar == '-' || prevChar == '.') {
                return isWebAddressUriFallback(s)
            }
            colonPos = i
            i++
            continue
        }
        if (colonPos >= 0) {
            if (c !in '0'..'9') return isWebAddressUriFallback(s)
        } else {
            val isAlnum = (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9')
            if (isAlnum) {
                labelStart = false
            } else if (c == '-') {
                if (labelStart) return isWebAddressUriFallback(s)
            } else if (c == '.') {
                if (labelStart || prevChar == '-') return isWebAddressUriFallback(s)
                labelStart = true
            } else {
                return isWebAddressUriFallback(s)
            }
        }
        prevChar = c
        i++
    }
    val hostEnd = if (colonPos >= 0) colonPos else i
    if (hostEnd == hostStart) return false
    val lastHostChar = s[hostEnd - 1]
    if (lastHostChar == '-' || lastHostChar == '.') return isWebAddressUriFallback(s)
    if (colonPos >= 0 && colonPos + 1 == i) return isWebAddressUriFallback(s)

    while (i < len) {
        val c = s[i]
        val ok =
            (c in 'a'..'z') ||
                (c in 'A'..'Z') ||
                (c in '0'..'9') ||
                c == '/' ||
                c == '?' ||
                c == '#' ||
                c == '&' ||
                c == '=' ||
                c == '-' ||
                c == '.' ||
                c == '_' ||
                c == '~' ||
                c == ':' ||
                c == '@' ||
                c == '+' ||
                c == '$' ||
                c == ',' ||
                c == ';' ||
                c == '!' ||
                c == '\'' ||
                c == '(' ||
                c == ')' ||
                c == '*'
        if (!ok) return isWebAddressUriFallback(s)
        i++
    }
    return true
}

internal fun utf8ReaderSkippingBom(input: InputStream): Reader {
    val bis = if (input is BufferedInputStream) input else BufferedInputStream(input, 32768)
    bis.mark(3)
    val b0 = bis.read()
    val b1 = bis.read()
    val b2 = bis.read()
    if (b0 != 0xEF || b1 != 0xBB || b2 != 0xBF) {
        bis.reset()
    }
    return InputStreamReader(bis, Charsets.UTF_8)
}

internal fun JsonReader.nextScalarString(): String =
    when (peek()) {
        JsonToken.STRING,
        JsonToken.NUMBER -> nextString().let { if (it == "null") "" else it }
        JsonToken.BOOLEAN -> nextBoolean().toString()
        JsonToken.NULL -> {
            nextNull()
            ""
        }
        else -> {
            skipValue()
            ""
        }
    }

internal fun JsonReader.nextNullableScalarString(): String? =
    when (peek()) {
        JsonToken.STRING,
        JsonToken.NUMBER -> nextString()
        JsonToken.BOOLEAN -> nextBoolean().toString()
        JsonToken.NULL -> {
            nextNull()
            null
        }
        else -> {
            skipValue()
            null
        }
    }

internal fun JsonReader.nextOptInt(): Int =
    when (peek()) {
        JsonToken.NUMBER -> runCatching { nextDouble().toInt() }.getOrDefault(0)
        JsonToken.STRING -> nextString().trim().let { it.toIntOrNull() ?: it.toDoubleOrNull()?.toInt() ?: 0 }
        JsonToken.BOOLEAN -> if (nextBoolean()) 1 else 0
        JsonToken.NULL -> {
            nextNull()
            0
        }
        else -> {
            skipValue()
            0
        }
    }

internal fun JsonReader.nextRequiredLong(): Long =
    when (peek()) {
        JsonToken.NUMBER -> nextLong()
        JsonToken.STRING -> nextString().trim().toLong()
        else -> throw JSONException("Expected long")
    }

internal fun countryKeyIndex(key: String): Int =
    when (key) {
        "origin_country" -> 0
        "originCountry" -> 1
        "production_countries" -> 2
        "country" -> 3
        "countries" -> 4
        "countryCode" -> 5
        "country_code" -> 6
        else -> -1
    }

private fun readCountryObjectIsUs(reader: JsonReader): Boolean {
    var iso: String? = null
    var cname: String? = null
    reader.beginObject()
    while (reader.hasNext()) {
        when (reader.nextName()) {
            "iso_3166_1" ->
                if (reader.peek() != JsonToken.NULL) iso = reader.nextNullableScalarString()
                else reader.nextNull()
            "name" ->
                if (reader.peek() != JsonToken.NULL) cname = reader.nextNullableScalarString()
                else reader.nextNull()
            else -> reader.skipValue()
        }
    }
    reader.endObject()
    return inUS(iso ?: cname.orEmpty())
}

internal class CountryTracker {
    var presentMask = 0
    var usMask = 0

    fun reset() {
        presentMask = 0
        usMask = 0
    }

    fun readField(idx: Int, reader: JsonReader) {
        when (reader.peek()) {
            JsonToken.NULL -> reader.nextNull()
            JsonToken.STRING,
            JsonToken.NUMBER,
            JsonToken.BOOLEAN -> {
                val s = reader.nextScalarString()
                val trimmed = s.trim()
                if (trimmed.isNotEmpty() && trimmed != "[]") {
                    presentMask = presentMask or (1 shl idx)
                    if (inUS(s)) usMask = usMask or (1 shl idx)
                }
            }
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray()
                var count = 0
                var anyUs = false
                while (reader.hasNext()) {
                    count++
                    when (reader.peek()) {
                        JsonToken.STRING -> if (inUS(reader.nextString())) anyUs = true
                        JsonToken.BEGIN_OBJECT -> if (readCountryObjectIsUs(reader)) anyUs = true
                        else -> reader.skipValue()
                    }
                }
                reader.endArray()
                if (count > 0) {
                    presentMask = presentMask or (1 shl idx)
                    if (anyUs) usMask = usMask or (1 shl idx)
                }
            }
            JsonToken.BEGIN_OBJECT -> {
                val isUs = readCountryObjectIsUs(reader)
                presentMask = presentMask or (1 shl idx)
                if (isUs) usMask = usMask or (1 shl idx)
            }
            else -> reader.skipValue()
        }
    }

    fun hasCountryKey(): Boolean = presentMask != 0

    fun isUs(): Boolean {
        if (presentMask == 0) return false
        val firstIdx = Integer.numberOfTrailingZeros(presentMask)
        return (usMask and (1 shl firstIdx)) != 0
    }
}

private val castSplitDelimiters = charArrayOf(',', ';', '|')

internal fun JsonReader.readCastTokens(target: MutableList<String>?): MutableList<String>? {
    var list = target
    when (peek()) {
        JsonToken.STRING -> {
            val raw = nextString()
            if (raw.isNotEmpty()) {
                val out = list ?: ArrayList<String>().also { list = it }
                for (part in raw.split(*castSplitDelimiters)) {
                    out.add(part.trim())
                }
            }
        }
        JsonToken.BEGIN_ARRAY -> {
            beginArray()
            while (hasNext()) {
                when (peek()) {
                    JsonToken.STRING -> {
                        val out = list ?: ArrayList<String>().also { list = it }
                        out.add(nextString().trim())
                    }
                    JsonToken.BEGIN_OBJECT -> {
                        var personName = ""
                        beginObject()
                        while (hasNext()) {
                            if (nextName() == "name") personName = nextScalarString()
                            else skipValue()
                        }
                        endObject()
                        val out = list ?: ArrayList<String>().also { list = it }
                        out.add(personName.trim())
                    }
                    else -> skipValue()
                }
            }
            endArray()
        }
        else -> skipValue()
    }
    return list
}

internal fun finishCastList(
    castTokens: List<String>?,
    actorTokens: List<String>?,
): List<String> {
    if (castTokens == null && actorTokens == null) return emptyList()
    val names = LinkedHashSet<String>((castTokens?.size ?: 0) + (actorTokens?.size ?: 0))
    castTokens?.forEach {
        if (it.length in 2..100 && !it.equals("null", true) && !it.contains("://")) names.add(it)
    }
    actorTokens?.forEach {
        if (it.length in 2..100 && !it.equals("null", true) && !it.contains("://")) names.add(it)
    }
    return if (names.isEmpty()) emptyList() else names.toList()
}

interface Catalog {
    fun titles(): List<Item>
}

private fun JsonReader.readMarkerSpan(): Span? {
    if (peek() != JsonToken.BEGIN_ARRAY) {
        skipValue()
        return null
    }
    beginArray()
    val start = nextRequiredLong()
    val end = nextRequiredLong()
    while (hasNext()) skipValue()
    endArray()
    return Span(start, end)
}

private fun readFileCatalogItem(reader: JsonReader): Item? {
    var title: String? = null
    var url: String? = null
    var version: String? = null
    var show = ""
    var season = 0
    var episode = 0
    var genre = ""
    var description = ""
    var mime = ""
    var artworkUrl = ""
    var intro: Span? = null
    var credits: Span? = null
    var post: Long? = null
    var castTokens: MutableList<String>? = null
    var actorTokens: MutableList<String>? = null
    val country = CountryTracker()

    reader.beginObject()
    while (reader.hasNext()) {
        val key = reader.nextName()
        val cIdx = countryKeyIndex(key)
        if (cIdx >= 0) {
            country.readField(cIdx, reader)
            continue
        }
        when (key) {
            "title" -> title = reader.nextNullableScalarString()
            "url" -> url = reader.nextNullableScalarString()
            "version" -> version = reader.nextNullableScalarString()
            "show" -> show = reader.nextScalarString()
            "season" -> season = reader.nextOptInt()
            "episode" -> episode = reader.nextOptInt()
            "genre" -> genre = reader.nextScalarString()
            "description" -> description = reader.nextScalarString()
            "mime" -> mime = reader.nextScalarString()
            "artworkUrl" -> artworkUrl = reader.nextScalarString()
            "introMs" -> intro = reader.readMarkerSpan()
            "creditsMs" -> credits = reader.readMarkerSpan()
            "postMs" -> post = reader.nextRequiredLong()
            "cast" -> castTokens = reader.readCastTokens(castTokens)
            "actors" -> actorTokens = reader.readCastTokens(actorTokens)
            else -> reader.skipValue()
        }
    }
    reader.endObject()

    if (!country.isUs()) return null
    val validUrl = requireNotNull(url)
    require(isWebAddress(validUrl))
    val validTitle = requireNotNull(title)
    val validVersion = requireNotNull(version).also { require(it.isNotBlank()) }
    require(validTitle.isNotBlank() && (show.isBlank() || (season > 0 && episode > 0)))
    return Item(
        validTitle,
        validUrl,
        if (show.isEmpty()) R.drawable.ridge else R.drawable.harbor,
        genre = genre,
        castNames = finishCastList(castTokens, actorTokens),
        show = show,
        season = season,
        episode = episode,
        version = validVersion + "|" + hash(validUrl),
        intro = intro,
        credits = credits,
        post = post,
        description = description,
        mime = mime.ifEmpty { null },
        artworkUrl = artworkUrl.trim().takeIf(::isWebAddress),
    )
}

class FileCatalog(private val file: File) : Catalog {
    override fun titles(): List<Item> {
        val items = ArrayList<Item>()
        val seenIds = HashSet<String>()
        file.inputStream().buffered(32768).use { stream ->
            JsonReader(utf8ReaderSkippingBom(stream)).use { reader ->
                reader.isLenient = true
                reader.beginArray()
                while (reader.hasNext()) {
                    val item = readFileCatalogItem(reader) ?: continue
                    require(seenIds.add(item.id))
                    items.add(item)
                }
                reader.endArray()
            }
        }
        if (items.isEmpty()) throw NoUS()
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

private val xmltvFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")

private fun digits2(s: String, idx: Int): Int {
    val a = s[idx] - '0'
    val b = s[idx + 1] - '0'
    return if (a in 0..9 && b in 0..9) a * 10 + b else -1
}

private fun digits4(s: String, idx: Int): Int {
    val a = digits2(s, idx)
    val b = digits2(s, idx + 2)
    return if (a >= 0 && b >= 0) a * 100 + b else -1
}

private fun maxDaysInMonth(year: Int, month: Int): Int =
    when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if ((year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)) 29 else 28
        else -> 0
    }

internal fun parseXmltvTime(raw: String?): Long? {
    if (raw == null) return null
    var start = 0
    var end = raw.length
    while (start < end && raw[start] <= ' ') start++
    while (end > start && raw[end - 1] <= ' ') end--
    val len = end - start
    if (len == 14 || (len == 20 && raw[start + 14] == ' ')) {
        val year = digits4(raw, start)
        val month = digits2(raw, start + 4)
        val day = digits2(raw, start + 6)
        val hour = digits2(raw, start + 8)
        val minute = digits2(raw, start + 10)
        val second = digits2(raw, start + 12)
        if (
            year >= 0 &&
                month in 1..12 &&
                day in 1..maxDaysInMonth(year, month) &&
                hour in 0..23 &&
                minute in 0..59 &&
                second in 0..59
        ) {
            val offsetSeconds =
                if (len == 14) 0
                else {
                    val signChar = raw[start + 15]
                    val sign = if (signChar == '+') 1 else if (signChar == '-') -1 else 0
                    val offH = digits2(raw, start + 16)
                    val offM = digits2(raw, start + 18)
                    if (
                        sign == 0 ||
                            offH !in 0..18 ||
                            offM !in 0..59 ||
                            (offH == 18 && offM > 0)
                    ) {
                        Int.MIN_VALUE
                    } else {
                        sign * (offH * 3600 + offM * 60)
                    }
                }
            if (offsetSeconds != Int.MIN_VALUE) {
                var y = year
                if (month <= 2) y -= 1
                val era = (if (y >= 0) y else y - 399) / 400
                val yoe = y - era * 400
                val doy = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
                val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
                val epochDay = era * 146097L + doe - 719468L
                val epochSecond =
                    epochDay * 86400L + hour * 3600L + minute * 60L + second - offsetSeconds
                return epochSecond * 1000L
            }
        }
    }
    return runCatching {
            val trimmed = raw.trim()
            val normalized = if (trimmed.length == 14) "$trimmed +0000" else trimmed
            OffsetDateTime.parse(normalized, xmltvFormatter).toInstant().toEpochMilli()
        }
        .getOrNull()
}

fun guide(input: InputStream, clock: Long): Map<String, List<Program>> {
    val groups = mutableMapOf<String, MutableList<Program>>()
    val bufferedInput = if (input is BufferedInputStream) input else BufferedInputStream(input, 32768)
    val factory = SAXParserFactory.newInstance()
    runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
    factory
        .newSAXParser()
        .parse(
            bufferedInput,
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
                        start = parseXmltvTime(a.getValue("start"))
                        end = parseXmltvTime(a.getValue("stop"))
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

private val nonAlnumRegex = Regex("""[^a-z0-9]+""")

internal fun normalizeChannelName(raw: String): String =
    scrubTitle(raw, enabled = true, includeRegionBadges = false)
        .title
        .lowercase()
        .replace(nonAlnumRegex, " ")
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
