package tv.lantern

import android.content.Context
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

enum class StreamHealthStatus {
    HEALTHY,
    DEAD,
    UNKNOWN,
}

/**
 * Non-blocking background stream and artwork link validator with persistent TTL caching,
 * passive playback/artwork feedback hooks, and duplicate-aware channel ordering.
 *
 * Never mutates [Item.url] or [Item.id], and never blocks startup or the main thread.
 */
class ChannelHealthSweeper @JvmOverloads constructor(
    context: Context,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    maxCacheEntries: Int = DEFAULT_MAX_CACHE_ENTRIES,
    private val prober: (suspend (String) -> Boolean)? = null,
) {
    private enum class EntryKind(val code: Char) {
        STREAM_URL('S'),
        STREAM_ID('C'),
        IMAGE('I');

        companion object {
            fun fromCode(c: Char): EntryKind? = entries.firstOrNull { it.code == c }
        }
    }

    private data class CacheEntry(
        val kind: EntryKind,
        val status: StreamHealthStatus,
        val expiresAtMs: Long,
        var lastAccessMs: Long,
    ) {
        fun serialize(): String {
            val statusChar = if (status == StreamHealthStatus.HEALTHY) 'H' else 'D'
            return "${kind.code}|$statusChar|$expiresAtMs|$lastAccessMs"
        }

        companion object {
            fun parse(raw: String): CacheEntry? {
                val parts = raw.split('|')
                if (parts.size != 4) return null
                val kind = parts[0].singleOrNull()?.let(EntryKind::fromCode) ?: return null
                val status =
                    when (parts[1]) {
                        "H" -> StreamHealthStatus.HEALTHY
                        "D" -> StreamHealthStatus.DEAD
                        else -> return null
                    }
                val expiresAt = parts[2].toLongOrNull() ?: return null
                val lastAccess = parts[3].toLongOrNull() ?: return null
                return CacheEntry(kind, status, expiresAt, lastAccess)
            }
        }
    }

    private val appContext = context.applicationContext ?: context
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val maxEntries = maxCacheEntries.coerceAtLeast(1)
    private val cacheLock = Any()
    private val cache = LinkedHashMap<String, CacheEntry>(16, 0.75f, true)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val probeDispatcher = Dispatchers.IO.limitedParallelism(MAX_CONCURRENT_PROBES)
    private val probeSemaphore = Semaphore(MAX_CONCURRENT_PROBES)
    private val sweepExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) {
            runCatching { android.util.Log.w("ChannelHealthSweeper", "Background sweep failed", throwable) }
        }
    }

    internal val probeClient: OkHttpClient =
        LanternHttp.client
            .newBuilder()
            .cache(null)
            .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()

    init {
        loadFromPrefs()
    }

    /**
     * Probes a stream URL on [probeDispatcher] using a fast `HEAD` request (falling back to
     * `Range: bytes=0-0` `GET` on `405`/`501`, closing the response body immediately without
     * downloading media). Returns cached health when fresh unless [forceRefresh] is true.
     */
    suspend fun probeStream(url: String, forceRefresh: Boolean = false): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("android.resource:", ignoreCase = true)) return true
        if (!isWebAddress(trimmed)) return false

        if (!forceRefresh) {
            when (getStreamStatus("", trimmed)) {
                StreamHealthStatus.HEALTHY -> return true
                StreamHealthStatus.DEAD -> return false
                StreamHealthStatus.UNKNOWN -> Unit
            }
        }

        return withContext(probeDispatcher) {
            probeSemaphore.withPermit {
                if (!forceRefresh) {
                    when (getStreamStatus("", trimmed)) {
                        StreamHealthStatus.HEALTHY -> return@withPermit true
                        StreamHealthStatus.DEAD -> return@withPermit false
                        StreamHealthStatus.UNKNOWN -> Unit
                    }
                }
                val healthy = runProbeSafely(trimmed)
                val status = if (healthy) StreamHealthStatus.HEALTHY else StreamHealthStatus.DEAD
                val ttl = if (healthy) HEALTHY_STREAM_TTL_MS else DEAD_STREAM_TTL_MS
                putEntry(streamUrlKey(trimmed), EntryKind.STREAM_URL, status, ttl)
                healthy
            }
        }
    }

    /**
     * Probes an image/poster URL on [probeDispatcher] using `HEAD` (with `405`/`501` `Range: bytes=0-0`
     * fallback). Broken images are cached for 6 hours.
     */
    suspend fun probeImage(url: String, forceRefresh: Boolean = false): Boolean {
        val trimmed = url.trim()
        if (!isWebAddress(trimmed)) return false

        if (!forceRefresh) {
            when (getEntry(imageKey(trimmed))?.status) {
                StreamHealthStatus.HEALTHY -> return true
                StreamHealthStatus.DEAD -> return false
                StreamHealthStatus.UNKNOWN, null -> Unit
            }
        }

        return withContext(probeDispatcher) {
            probeSemaphore.withPermit {
                if (!forceRefresh) {
                    when (getEntry(imageKey(trimmed))?.status) {
                        StreamHealthStatus.HEALTHY -> return@withPermit true
                        StreamHealthStatus.DEAD -> return@withPermit false
                        StreamHealthStatus.UNKNOWN, null -> Unit
                    }
                }
                val healthy = runProbeSafely(trimmed)
                val status = if (healthy) StreamHealthStatus.HEALTHY else StreamHealthStatus.DEAD
                val ttl = if (healthy) HEALTHY_IMAGE_TTL_MS else BROKEN_IMAGE_TTL_MS
                putEntry(imageKey(trimmed), EntryKind.IMAGE, status, ttl)
                healthy
            }
        }
    }

    fun markStreamHealthy(channelId: String, url: String) {
        val cleanUrl = url.trim()
        val cleanId = channelId.trim()
        if (cleanUrl.isNotEmpty()) {
            putEntry(streamUrlKey(cleanUrl), EntryKind.STREAM_URL, StreamHealthStatus.HEALTHY, HEALTHY_STREAM_TTL_MS)
            if (cleanId.isNotEmpty()) {
                removeEntry(streamIdKey(cleanId))
            }
        } else if (cleanId.isNotEmpty()) {
            putEntry(streamIdKey(cleanId), EntryKind.STREAM_ID, StreamHealthStatus.HEALTHY, HEALTHY_STREAM_TTL_MS)
        }
    }

    fun markStreamDead(channelId: String, url: String) {
        val cleanUrl = url.trim()
        val cleanId = channelId.trim()
        if (cleanUrl.isNotEmpty()) {
            putEntry(streamUrlKey(cleanUrl), EntryKind.STREAM_URL, StreamHealthStatus.DEAD, DEAD_STREAM_TTL_MS)
            if (cleanId.isNotEmpty()) {
                removeEntry(streamIdKey(cleanId))
            }
        } else if (cleanId.isNotEmpty()) {
            putEntry(streamIdKey(cleanId), EntryKind.STREAM_ID, StreamHealthStatus.DEAD, DEAD_STREAM_TTL_MS)
        }
    }

    fun markImageBroken(url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return
        putEntry(imageKey(cleanUrl), EntryKind.IMAGE, StreamHealthStatus.DEAD, BROKEN_IMAGE_TTL_MS)
    }

    fun isImageKnownBroken(url: String): Boolean {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return false
        return getEntry(imageKey(cleanUrl))?.status == StreamHealthStatus.DEAD
    }

    fun getStreamStatus(item: Item): StreamHealthStatus =
        if (item.local) StreamHealthStatus.HEALTHY else getStreamStatus(item.id, item.url)

    fun getStreamStatus(url: String): StreamHealthStatus = getStreamStatus("", url)

    fun getStreamStatus(channelId: String, url: String): StreamHealthStatus {
        val cleanUrl = url.trim()
        if (cleanUrl.startsWith("android.resource:", ignoreCase = true)) {
            return StreamHealthStatus.HEALTHY
        }
        if (cleanUrl.isNotEmpty()) {
            getEntry(streamUrlKey(cleanUrl))?.let { return it.status }
        }
        val cleanId = channelId.trim()
        if (cleanId.isNotEmpty()) {
            getEntry(streamIdKey(cleanId))?.let { return it.status }
        }
        return StreamHealthStatus.UNKNOWN
    }

    /**
     * Softly validates up to [maxProbes] uncached/stale web stream URLs in the background
     * without ever blocking the caller or main thread.
     */
    @JvmOverloads
    fun sweepInBackground(
        channels: List<Item>,
        scope: CoroutineScope,
        maxProbes: Int = DEFAULT_MAX_PROBES,
    ): Job {
        val limit = maxProbes.coerceAtLeast(0)
        val snapshot = if (limit == 0 || channels.isEmpty()) emptyList() else channels.toList()
        return scope.launch(probeDispatcher + sweepExceptionHandler) {
            if (limit == 0 || snapshot.isEmpty()) return@launch
            val targets =
                snapshot
                    .asSequence()
                    .filter { isWebAddress(it.url.trim()) }
                    .distinctBy { it.url.trim() }
                    .filter { getStreamStatus(it.id, it.url) == StreamHealthStatus.UNKNOWN }
                    .take(limit)
                    .toList()
            if (targets.isEmpty()) return@launch
            try {
                supervisorScope {
                    targets.map { channel ->
                        async(probeDispatcher) {
                            try {
                                probeStream(channel.url)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                false
                            }
                        }
                    }.awaitAll()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep background sweeper non-fatal if a child or scope fails unexpectedly.
            }
        }
    }

    /**
     * Filters confirmed-dead duplicate feeds when a healthy or unknown-status mirror exists in the
     * same normalized channel family, orders working primary feeds ahead of degraded/dead feeds,
     * and pushes confirmed-dead standalone channels to the bottom.
     *
     * Never mutates [Item.url] or [Item.id].
     */
    @JvmOverloads
    fun filterAndOrderChannels(
        channels: List<Item>,
        mirrorHealth: MirrorHealth? = null,
        hideDeadDuplicates: Boolean = true,
    ): List<Item> {
        if (channels.isEmpty()) return emptyList()

        data class Evaluated(
            val item: Item,
            val originalIndex: Int,
            val family: String,
            val status: StreamHealthStatus,
            val degraded: Boolean,
            val healthScore: Int,
            val isBackup: Boolean,
            val isIdleEvent: Boolean,
            val isSpanish: Boolean,
            val qualityRank: Int,
            val isEast: Boolean,
        )

        val evaluated = ArrayList<Evaluated>(channels.size)
        val familiesWithNonDead = HashSet<String>()

        for ((index, item) in channels.withIndex()) {
            if (isDecorativeSeparatorTitle(item.title)) continue
            val status = getStreamStatus(item)
            val family = channelFamilyKey(item)
            val degraded = mirrorHealth?.isDegraded(item.id) == true
            val score = mirrorHealth?.score(item.id) ?: 0
            if (status != StreamHealthStatus.DEAD) {
                familiesWithNonDead.add(family)
            }
            val cleaned = ChannelCleaner.cleanChannel(item)
            val qRank =
                when {
                    "4K" in cleaned.qualityBadges || "UHD" in cleaned.qualityBadges || "2160P" in cleaned.qualityBadges -> 4
                    "FHD" in cleaned.qualityBadges || "1080P" in cleaned.qualityBadges -> 3
                    "HD" in cleaned.qualityBadges || "720P" in cleaned.qualityBadges -> 2
                    "SD" in cleaned.qualityBadges -> 0
                    else -> 1
                }
            val upperTitle = item.title.uppercase(Locale.ROOT)
            evaluated.add(
                Evaluated(
                    item = item,
                    originalIndex = index,
                    family = family,
                    status = status,
                    degraded = degraded,
                    healthScore = score,
                    isBackup = cleaned.isBackupFeed || isBackupChannelTitle(item.title),
                    isIdleEvent = isIdleEventSlotTitle(item.title),
                    isSpanish = isSpanishOrAlternateFeed(item.title),
                    qualityRank = qRank,
                    isEast = upperTitle.contains("EAST"),
                )
            )
        }

        val working = ArrayList<Evaluated>(evaluated.size)
        val idleEventList = ArrayList<Evaluated>()
        val degradedList = ArrayList<Evaluated>()
        val deadList = ArrayList<Evaluated>()

        for (entry in evaluated) {
            if (entry.status == StreamHealthStatus.DEAD) {
                if (hideDeadDuplicates && entry.family in familiesWithNonDead) {
                    continue
                }
                deadList.add(entry)
            } else if (entry.degraded) {
                degradedList.add(entry)
            } else if (entry.isIdleEvent) {
                idleEventList.add(entry)
            } else {
                working.add(entry)
            }
        }

        // Within working feeds, preserve relative order across different channel families while
        // promoting confirmed-healthy, primary (non-backup), English, higher-quality feeds.
        if (working.size > 1) {
            val familyBuckets = HashMap<String, MutableList<Evaluated>>()
            for (entry in working) {
                familyBuckets.getOrPut(entry.family) { ArrayList(2) }.add(entry)
            }
            val comparator =
                compareBy<Evaluated>(
                    { it.status != StreamHealthStatus.HEALTHY },
                    { it.isBackup },
                    { it.isSpanish },
                    { -it.qualityRank },
                    { !it.isEast },
                    { -it.healthScore },
                    { it.originalIndex },
                )
            for (bucket in familyBuckets.values) {
                if (bucket.size > 1) {
                    bucket.sortWith(comparator)
                }
            }
            val familyCursors = HashMap<String, Int>(familyBuckets.size)
            for (i in working.indices) {
                val fam = working[i].family
                val bucket = familyBuckets[fam] ?: continue
                if (bucket.size > 1) {
                    val cursor = familyCursors[fam] ?: 0
                    working[i] = bucket[cursor]
                    familyCursors[fam] = cursor + 1
                }
            }
        }

        if (degradedList.size > 1) {
            degradedList.sortWith(compareBy<Evaluated>({ -it.healthScore }, { it.originalIndex }))
        }

        val result = ArrayList<Item>(working.size + degradedList.size + idleEventList.size + deadList.size)
        working.forEach { result.add(it.item) }
        degradedList.forEach { result.add(it.item) }
        idleEventList.forEach { result.add(it.item) }
        deadList.forEach { result.add(it.item) }
        return result
    }

    fun cacheSize(): Int = synchronized(cacheLock) { cache.size }

    fun clear() {
        synchronized(cacheLock) {
            cache.clear()
            prefs.edit().clear().apply()
        }
    }

    private suspend fun runProbeSafely(url: String): Boolean {
        return try {
            prober?.invoke(url) ?: executeHttpProbe(url)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            false
        }
    }

    private fun executeHttpProbe(url: String): Boolean {
        val headCode =
            try {
                val headRequest =
                    Request.Builder()
                        .url(url)
                        .head()
                        .header("User-Agent", DEFAULT_USER_AGENT)
                        .build()
                probeClient.newCall(headRequest).execute().use { it.code }
            } catch (_: IOException) {
                return false
            } catch (_: RuntimeException) {
                return false
            }

        if (headCode in 200..299) return true
        if (headCode != 405 && headCode != 501) return false

        return try {
            val rangeGetRequest =
                Request.Builder()
                    .url(url)
                    .get()
                    .header("Range", "bytes=0-0")
                    .header("User-Agent", DEFAULT_USER_AGENT)
                    .build()
            probeClient.newCall(rangeGetRequest).execute().use { response ->
                response.code in 200..299
            }
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun channelFamilyKey(item: Item): String {
        val sig = StreamFailoverManager.analyzeChannelName(item.title)
        return when {
            sig.affiliateBase.length >= 2 -> "fam:${sig.affiliateBase}"
            sig.regionalNormalized.isNotBlank() -> "fam:${sig.regionalNormalized}"
            sig.exactNormalized.isNotBlank() -> "fam:${sig.exactNormalized}"
            item.channel.isNotBlank() -> "epg:${item.channel.trim().lowercase(Locale.ROOT)}"
            else -> "id:${item.id}"
        }
    }

    private fun streamUrlKey(url: String): String = "s:${hash(url)}"

    private fun streamIdKey(channelId: String): String = "sid:${hash(channelId)}"

    private fun imageKey(url: String): String = "img:${hash(url)}"

    private fun getEntry(key: String): CacheEntry? {
        val now = clockMs()
        synchronized(cacheLock) {
            val entry = cache[key] ?: return null
            if (entry.expiresAtMs <= now) {
                cache.remove(key)
                prefs.edit().remove(key).apply()
                return null
            }
            entry.lastAccessMs = now
            return entry
        }
    }

    private fun putEntry(
        key: String,
        kind: EntryKind,
        status: StreamHealthStatus,
        ttlMs: Long,
    ) {
        val now = clockMs()
        val entry = CacheEntry(kind, status, now + ttlMs, now)
        synchronized(cacheLock) {
            cache[key] = entry
            val editor = prefs.edit()
            if (cache.size > maxEntries) {
                val expIter = cache.entries.iterator()
                while (expIter.hasNext()) {
                    val expired = expIter.next()
                    if (expired.value.expiresAtMs <= now) {
                        editor.remove(expired.key)
                        expIter.remove()
                    }
                }
                val lruIter = cache.entries.iterator()
                while (lruIter.hasNext() && cache.size > maxEntries) {
                    val eldest = lruIter.next()
                    editor.remove(eldest.key)
                    lruIter.remove()
                }
            }
            editor.putString(key, entry.serialize()).apply()
        }
    }

    private fun removeEntry(key: String) {
        synchronized(cacheLock) {
            if (cache.remove(key) != null) {
                prefs.edit().remove(key).apply()
            }
        }
    }

    private fun loadFromPrefs() {
        val now = clockMs()
        val all = prefs.all
        if (all.isEmpty()) return

        val valid = ArrayList<Pair<String, CacheEntry>>(all.size)
        val keysToRemove = ArrayList<String>()

        for ((key, raw) in all) {
            val str = raw as? String
            val parsed = str?.let(CacheEntry::parse)
            if (parsed == null || parsed.expiresAtMs <= now) {
                keysToRemove.add(key)
            } else {
                valid.add(key to parsed)
            }
        }

        valid.sortBy { it.second.lastAccessMs }
        val overflowCount = (valid.size - maxEntries).coerceAtLeast(0)
        for (i in 0 until overflowCount) {
            keysToRemove.add(valid[i].first)
        }

        synchronized(cacheLock) {
            for (i in overflowCount until valid.size) {
                val (key, entry) = valid[i]
                cache[key] = entry
            }
            if (keysToRemove.isNotEmpty()) {
                val editor = prefs.edit()
                keysToRemove.forEach { editor.remove(it) }
                editor.apply()
            }
        }
    }

    companion object {
        const val PREFS_NAME = "channel_health_sweeper"
        const val DEAD_STREAM_TTL_MS = 30L * 60L * 1000L
        const val HEALTHY_STREAM_TTL_MS = 2L * 60L * 60L * 1000L
        const val BROKEN_IMAGE_TTL_MS = 6L * 60L * 60L * 1000L
        const val HEALTHY_IMAGE_TTL_MS = 2L * 60L * 60L * 1000L
        const val CONNECT_TIMEOUT_MS = 2000L
        const val READ_TIMEOUT_MS = 2500L
        const val CALL_TIMEOUT_MS = 5000L
        const val MAX_CONCURRENT_PROBES = 3
        const val DEFAULT_MAX_PROBES = 20
        const val DEFAULT_MAX_CACHE_ENTRIES = 512
        private const val DEFAULT_USER_AGENT = "LanternTV-Android/2.44"
    }
}
