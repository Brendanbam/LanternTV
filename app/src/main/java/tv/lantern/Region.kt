package tv.lantern

import org.json.JSONArray
import org.json.JSONObject

class NoUS : IllegalArgumentException()

private val usNames = setOf("US", "USA", "UNITED STATES", "UNITED STATES OF AMERICA", "840")

fun inUS(value: String): Boolean =
    value.split(',', ';', '|', '/').any { it.trim().uppercase().replace(".", "") in usNames }

fun usTitle(j: JSONObject): Boolean {
    val key =
        listOf(
                "origin_country",
                "originCountry",
                "production_countries",
                "country",
                "countries",
                "countryCode",
                "country_code",
            )
            .firstOrNull {
                !j.isNull(it) &&
                    j.optString(it).trim().let { value -> value.isNotEmpty() && value != "[]" }
            } ?: return false
    val v = j.opt(key)
    fun match(c: Any?): Boolean =
        when (c) {
            is JSONObject -> inUS(c.optString("iso_3166_1", c.optString("name")))
            is String -> inUS(c)
            else -> false
        }
    return if (v is JSONArray) (0 until v.length()).any { match(v.opt(it)) } else match(v)
}

private val attributes = Regex("""([\w-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s,]+))""")

fun tags(line: String) =
    attributes.findAll(line).associate { m ->
        m.groupValues[1].lowercase() to
            m.groupValues.drop(2).firstOrNull { it.isNotEmpty() }.orEmpty()
    }

private val label =
    Regex(
        """(?i)^\s*(?:\[|\(|\|)?(?:US|USA|U\.S\.A?\.?|United States)(?:$|\]|\)|\||:|\s+-|\s+\|)"""
    )

fun usChannel(meta: Map<String, String>, name: String, id: String): Boolean {
    val country = meta["tvg-country"] ?: meta["country"] ?: meta["country-code"]
    if (country != null) return inUS(country)
    if (id.endsWith(".us", true)) return true
    if (Regex("""(?i)\.[a-z]{2}$""").containsMatchIn(id)) return false
    val group = meta["group-title"].orEmpty()
    return label.containsMatchIn(group) ||
        label.containsMatchIn(name) ||
        Regex(
                """(?i)^(?:USA?|United States)\s+(?:News|Sports|Local|Entertainment|Kids|Movies|Networks|Channels|National|Regional|Premium|VOD|Series|TV Shows|Films)\b"""
            )
            .containsMatchIn(group)
}
