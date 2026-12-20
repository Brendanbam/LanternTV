package tv.lantern

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody

/**
 * Shared OkHttp networking layer for LanternTV with connection pooling,
 * optional disk HTTP cache, in-memory TTL cache, in-flight request
 * deduplication, and a fast-fail poster client with dead-URL/dead-host
 * circuit breaking.
 */
object LanternHttp {
    private const val DEFAULT_USER_AGENT = "LanternTV-Android/2.44"
    private const val DEFAULT_TEXT_TTL_MS = 30_000L
    private const val DEFAULT_MAX_TEXT_BYTES = 2 * 1024 * 1024
    private const val DEFAULT_MAX_BYTES = 8 * 1024 * 1024
    private const val DEFAULT_POSTER_MAX_BYTES = 5 * 1024 * 1024
    private const val TEXT_CACHE_MAX_ENTRIES = 256
    private const val DEAD_URL_MAX_ENTRIES = 1024
    private const val DEAD_URL_TTL_SECONDS = 120L
    private const val DEAD_HOST_TTL_SECONDS = 60L
    private const val DEAD_HOST_FAILURE_THRESHOLD = 4
    private const val DISK_CACHE_BYTES = 25L * 1024L * 1024L

    private val connectionPool = ConnectionPool(12, 5, TimeUnit.MINUTES)
    private val dispatcher =
        Dispatcher().apply {
            maxRequests = 48
            maxRequestsPerHost = 12
        }

    private val baseClient: OkHttpClient =
        OkHttpClient.Builder()
            .connectionPool(connectionPool)
            .dispatcher(dispatcher)
            .connectTimeout(5000, TimeUnit.MILLISECONDS)
            .readTimeout(10000, TimeUnit.MILLISECONDS)
            .callTimeout(15000, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()

    @Volatile private var diskCache: Cache? = null
    private val initLock = Any()

    @Volatile
    var client: OkHttpClient = baseClient
        private set

    val posterClient: OkHttpClient =
        baseClient
            .newBuilder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(3500, TimeUnit.MILLISECONDS)
            .callTimeout(5000, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()

    internal val downloadClient: OkHttpClient by lazy {
        baseClient
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10000, TimeUnit.MILLISECONDS)
            .readTimeout(20000, TimeUnit.MILLISECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .cache(null)
            .build()
    }

    private data class CachedText(val value: String, val expiresAtNanos: Long)

    private class HostCircuitState {
        var consecutiveFailures: Int = 0
        @Volatile var openUntilNanos: Long = 0L
    }

    private val textCache = ConcurrentHashMap<String, CachedText>()
    private val inFlightText = ConcurrentHashMap<String, CompletableFuture<String>>()
    private val inFlightBytes = ConcurrentHashMap<String, CompletableFuture<ByteArray>>()
    private val inFlightPosters = ConcurrentHashMap<String, CompletableFuture<ByteArray?>>()
    private val deadUrls = ConcurrentHashMap<String, Long>()
    private val hostStates = ConcurrentHashMap<String, HostCircuitState>()

    /** Initializes the optional 25MB OkHttp disk cache under `cacheDir/http_cache`. */
    fun init(context: Context) {
        if (diskCache != null) return
        synchronized(initLock) {
            if (diskCache != null) return
            val dir = File(context.applicationContext.cacheDir, "http_cache")
            val cache = Cache(dir, DISK_CACHE_BYTES)
            diskCache = cache
            client = baseClient.newBuilder().cache(cache).build()
        }
    }

    @JvmOverloads
    fun fetchText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        ttlMs: Long = 0L,
        maxBytes: Int = DEFAULT_MAX_TEXT_BYTES,
        userAgent: String = DEFAULT_USER_AGENT,
        bypassHttpCache: Boolean = false,
    ): String {
        val key = textCacheKey(url, headers)
        if (ttlMs > 0L) {
            getCachedText(key)?.let { return it }
        }
        val text = executeTextRequest(url, headers, maxBytes, userAgent, bypassHttpCache)
        if (ttlMs > 0L) {
            putCachedText(key, text, ttlMs)
        }
        return text
    }

    @JvmOverloads
    fun fetchTextDeduped(
        url: String,
        headers: Map<String, String> = emptyMap(),
        ttlMs: Long = DEFAULT_TEXT_TTL_MS,
        maxBytes: Int = DEFAULT_MAX_TEXT_BYTES,
        userAgent: String = DEFAULT_USER_AGENT,
        bypassHttpCache: Boolean = false,
    ): String {
        val key = textCacheKey(url, headers)
        if (ttlMs > 0L) {
            getCachedText(key)?.let { return it }
        }
        val fresh = CompletableFuture<String>()
        val existing = inFlightText.putIfAbsent(key, fresh)
        if (existing != null) {
            return awaitFuture(existing)
        }
        try {
            if (ttlMs > 0L) {
                getCachedText(key)?.let { cached ->
                    fresh.complete(cached)
                    return cached
                }
            }
            val result = executeTextRequest(url, headers, maxBytes, userAgent, bypassHttpCache)
            if (ttlMs > 0L) {
                putCachedText(key, result, ttlMs)
            }
            fresh.complete(result)
            return result
        } catch (t: Throwable) {
            fresh.completeExceptionally(t)
            throw t
        } finally {
            inFlightText.remove(key, fresh)
        }
    }

    @JvmOverloads
    fun fetchBytes(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = DEFAULT_MAX_BYTES,
        userAgent: String = DEFAULT_USER_AGENT,
        bypassHttpCache: Boolean = false,
    ): ByteArray {
        val request = buildGetRequest(url, headers, userAgent, bypassHttpCache)
        client.newCall(request).execute().use { response ->
            if (response.code != 200) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty response body")
            return readLimitedBytes(body, maxBytes)
        }
    }

    @JvmOverloads
    fun fetchBytesDeduped(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = DEFAULT_MAX_BYTES,
        userAgent: String = DEFAULT_USER_AGENT,
        bypassHttpCache: Boolean = false,
    ): ByteArray {
        val key = textCacheKey(url, headers)
        val fresh = CompletableFuture<ByteArray>()
        val existing = inFlightBytes.putIfAbsent(key, fresh)
        if (existing != null) {
            return awaitFuture(existing)
        }
        try {
            val result = fetchBytes(url, headers, maxBytes, userAgent, bypassHttpCache)
            fresh.complete(result)
            return result
        } catch (t: Throwable) {
            fresh.completeExceptionally(t)
            throw t
        } finally {
            inFlightBytes.remove(key, fresh)
        }
    }

    /**
     * Fetches poster image bytes using the fast-fail [posterClient], coalescing concurrent
     * identical URLs and short-circuiting dead URLs (120s) and dead hosts (>=4 consecutive
     * timeout/DNS/connect failures -> tripped for 60s).
     */
    @JvmOverloads
    fun fetchPosterBytes(
        url: String,
        maxBytes: Int = DEFAULT_POSTER_MAX_BYTES,
    ): ByteArray? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        val host = parsed.host.lowercase(Locale.ROOT)
        val now = System.nanoTime()

        if (isDeadUrlInternal(url, now) || isHostCircuitOpenInternal(host, now)) {
            return null
        }

        val fresh = CompletableFuture<ByteArray?>()
        val existing = inFlightPosters.putIfAbsent(url, fresh)
        if (existing != null) {
            return runCatching { awaitFuture(existing) }.getOrNull()
        }
        try {
            val checkNow = System.nanoTime()
            if (isDeadUrlInternal(url, checkNow) || isHostCircuitOpenInternal(host, checkNow)) {
                fresh.complete(null)
                return null
            }
            val result = executePosterRequest(url, host, maxBytes)
            fresh.complete(result)
            return result
        } catch (t: Throwable) {
            fresh.completeExceptionally(t)
            return null
        } finally {
            inFlightPosters.remove(url, fresh)
        }
    }

    fun isDeadUrl(url: String): Boolean = isDeadUrlInternal(url, System.nanoTime())

    fun isHostCircuitOpen(host: String): Boolean =
        isHostCircuitOpenInternal(host.lowercase(Locale.ROOT), System.nanoTime())

    internal fun resetForTest() {
        textCache.clear()
        inFlightText.clear()
        inFlightBytes.clear()
        inFlightPosters.clear()
        deadUrls.clear()
        hostStates.clear()
    }

    private fun executeTextRequest(
        url: String,
        headers: Map<String, String>,
        maxBytes: Int,
        userAgent: String,
        bypassHttpCache: Boolean,
    ): String {
        val request = buildGetRequest(url, headers, userAgent, bypassHttpCache)
        client.newCall(request).execute().use { response ->
            if (response.code != 200) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty response body")
            val bytes = readLimitedBytes(body, maxBytes)
            val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            return String(bytes, charset)
        }
    }

    private fun executePosterRequest(url: String, host: String, maxBytes: Int): ByteArray? {
        val request =
            Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", DEFAULT_USER_AGENT)
                .build()
        return try {
            posterClient.newCall(request).execute().use { response ->
                if (response.code != 200) {
                    recordHostSuccess(host)
                    markDeadUrl(url)
                    return null
                }
                val body = response.body
                if (body == null) {
                    recordHostSuccess(host)
                    markDeadUrl(url)
                    return null
                }
                val bytes = readLimitedBytes(body, maxBytes)
                if (bytes.isEmpty()) {
                    recordHostSuccess(host)
                    markDeadUrl(url)
                    return null
                }
                recordHostSuccess(host)
                deadUrls.remove(url)
                bytes
            }
        } catch (_: IOException) {
            markDeadUrl(url)
            recordHostTransportFailure(host)
            null
        } catch (_: RuntimeException) {
            markDeadUrl(url)
            null
        }
    }

    private fun isDeadUrlInternal(url: String, nowNanos: Long): Boolean {
        val expiresAt = deadUrls[url] ?: return false
        if (expiresAt > nowNanos) return true
        deadUrls.remove(url, expiresAt)
        return false
    }

    private fun markDeadUrl(url: String) {
        val now = System.nanoTime()
        if (deadUrls.size >= DEAD_URL_MAX_ENTRIES) {
            deadUrls.entries.removeIf { it.value <= now }
            if (deadUrls.size >= DEAD_URL_MAX_ENTRIES) {
                val iter = deadUrls.keys.iterator()
                var toRemove = deadUrls.size - (DEAD_URL_MAX_ENTRIES * 3 / 4)
                while (iter.hasNext() && toRemove-- > 0) {
                    iter.next()
                    iter.remove()
                }
            }
        }
        deadUrls[url] = now + TimeUnit.SECONDS.toNanos(DEAD_URL_TTL_SECONDS)
    }

    private fun isHostCircuitOpenInternal(host: String, nowNanos: Long): Boolean {
        val state = hostStates[host] ?: return false
        return state.openUntilNanos > nowNanos
    }

    private fun recordHostSuccess(host: String) {
        val state = hostStates[host] ?: return
        synchronized(state) {
            state.consecutiveFailures = 0
            state.openUntilNanos = 0L
        }
    }

    private fun recordHostTransportFailure(host: String) {
        val state = hostStates.computeIfAbsent(host) { HostCircuitState() }
        val now = System.nanoTime()
        synchronized(state) {
            state.consecutiveFailures += 1
            if (state.consecutiveFailures >= DEAD_HOST_FAILURE_THRESHOLD) {
                state.openUntilNanos = now + TimeUnit.SECONDS.toNanos(DEAD_HOST_TTL_SECONDS)
            }
        }
    }

    private fun buildGetRequest(
        url: String,
        headers: Map<String, String>,
        userAgent: String,
        bypassHttpCache: Boolean,
    ): Request {
        val builder = Request.Builder().url(url).get()
        if (bypassHttpCache) {
            builder.cacheControl(CacheControl.FORCE_NETWORK)
        }
        if (userAgent.isNotBlank()) {
            builder.header("User-Agent", userAgent)
        }
        headers.forEach { (name, value) -> builder.header(name, value) }
        return builder.build()
    }

    private fun readLimitedBytes(body: ResponseBody, maxBytes: Int): ByteArray {
        val contentLength = body.contentLength()
        if (contentLength > maxBytes) {
            throw IOException("Response too large ($contentLength bytes > $maxBytes)")
        }
        body.byteStream().use { input ->
            val initialSize = if (contentLength in 1..65536) contentLength.toInt() else 8192
            val out = ByteArrayOutputStream(initialSize)
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw IOException("Response too large (> $maxBytes bytes)")
                }
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }

    private fun textCacheKey(url: String, headers: Map<String, String>): String {
        if (headers.isEmpty()) return url
        return buildString {
            append(url)
            headers.entries.sortedBy { it.key }.forEach { (k, v) ->
                append('\u0000').append(k).append('=').append(v)
            }
        }
    }

    private fun getCachedText(key: String, nowNanos: Long = System.nanoTime()): String? {
        val entry = textCache[key] ?: return null
        if (entry.expiresAtNanos > nowNanos) return entry.value
        textCache.remove(key, entry)
        return null
    }

    private fun putCachedText(
        key: String,
        value: String,
        ttlMs: Long,
        nowNanos: Long = System.nanoTime(),
    ) {
        if (ttlMs <= 0L) return
        if (textCache.size >= TEXT_CACHE_MAX_ENTRIES) {
            textCache.entries.removeIf { it.value.expiresAtNanos <= nowNanos }
            if (textCache.size >= TEXT_CACHE_MAX_ENTRIES) {
                val oldest =
                    textCache.entries.sortedBy { it.value.expiresAtNanos }.take(
                        textCache.size - (TEXT_CACHE_MAX_ENTRIES * 3 / 4)
                    )
                oldest.forEach { textCache.remove(it.key, it.value) }
            }
        }
        textCache[key] = CachedText(value, nowNanos + TimeUnit.MILLISECONDS.toNanos(ttlMs))
    }

    private fun <T> awaitFuture(future: CompletableFuture<T>): T {
        return try {
            future.get()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Request interrupted", e)
        } catch (e: ExecutionException) {
            val cause = e.cause
            when (cause) {
                is IOException -> throw cause
                is RuntimeException -> throw cause
                is Error -> throw cause
                null -> throw IOException("Request failed", e)
                else -> throw IOException(cause)
            }
        }
    }
}
