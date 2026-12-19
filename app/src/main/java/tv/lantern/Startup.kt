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

internal suspend fun <T> boundedRead(ms: Long, read: () -> T): T {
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
            readers.dispatch(EmptyCoroutineContext, task)
        }
    } ?: throw SocketTimeoutException()
    return result.getOrThrow()
}

internal suspend fun Main.awaitLiveHeadStart(api: Xtream) {
    withTimeoutOrNull(12000) {
        while (provider === api && "live" in sectionsLoading) delay(150)
    }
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
    lifecycleScope.launch {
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
                    channels = if (load.partial) (entries + channels).distinctBy { it.id } else entries
                    if (p.current.url.isEmpty() && !full)
                        p.current =
                            entries.firstOrNull { it.id == p.text("channel") } ?: entries.first()
                    if (page == 0 && !full && p.foreground && p.player == null) liveChannel()
                    if (Vault.saved(applicationContext) && !load.partial)
                        withContext(Dispatchers.IO) {
                            runCatching { LiveCache.save(applicationContext, api.account, entries) }
                        }
                } else catalogErrors = catalogErrors + (kind to "No US channels were found.")
            } else {
                val series = kind == "series"
                val restore =
                    if (series && prior.isNotBlank()) entries.find { it.seriesKey == prior }
                        ?: entries.singleOrNull { it.show == prior } else null
                p.catalog = p.catalog.filterNot { it.show.isNotBlank() == series } + entries
                val episodes =
                    if (restore != null && (page == 2 || resume))
                        try {
                            boundedRead(25000) { api.episodes(restore) }
                        } catch (_: Exception) {
                            emptyList()
                        }
                    else emptyList()
                if (provider !== api) return@launch
                if (
                    episodes.isNotEmpty() && restore != null && show.isEmpty() && !loadingEpisodes
                ) {
                    p.catalog = p.catalog.filterNot { it.seriesKey == restore.seriesKey } + episodes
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
                if (e is CatalogRequestException)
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
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE,
            Vault.key(),
            javax.crypto.spec.GCMParameterSpec(128, bytes, 0, 12),
        )
        cipher.updateAAD(a.key.toByteArray())
        val data =
            org.json.JSONArray(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
        return List(data.length()) { index ->
            val r = data.getJSONArray(index)
            val id = r.getString(3)
            val ext = r.getString(4)
            Item(
                r.getString(0),
                a.media("live", id, ext),
                R.drawable.field,
                true,
                r.getString(1),
                genre = r.getString(2),
                version = "${a.key}:live:$id:$ext:${r.getString(5)}",
                artworkUrl = r.getString(6).takeIf { it.isNotBlank() },
            )
        }
    }
}
