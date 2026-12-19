package tv.lantern

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object ArtworkCache {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.IO.limitedParallelism(4)
    private val images =
        object :
            LruCache<String, Bitmap>(
                minOf(96 * 1024 * 1024, (Runtime.getRuntime().maxMemory() / 5).toInt())
                    .coerceAtLeast(24 * 1024 * 1024)
            ) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
        }
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()
    private val unavailable = LruCache<String, Long>(512)
    private val matches = LruCache<ArtworkQuery, ArtworkMatch>(512)
    private val lookupFailures = LruCache<ArtworkQuery, Long>(512)
    private val lookup = ArtworkLookup()
    private val lookupLock = kotlinx.coroutines.sync.Mutex()
    private var nextLookup = 0L

    private fun cacheKey(url: String, maxDim: Int) = "$maxDim|$url"

    fun peek(url: String?, maxDim: Int = 480): Bitmap? {
        if (url.isNullOrBlank()) return null
        return images.get(cacheKey(url, maxDim))
    }

    fun peekMatch(query: ArtworkQuery?): ArtworkMatch? = query?.let { matches.get(it) }

    suspend fun find(query: ArtworkQuery): ArtworkMatch? =
        withContext(dispatcher) {
            lookupLock.lock()
            try {
                matches.get(query)?.let {
                    return@withContext it
                }
                if ((lookupFailures.get(query) ?: 0L) > SystemClock.elapsedRealtime())
                    return@withContext null
                kotlinx.coroutines.delay(
                    (nextLookup - SystemClock.elapsedRealtime()).coerceAtLeast(0)
                )
                nextLookup = SystemClock.elapsedRealtime() + 650
                val match = runCatching { lookup.find(query) }.getOrNull()
                if (match != null) matches.put(query, match)
                else lookupFailures.put(query, SystemClock.elapsedRealtime() + 5 * 60_000L)
                match
            } finally {
                lookupLock.unlock()
            }
        }

    suspend fun load(url: String, maxDim: Int = 480): Bitmap? {
        val key = cacheKey(url, maxDim)
        images.get(key)?.let { return it }
        if ((unavailable.get(url) ?: 0L) > SystemClock.elapsedRealtime()) return null
        val fresh = CompletableDeferred<Bitmap?>()
        val existing = inFlight.putIfAbsent(key, fresh)
        if (existing != null) return existing.await()
        return try {
            val image = withContext(dispatcher) { runCatching { download(url, maxDim) }.getOrNull() }
            if (image != null) images.put(key, image)
            else unavailable.put(url, SystemClock.elapsedRealtime() + 90_000L)
            fresh.complete(image)
            image
        } finally {
            if (!fresh.isCompleted) fresh.complete(null)
            inFlight.remove(key, fresh)
        }
    }

    private fun download(url: String, maxDim: Int): Bitmap? {
        if (!isWebAddress(url)) return null
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 8000
        try {
            if (connection.responseCode != 200) return null
            val bytes =
                connection.inputStream.use { input ->
                    val result = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (result.size() + count > 5 * 1024 * 1024) return null
                        result.write(buffer, 0, count)
                    }
                    result.toByteArray()
                }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) return null
            while (
                maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) >
                    maxDim
            ) {
                options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
            }
            options.inJustDecodeBounds = false
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } finally {
            connection.disconnect()
        }
    }
}

private data class ArtworkFrame(val bitmap: Bitmap? = null, val match: ArtworkMatch? = null)

@Composable
private fun artworkFrame(m: Item, maxDim: Int): ArtworkFrame {
    val url = m.artworkUrl
    val query = remember(m.id) { m.artworkQuery() }
    val initial =
        remember(url, query, maxDim) {
            val cached = ArtworkCache.peek(url, maxDim)
            if (cached != null) ArtworkFrame(cached)
            else {
                val mCached = ArtworkCache.peekMatch(query)
                val bCached = ArtworkCache.peek(mCached?.imageUrl, maxDim)
                if (bCached != null) ArtworkFrame(bCached, mCached) else ArtworkFrame()
            }
        }
    return key(url, query, maxDim) {
        produceState(initial, url, query, maxDim) {
                if (value.bitmap != null) return@produceState
                val provider = url?.let { ArtworkCache.load(it, maxDim) }
                if (provider != null) {
                    value = ArtworkFrame(provider)
                } else if (query != null) {
                    val match = ArtworkCache.find(query)
                    val found = match?.let { ArtworkCache.load(it.imageUrl, maxDim) }
                    if (found != null) value = ArtworkFrame(found, match)
                }
            }
            .value
    }
}

@Composable
private fun ArtworkCredit(match: ArtworkMatch, mod: Modifier) {
    Surface(mod, shape = RoundedCornerShape(6.dp), color = obsidian.copy(alpha = 0.78f)) {
        Text(
            text = match.source,
            color = textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

fun isPortraitBitmap(bitmap: Bitmap?): Boolean =
    bitmap != null && bitmap.height > bitmap.width * 1.1f

@Composable
fun artworkBitmap(m: Item, maxDim: Int = 1280): Bitmap? = artworkFrame(m, maxDim).bitmap

@Composable
fun Art(m: Item, mod: Modifier = Modifier, alignment: Alignment = Alignment.Center) {
    val frame = artworkFrame(m, 1280)
    val bitmap = frame.bitmap
    if (bitmap != null) {
        Image(remember(bitmap) { bitmap.asImageBitmap() }, null, mod, alignment, ContentScale.Crop)
    } else if (m.local || m.live) {
        Image(painterResource(m.art), null, mod, alignment, ContentScale.Crop)
    }
}

@Composable
fun LibraryArtwork(m: Item, ratio: Float, cleanTitle: String = "") {
    val frame = artworkFrame(m, 720)
    val bitmap = frame.bitmap
    Box(
        Modifier.fillMaxWidth()
            .aspectRatio(ratio)
            .clip(round)
            .border(0.75.dp, glassBorder, round)
    ) {
        if (bitmap != null) {
            Image(
                remember(bitmap) { bitmap.asImageBitmap() },
                null,
                Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        } else if (m.local || m.live) {
            Image(
                painterResource(m.art),
                null,
                Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            val paletteSeed = kotlin.math.abs(m.id.hashCode()) % 4
            val gradientColors =
                when (paletteSeed) {
                    0 -> listOf(Color(0xFF451A03), Color(0xFFB45309), obsidian)
                    1 -> listOf(Color(0xFF082F49), Color(0xFF0369A1), obsidian)
                    2 -> listOf(Color(0xFF2E1065), Color(0xFF6D28D9), obsidian)
                    else -> listOf(Color(0xFF1E293B), Color(0xFF475569), obsidian)
                }
            Box(
                Modifier.matchParentSize()
                    .background(Brush.linearGradient(gradientColors))
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val label = cleanTitle.ifBlank { m.displayShow.ifBlank { m.displayTitle } }
                T(label.uppercase(), 16, true, cream.copy(alpha = 0.92f), lines = 3)
            }
        }
        frame.match?.let { ArtworkCredit(it, Modifier.align(Alignment.BottomStart).padding(6.dp)) }
    }
}

private val accentCache = LruCache<Int, Color>(64)

fun extractDominantAccent(bitmap: Bitmap?): Color {
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) return amber
    val key = System.identityHashCode(bitmap)
    accentCache.get(key)?.let { return it }
    val w = bitmap.width
    val h = bitmap.height
    var bestScore = -1f
    var bestColor = amber
    val hsv = FloatArray(3)
    val steps = 10
    for (iy in 1 until steps) {
        val y = (h * iy) / steps
        for (ix in 1 until steps) {
            val x = (w * ix) / steps
            val px = bitmap.getPixel(x, y)
            if (android.graphics.Color.alpha(px) < 180) continue
            android.graphics.Color.colorToHSV(px, hsv)
            val sat = hsv[1]
            val valBr = hsv[2]
            if (sat < 0.22f || valBr < 0.18f || valBr > 0.96f) continue
            val score = sat * 1.4f + valBr * 0.6f
            if (score > bestScore) {
                bestScore = score
                hsv[1] = sat.coerceIn(0.45f, 0.85f)
                hsv[2] = valBr.coerceIn(0.55f, 0.88f)
                bestColor = Color(android.graphics.Color.HSVToColor(hsv))
            }
        }
    }
    accentCache.put(key, bestColor)
    return bestColor
}
