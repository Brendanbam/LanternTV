package tv.lantern

import android.content.Context

/**
 * Tracks per-channel stream reliability in SharedPreferences so Lantern TV
 * learns which channel mirrors (4K, RAW, FHD, Backup) are most dependable.
 */
class MirrorHealth(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("mirror_health", 0)

    fun score(channelId: String): Int =
        if (channelId.isBlank()) 0 else prefs.getInt(channelId, 0)

    fun recordSuccess(channelId: String) {
        if (channelId.isBlank()) return
        val next = (score(channelId) + 2).coerceAtMost(10)
        prefs.edit().putInt(channelId, next).apply()
    }

    fun recordFailure(channelId: String) {
        if (channelId.isBlank()) return
        val next = (score(channelId) - 3).coerceAtLeast(-10)
        prefs.edit().putInt(channelId, next).apply()
    }

    fun reset(channelId: String) {
        if (channelId.isBlank()) return
        prefs.edit().remove(channelId).apply()
    }
}

fun pickBestMirror(
    requested: Item,
    channels: List<Item>,
    health: MirrorHealth,
    enabled: Boolean = true,
): Item {
    if (!enabled || !requested.live || channels.isEmpty()) return requested
    val reqScore = health.score(requested.id)
    if (reqScore > -3) return requested
    val targetName = normalizeChannelName(requested.title)
    if (targetName.isEmpty()) return requested
    val bestSibling =
        channels
            .filter {
                it.live &&
                    it.url.isNotBlank() &&
                    it.id != requested.id &&
                    normalizeChannelName(it.title) == targetName
            }
            .maxByOrNull { health.score(it.id) }
    return if (bestSibling != null && health.score(bestSibling.id) > reqScore) bestSibling else requested
}
