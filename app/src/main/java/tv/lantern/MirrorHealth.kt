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

    fun isDegraded(channelId: String): Boolean = score(channelId) <= DEGRADED_THRESHOLD

    fun recordSuccess(channelId: String) {
        if (channelId.isBlank()) return
        val next = (score(channelId) + 2).coerceAtMost(MAX_SCORE)
        prefs.edit().putInt(channelId, next).apply()
    }

    fun recordFailure(channelId: String) {
        if (channelId.isBlank()) return
        val next = (score(channelId) - 3).coerceAtLeast(MIN_SCORE)
        prefs.edit().putInt(channelId, next).apply()
    }

    fun reset(channelId: String) {
        if (channelId.isBlank()) return
        prefs.edit().remove(channelId).apply()
    }

    companion object {
        const val MIN_SCORE = -10
        const val MAX_SCORE = 10
        const val DEGRADED_THRESHOLD = -3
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
    if (reqScore > MirrorHealth.DEGRADED_THRESHOLD) return requested
    val bestSibling =
        StreamFailoverManager.findExactMirrors(
            target = requested,
            channels = channels,
            triedIds = setOf(requested.id),
            health = health,
        ).firstOrNull()
    return if (bestSibling != null && health.score(bestSibling.id) > reqScore) bestSibling else requested
}
