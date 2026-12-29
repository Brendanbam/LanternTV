package tv.lantern

import androidx.lifecycle.lifecycleScope
import java.net.SocketTimeoutException
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.*

// Each worker owns its connection. Cancellation closes that read only.
internal class ReadHandle {
    @Volatile var cancelled = false
    @Volatile var connection: java.net.HttpURLConnection? = null

    fun checkActive() {
        if (cancelled) throw CancellationException("Provider request cancelled")
    }
}
internal val currentRead = ThreadLocal<ReadHandle>()
@OptIn(ExperimentalCoroutinesApi::class) private val readers = Dispatchers.IO.limitedParallelism(4)

internal suspend fun <T> boundedRead(ms: Long, read: () -> T): T =
    boundedRead(ms, readers, read)

private suspend fun <T> boundedRead(ms: Long, dispatcher: CoroutineDispatcher, read: () -> T): T {
    val result = withTimeoutOrNull(ms) {
        suspendCancellableCoroutine<Result<T>> { reply ->
            val handle = ReadHandle()
            val task = java.util.concurrent.FutureTask<Unit> {
                currentRead.set(handle)
                try {
                    val outcome = runCatching { handle.checkActive(); read() }
                    if (reply.isActive) reply.resumeWith(Result.success(outcome))
                } finally {
                    currentRead.remove()
                }
            }
            reply.invokeOnCancellation {
                handle.cancelled = true
                task.cancel(true)
                handle.connection?.let { conn ->
                    Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable { runCatching { conn.disconnect() } })
                }
            }
            dispatcher.dispatch(EmptyCoroutineContext, task)
        }
    } ?: throw SocketTimeoutException()
    return result.getOrThrow()
}

// Time out individual optional files without cancelling the account session.
internal suspend fun <T> startupRead(timeoutMs: Long, read: () -> T): T? =
    try {
        boundedRead(timeoutMs, read)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

// A slow catalog refresh must not consume the deadline for an interactive request.
@OptIn(ExperimentalCoroutinesApi::class)
private val foregroundReaders = Dispatchers.IO.limitedParallelism(2)

internal suspend fun <T> providerRead(
    timeoutMs: Long = 35_000L,
    onRetry: () -> Unit = {},
    read: () -> T,
): T {
    try {
        return boundedRead(timeoutMs, foregroundReaders, read)
    } catch (_: SocketTimeoutException) {
        onRetry()
        delay(750)
        return boundedRead(timeoutMs, foregroundReaders, read)
    }
}

internal suspend fun Main.awaitLiveHeadStart(api: Xtream) {
    withTimeoutOrNull(12000) {
        while (provider === api && "live" in sectionsLoading) delay(150)
    }
}

internal data class SectionMerge(val items: List<Item>, val previous: List<Item>)

// Compute against an immutable snapshot. If another section finishes while we
// work, rebase on its result instead of overwriting it when we return to Main.
internal suspend fun Main.mergeSection(api: Xtream, series: Boolean, load: CatalogLoad): SectionMerge? {
    while (provider === api) {
        val snapshot = p.catalog
        val result = withContext(Dispatchers.Default) {
            val (previous, other) = snapshot.partition { it.show.isNotBlank() == series }
            val episodes = if (series)
                previous.filter { it.seriesId.isEmpty() }.groupBy { it.seriesKey }
            else emptyMap()
            val fresh = if (episodes.isEmpty()) load.items else buildList {
                for (item in load.items) {
                    val existing = episodes[item.seriesKey]
                    if (existing == null || item.seriesId.isEmpty()) add(item) else addAll(existing)
                }
            }
            val updated = if (load.partial) (fresh + previous).distinctBy {
                if (series && it.seriesId.isNotEmpty()) it.seriesKey else it.id
            } else fresh
            val next = when {
                previous == updated -> snapshot
                other.isEmpty() -> updated
                else -> other + updated
            }
            SectionMerge(next, previous)
        }
        if (provider !== api) return null
        if (p.catalog !== snapshot) continue
        p.catalog = result.items
        return result
    }
    return null
}

internal suspend fun Main.replaceEpisodes(api: Xtream, series: Item, items: List<Item>, request: Long): Boolean {
    val key = series.seriesKey
    while (provider === api && request == episodeRequest) {
        val snapshot = p.catalog
        val next = withContext(Dispatchers.Default) {
            snapshot.filterNot { it.seriesKey == key } + items
        }
        if (provider !== api || request != episodeRequest) return false
        if (p.catalog !== snapshot) continue
        p.catalog = next
        return true
    }
    return false
}

fun Main.loadSection(
    api: Xtream,
    kind: String,
    restoreId: String = "",
    prior: String = "",
    resume: Boolean = false,
    prioritizeLive: Boolean = false,
) {
    if (provider !== api || kind in sectionsLoading) return
    sectionsLoading = sectionsLoading + kind
    catalogErrors = catalogErrors - kind
    lifecycleScope.launch(bgExceptionHandler) {
        try {
            if (prioritizeLive) {
                awaitLiveHeadStart(api)
                if (provider !== api) return@launch
            }
            val load =
                boundedRead(if (kind == "live") 60000L else 120000L) { api.loadCatalog(kind) }
            if (provider !== api) return@launch
            vodLoads = vodLoads + (kind to load)
            vodCategories = vodCategories + (kind to load.categories)
            val entries = load.items
            if (kind == "live") {
                if (entries.isNotEmpty()) {
                    if (load.partial) {
                        catalogErrors = catalogErrors + ("live" to "Some channel groups could not load.")
                        p.notice = "Showing available channels. Retry for the full list."
                    }
                    val priorChannels = channels
                    val nextChannels = withContext(Dispatchers.Default) {
                        val next = if (load.partial) (entries + priorChannels).distinctBy { it.id } else entries
                        if (next == priorChannels) priorChannels else next
                    }
                    if (provider !== api || channels !== priorChannels) return@launch
                    channels = nextChannels
                    if (p.current.url.isEmpty() && !full) {
                        val savedId = p.text("channel")
                        p.current = entries.firstOrNull { it.id == savedId } ?: entries.first()
                    }
                    if (page == 0 && !full && p.foreground && p.player == null) liveChannel()
                    if (Vault.saved(applicationContext) && !load.partial)
                        withContext(Dispatchers.IO) {
                            runCatching { LiveCache.save(applicationContext, api.account, entries) }
                        }
                } else catalogErrors = catalogErrors + (kind to "No US channels were found.")
            } else {
                val series = kind == "series"
                val restore = withContext(Dispatchers.Default) {
                    if (series && prior.isNotBlank()) entries.find { it.seriesKey == prior }
                        ?: entries.singleOrNull { it.show == prior } else null
                }
                mergeSection(api, series, load) ?: return@launch
                if (
                    Vault.saved(applicationContext) &&
                        !load.partial &&
                        (entries.isNotEmpty() || load.categories.isNotEmpty())
                ) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            CatalogCache.save(
                                applicationContext,
                                api.account,
                                kind,
                                entries,
                                load.categories,
                            )
                        }
                    }
                }
                val restoreRequest = episodeRequest
                val episodes =
                    if (restore != null && !loadingEpisodes && (page == 2 || resume))
                        try {
                            boundedRead(25000) { api.episodes(restore) }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            emptyList()
                        }
                    else emptyList()
                if (provider !== api) return@launch
                if (
                    episodes.isNotEmpty() && restore != null && show.isEmpty() && !loadingEpisodes
                ) {
                    if (!replaceEpisodes(api, restore, episodes, restoreRequest)) return@launch
                    if (page == 2) show = restore.seriesKey
                }
                if (
                    resume &&
                        page == (if (series) 2 else 1) &&
                        !full &&
                        detail == null &&
                        p.foreground &&
                        p.destination.isEmpty() &&
                        p.text("current") == restoreId
                ) {
                    p.catalog
                        .firstOrNull {
                            it.id == restoreId &&
                                it.url.isNotEmpty() &&
                                it.show.isNotBlank() == series
                        }
                        ?.let { watch(it) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (provider === api) {
                catalogErrors = catalogErrors + (kind to catalogProblem(e))
                if (e is CatalogRequestException && e.categories.isNotEmpty())
                    vodCategories = vodCategories + (kind to e.categories)
                if (kind == "live" && channels.isNotEmpty())
                    p.notice = "Using saved channels. Live TV refresh failed."
            }
        } finally {
            if (provider === api) sectionsLoading = sectionsLoading - kind
        }
    }
}

internal object LiveCache {
    private fun file(c: android.content.Context, a: Account) =
        java.io.File(c.cacheDir, "live-" + a.key)

    fun clear(c: android.content.Context, a: Account) {
        file(c, a).delete()
    }

    fun save(c: android.content.Context, a: Account, entries: List<Item>) {
        val data = org.json.JSONArray()
        for (m in entries) {
            val parts = m.version.split(':', limit = 5)
            if (parts.size != 5 || parts[0] != a.key || parts[1] != "live") continue
            data.put(
                org.json
                    .JSONArray()
                    .put(m.title)
                    .put(m.channel)
                    .put(m.genre)
                    .put(parts[2])
                    .put(parts[3])
                    .put(parts[4])
                    .put(m.artworkUrl.orEmpty())
            )
        }
        if (data.length() == 0) return
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, Vault.key())
        cipher.updateAAD(a.key.toByteArray())
        val bytes = cipher.doFinal(data.toString().toByteArray())
        val dest = android.util.AtomicFile(file(c, a))
        val out = dest.startWrite()
        try {
            out.write(cipher.iv)
            out.write(bytes)
            dest.finishWrite(out)
        } catch (e: Exception) {
            dest.failWrite(out)
            throw e
        }
    }

    fun read(c: android.content.Context, a: Account): List<Item> {
        val f = file(c, a)
        if (!f.exists()) return emptyList()
        val bytes = android.util.AtomicFile(f).readFully()
        if (bytes.size <= 12) return emptyList()
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE,
            Vault.key(),
            javax.crypto.spec.GCMParameterSpec(128, bytes, 0, 12),
        )
        cipher.updateAAD(a.key.toByteArray())
        val data =
            org.json.JSONArray(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
        return (0 until data.length()).mapNotNull { index ->
            if (index % 128 == 0) currentRead.get()?.checkActive()
            val r = data.optJSONArray(index) ?: return@mapNotNull null
            if (r.length() < 7) return@mapNotNull null
            val title = r.optString(0).trim()
            val id = r.optString(3).trim()
            val ext = r.optString(4).trim()
            if (title.isEmpty() || id.isEmpty() || ext.isEmpty()) return@mapNotNull null
            val url = a.media("live", id, ext)
            if (!isWebAddress(url)) return@mapNotNull null
            Item(
                title,
                url,
                R.drawable.field,
                true,
                r.optString(1),
                genre = r.optString(2),
                version = "${a.key}:live:$id:$ext:${r.optString(5)}",
                artworkUrl = r.optString(6).trim().takeIf(::isWebAddress),
            )
        }
    }
}

internal data class CachedCatalog(
    val vod: List<Item> = emptyList(),
    val series: List<Item> = emptyList(),
    val categories: Map<String, List<VodCategory>> = emptyMap(),
)

internal object CatalogCache {
    private val kinds = listOf("vod", "series")

    private fun file(c: android.content.Context, a: Account, kind: String) =
        java.io.File(c.cacheDir, "catalog-$kind-${a.key}")

    fun clear(c: android.content.Context, a: Account) {
        for (kind in kinds) file(c, a, kind).delete()
    }

    // Serialize large JSON allocations on IO workers to reduce peak heap pressure.
    @Synchronized
    fun save(
        c: android.content.Context,
        a: Account,
        kind: String,
        entries: List<Item>,
        categories: List<VodCategory>,
    ) {
        require(kind in kinds) { "Unsupported catalog cache kind: $kind" }
        if (entries.isEmpty() && categories.isEmpty()) {
            file(c, a, kind).delete()
            return
        }
        val cats = org.json.JSONArray()
        for (cat in categories) {
            cats.put(org.json.JSONArray().put(cat.id).put(cat.name))
        }
        val items = org.json.JSONArray()
        val series = kind == "series"
        for (m in entries) {
            val parts = m.version.split(':', limit = 5)
            val expectedUrl =
                if (parts.size == 5 && parts[0] == a.key && parts[1] == kind) {
                    if (series) "" else a.media("movie", parts[2], parts[3])
                } else null
            val storedUrl = if (expectedUrl != null && m.url == expectedUrl) "" else m.url
            items.put(
                org.json
                    .JSONArray()
                    .put(m.title)
                    .put(m.genre)
                    .put(m.show)
                    .put(m.seriesId)
                    .put(m.englishVod)
                    .put(m.artworkUrl.orEmpty())
                    .put(m.description)
                    .put(m.addedAt)
                    .put(m.year)
                    .put(m.duration)
                    .put(m.rating)
                    .put(org.json.JSONArray(m.castNames))
                    .put(m.channel)
                    .put(m.season)
                    .put(m.episode)
                    .put(m.parentSeriesId)
                    .put(m.version)
                    .put(storedUrl)
            )
        }
        val payload =
            org.json
                .JSONObject()
                .put("categories", cats)
                .put("items", items)
                .toString()
                .toByteArray(Charsets.UTF_8)
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, Vault.key())
        cipher.updateAAD("$kind:${a.key}".toByteArray(Charsets.UTF_8))
        val bytes = cipher.doFinal(payload)
        val dest = android.util.AtomicFile(file(c, a, kind))
        val out = dest.startWrite()
        try {
            out.write(cipher.iv)
            out.write(bytes)
            dest.finishWrite(out)
        } catch (e: Exception) {
            dest.failWrite(out)
            throw e
        }
    }

    @Synchronized
    fun readKind(
        c: android.content.Context,
        a: Account,
        kind: String,
    ): Pair<List<Item>, List<VodCategory>> {
        currentRead.get()?.checkActive()
        require(kind in kinds) { "Unsupported catalog cache kind: $kind" }
        val f = file(c, a, kind)
        if (!f.exists()) return emptyList<Item>() to emptyList()
        val bytes = android.util.AtomicFile(f).readFully()
        if (bytes.size <= 12) return emptyList<Item>() to emptyList()
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE,
            Vault.key(),
            javax.crypto.spec.GCMParameterSpec(128, bytes, 0, 12),
        )
        cipher.updateAAD("$kind:${a.key}".toByteArray(Charsets.UTF_8))
        val obj =
            org.json.JSONObject(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
        val catsArr = obj.optJSONArray("categories") ?: org.json.JSONArray()
        val categories =
            (0 until catsArr.length()).mapNotNull { index ->
                if (index % 128 == 0) currentRead.get()?.checkActive()
                val row = catsArr.optJSONArray(index) ?: return@mapNotNull null
                if (row.length() < 2) return@mapNotNull null
                VodCategory(row.optString(0), row.optString(1))
            }
        val itemsArr = obj.optJSONArray("items") ?: org.json.JSONArray()
        val series = kind == "series"
        val items =
            (0 until itemsArr.length()).mapNotNull { index ->
                if (index % 128 == 0) currentRead.get()?.checkActive()
                val r = itemsArr.optJSONArray(index) ?: return@mapNotNull null
                if (r.length() < 18) return@mapNotNull null
                val title = r.optString(0)
                if (title.isBlank()) return@mapNotNull null
                val show = r.optString(2)
                val castArr = r.optJSONArray(11)
                val castNames =
                    if (castArr == null) emptyList()
                    else (0 until castArr.length()).mapNotNull { i ->
                        castArr.optString(i).takeIf { it.isNotBlank() }
                    }
                val version = r.optString(16)
                val storedUrl = r.optString(17)
                val url =
                    if (storedUrl.isNotEmpty() || series) storedUrl
                    else {
                        val parts = version.split(':', limit = 5)
                        if (parts.size == 5 && parts[0] == a.key) a.media("movie", parts[2], parts[3])
                        else ""
                    }
                if (!series && !isWebAddress(url)) return@mapNotNull null
                Item(
                    title = title,
                    url = url,
                    art = if (show.isNotBlank()) R.drawable.harbor else R.drawable.ridge,
                    live = false,
                    channel = r.optString(12),
                    genre = r.optString(1),
                    show = show,
                    season = r.optInt(13),
                    episode = r.optInt(14),
                    version = version,
                    description = r.optString(6),
                    seriesId = r.optString(3),
                    englishVod = r.optBoolean(4),
                    parentSeriesId = r.optString(15),
                    artworkUrl = r.optString(5).trim().takeIf(::isWebAddress),
                    addedAt = r.optLong(7),
                    year = r.optString(8),
                    duration = r.optString(9),
                    rating = r.optString(10),
                    castNames = castNames,
                )
            }
        return items to categories
    }

    fun read(c: android.content.Context, a: Account): CachedCatalog {
        val (vod, vodCats) = readKind(c, a, "vod")
        val (series, seriesCats) = readKind(c, a, "series")
        val categories = buildMap {
            if (vodCats.isNotEmpty()) put("vod", vodCats)
            if (seriesCats.isNotEmpty()) put("series", seriesCats)
        }
        return CachedCatalog(vod = vod, series = series, categories = categories)
    }
}
