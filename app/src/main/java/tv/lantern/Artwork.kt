package tv.lantern

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object ArtworkCache {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.IO.limitedParallelism(3)
    private val images =
        object :
            LruCache<String, Bitmap>(
                (Runtime.getRuntime().maxMemory() / 5L)
                    .coerceIn(24L * 1024L * 1024L, 96L * 1024L * 1024L)
                    .toInt()
            ) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                if (value.isRecycled) 1 else value.allocationByteCount.coerceAtLeast(1)
        }
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()
    private val unavailable = LruCache<String, Long>(512)
    private val matches = LruCache<ArtworkQuery, ArtworkMatch>(512)
    private val lookupFailures = LruCache<ArtworkQuery, Long>(512)
    private val lookup = ArtworkLookup()
    private val lookupLock = kotlinx.coroutines.sync.Mutex()
    private var nextLookup = 0L

    private val diskLock = Any()
    @Volatile private var diskCacheDir: File? = null
    @Volatile private var estimatedDiskBytes: Long = -1L
    internal var diskCacheMaxBytes: Long = 120L * 1024L * 1024L
    internal var networkBytesFetcher: ((String) -> ByteArray?)? = null

    fun init(context: Context) {
        val appCtx = context.applicationContext ?: context
        val dir = File(appCtx.cacheDir, "artwork_v2")
        if (diskCacheDir?.absolutePath != dir.absolutePath) {
            synchronized(diskLock) {
                if (diskCacheDir?.absolutePath != dir.absolutePath) {
                    diskCacheDir = dir
                    estimatedDiskBytes = -1L
                }
            }
        }
    }

    internal fun clearMemoryCache() {
        images.evictAll()
        unavailable.evictAll()
    }

    private fun cacheKey(url: String, maxDim: Int) = "$maxDim|$url"

    fun peek(url: String?, maxDim: Int = 360): Bitmap? {
        if (url.isNullOrBlank()) return null
        val key = cacheKey(url, maxDim)
        val bmp = images.get(key) ?: return null
        if (bmp.isRecycled) {
            images.remove(key)
            return null
        }
        return bmp
    }

    /**
     * Exact-bounds team logo lookup backed by RAM cache, capped strictly to 48..128 px
     * (targeting 40.dp logo slots across MDPI–XXXHDPI without oversized decodes).
     */
    fun peekTeamLogo(url: String?, sizePx: Int = 120): Bitmap? =
        peek(url, sizePx.coerceIn(48, 128))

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

    fun prefetch(items: List<Item>, maxDim: Int = 360, scope: CoroutineScope) {
        if (items.isEmpty()) return
        val urls =
            items
                .asSequence()
                .mapNotNull { it.artworkUrl?.takeIf(::isWebAddress) }
                .distinct()
                .filter { url ->
                    val key = cacheKey(url, maxDim)
                    val cached = images.get(key)
                    (cached == null || cached.isRecycled) && !inFlight.containsKey(key)
                }
                .toList()
        for (url in urls) {
            scope.launch(dispatcher) { load(url, maxDim) }
        }
    }

    suspend fun loadTeamLogo(url: String?, sizePx: Int = 120): Bitmap? {
        if (url.isNullOrBlank()) return null
        return load(url, sizePx.coerceIn(48, 128))
    }

    suspend fun load(url: String, maxDim: Int = 360): Bitmap? {
        if (!isWebAddress(url)) return null
        val key = cacheKey(url, maxDim)
        images.get(key)?.let { if (!it.isRecycled) return it else images.remove(key) }
        val fresh = CompletableDeferred<Bitmap?>()
        val existing = inFlight.putIfAbsent(key, fresh)
        if (existing != null) return existing.await()?.takeIf { !it.isRecycled }
        return try {
            val image =
                withContext(dispatcher) {
                    images.get(key)?.let {
                        if (!it.isRecycled) return@withContext it else images.remove(key)
                    }
                    val diskKey = hash(key)
                    readFromDisk(diskKey, maxDim)?.takeIf { !it.isRecycled }?.let { diskBmp ->
                        images.put(key, diskBmp)
                        return@withContext diskBmp
                    }
                    if ((unavailable.get(url) ?: 0L) > SystemClock.elapsedRealtime()) {
                        return@withContext null
                    }
                    val fetched =
                        runCatching {
                                // A configured client can deliberately reject a dead URL or host.
                                val fetch = networkBytesFetcher ?: ::fetchHttpBytes
                                val bytes = fetch(url)
                                val bmp = bytes?.let { decodeSampledBitmap(it, maxDim) }?.takeIf { !it.isRecycled }
                                if (bmp != null) writeToDisk(diskKey, bmp)
                                bmp
                            }
                            .getOrNull()
                    if (fetched != null && !fetched.isRecycled) {
                        images.put(key, fetched)
                    } else {
                        unavailable.put(url, SystemClock.elapsedRealtime() + 90_000L)
                    }
                    fetched?.takeIf { !it.isRecycled }
                }
            fresh.complete(image)
            image
        } finally {
            if (!fresh.isCompleted) fresh.complete(null)
            inFlight.remove(key, fresh)
        }
    }

    private fun fetchHttpBytes(url: String): ByteArray? {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 2500
        connection.readTimeout = 3500
        return try {
            if (connection.responseCode != 200) return null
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
        } finally {
            connection.disconnect()
        }
    }

    internal fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
        if (bytes.isEmpty() || maxDim <= 0) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return null

        var sample = 1
        val longest = maxOf(srcW, srcH)
        while (longest / (sample * 2) >= maxDim) {
            sample *= 2
        }

        val decodeOpts =
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
        return normalizeBitmap(decoded, maxDim, bounds.outMimeType)
    }

    private fun normalizeBitmap(
        decoded: Bitmap,
        maxDim: Int,
        mimeType: String? = null,
    ): Bitmap {
        if (decoded.isRecycled) return decoded
        val dw = decoded.width
        val dh = decoded.height
        if (dw <= 0 || dh <= 0) return decoded
        val maxCurrent = maxOf(dw, dh)
        val needsScale = maxCurrent > maxDim
        val opaque = mimeType == "image/jpeg" || !decoded.hasAlpha()
        val needs565 = opaque && decoded.config != Bitmap.Config.RGB_565
        if (!needsScale && !needs565) return decoded

        val targetW: Int
        val targetH: Int
        if (needsScale) {
            val scale = maxDim.toFloat() / maxCurrent.toFloat()
            targetW = (dw * scale).roundToInt().coerceAtLeast(1)
            targetH = (dh * scale).roundToInt().coerceAtLeast(1)
        } else {
            targetW = dw
            targetH = dh
        }
        val targetConfig = if (opaque) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        val result = Bitmap.createBitmap(targetW, targetH, targetConfig)
        val canvas = Canvas(result)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(decoded, null, Rect(0, 0, targetW, targetH), paint)
        if (result !== decoded) decoded.recycle()
        return result
    }

    private fun readFromDisk(diskKey: String, maxDim: Int): Bitmap? {
        val dir = diskCacheDir ?: return null
        val file = File(dir, diskKey)
        if (!file.isFile || file.length() <= 0L) return null
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull()
        if (bmp == null) {
            file.delete()
            return null
        }
        file.setLastModified(System.currentTimeMillis())
        return normalizeBitmap(bmp, maxDim, opts.outMimeType)
    }

    private fun writeToDisk(diskKey: String, bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        val dir = diskCacheDir ?: return
        if (!dir.exists() && !dir.mkdirs()) return
        val target = File(dir, diskKey)
        val temp = File(dir, "$diskKey.tmp.${Thread.currentThread().id}.${System.nanoTime()}")
        val hasAlpha = bitmap.hasAlpha()
        val format = if (hasAlpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val quality = if (hasAlpha) 100 else 88
        val ok =
            runCatching {
                    FileOutputStream(temp).use { out -> bitmap.compress(format, quality, out) }
                }
                .getOrDefault(false)
        if (!ok || !temp.isFile || temp.length() <= 0L) {
            temp.delete()
            return
        }
        if (!temp.renameTo(target)) {
            target.delete()
            if (!temp.renameTo(target)) {
                temp.delete()
                return
            }
        }
        target.setLastModified(System.currentTimeMillis())
        maybeTrimDiskCache(dir, target.length())
    }

    private fun maybeTrimDiskCache(dir: File, addedBytes: Long) {
        synchronized(diskLock) {
            val maxBytes = diskCacheMaxBytes
            if (estimatedDiskBytes < 0L) {
                val files = dir.listFiles() ?: return
                var sum = 0L
                for (f in files) {
                    if (f.name.contains(".tmp.")) {
                        f.delete()
                    } else if (f.isFile) {
                        sum += f.length()
                    }
                }
                estimatedDiskBytes = sum
            } else {
                estimatedDiskBytes += addedBytes
            }
            if (estimatedDiskBytes <= maxBytes) return
            val files = dir.listFiles()?.filter { it.isFile && !it.name.contains(".tmp.") } ?: return
            var total = files.sumOf { it.length() }
            if (total > maxBytes) {
                val targetBytes = (maxBytes * 9L) / 10L
                val sorted = files.sortedBy { it.lastModified() }
                for (f in sorted) {
                    if (total <= targetBytes) break
                    val len = f.length()
                    if (f.delete()) total -= len
                }
            }
            estimatedDiskBytes = total
        }
    }
}

private data class ArtworkFrame(val bitmap: Bitmap? = null, val match: ArtworkMatch? = null)

@Composable
private fun artworkFrame(m: Item, maxDim: Int): ArtworkFrame {
    val context = LocalContext.current
    SideEffect { ArtworkCache.init(context.applicationContext ?: context) }
    val url = m.artworkUrl
    val query = remember(m.id, m.title, m.show, m.year) { m.artworkQuery() }
    val initial =
        remember(url, query, maxDim) {
            val cached = ArtworkCache.peek(url, maxDim)?.takeIf { !it.isRecycled }
            if (cached != null) ArtworkFrame(cached)
            else {
                val mCached = ArtworkCache.peekMatch(query)
                val bCached = ArtworkCache.peek(mCached?.imageUrl, maxDim)?.takeIf { !it.isRecycled }
                if (bCached != null) ArtworkFrame(bCached, mCached) else ArtworkFrame()
            }
        }
    return key(url, query, maxDim) {
        produceState(initial, url, query, maxDim) {
                val currentBmp = value.bitmap
                if (currentBmp != null && !currentBmp.isRecycled) return@produceState
                val provider = url?.let { ArtworkCache.load(it, maxDim) }?.takeIf { !it.isRecycled }
                if (provider != null) {
                    value = ArtworkFrame(provider)
                } else if (query != null) {
                    val match = ArtworkCache.find(query)
                    val found = match?.let { ArtworkCache.load(it.imageUrl, maxDim) }?.takeIf { !it.isRecycled }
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
    bitmap != null && !bitmap.isRecycled && bitmap.width > 0 && bitmap.height > bitmap.width * 1.1f

@Composable
fun artworkBitmap(m: Item, maxDim: Int = 960): Bitmap? = artworkFrame(m, maxDim).bitmap

/**
 * Synchronous exact-bounds team logo cache peek, strictly capped at [48, 128] px.
 */
fun peekTeamLogo(url: String?, sizePx: Int = 120): Bitmap? =
    ArtworkCache.peekTeamLogo(url, sizePx)

/**
 * Suspending exact-bounds team logo loader backed by memory + disk [ArtworkCache],
 * strictly capped at [48, 128] px (targeting 40.dp badge bounds).
 */
suspend fun loadTeamLogo(url: String?, sizePx: Int = 120): Bitmap? =
    ArtworkCache.loadTeamLogo(url, sizePx)

@Composable
fun Art(
    m: Item,
    mod: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    maxDim: Int = 960,
) {
    val frame = artworkFrame(m, maxDim)
    val bitmap = frame.bitmap?.takeIf { !it.isRecycled }
    val imageAlpha by
        animateFloatAsState(
            targetValue = if (bitmap != null) 1f else 0f,
            animationSpec = tween(durationMillis = 180),
            label = "ArtFade",
        )
    if ((m.local || m.live) && m.art != 0 && (bitmap == null || imageAlpha < 1f)) {
        Image(painterResource(m.art), null, mod, alignment, ContentScale.Crop)
    }
    if (bitmap != null) {
        val imageBitmap = remember(bitmap) { if (bitmap.isRecycled) null else bitmap.asImageBitmap() }
        if (imageBitmap != null) {
            Image(
                imageBitmap,
                null,
                mod.graphicsLayer { alpha = imageAlpha },
                alignment,
                ContentScale.Crop,
            )
        }
    }
}

@Composable
fun LibraryArtwork(m: Item, ratio: Float, cleanTitle: String = "") {
    val safeRatio = if (ratio.isFinite() && ratio > 0f) ratio else 2f / 3f
    val frame = artworkFrame(m, 360)
    val bitmap = frame.bitmap?.takeIf { !it.isRecycled }
    val imageAlpha by
        animateFloatAsState(
            targetValue = if (bitmap != null) 1f else 0f,
            animationSpec = tween(durationMillis = 180),
            label = "PosterFade",
        )
    Box(
        Modifier.fillMaxWidth()
            .aspectRatio(safeRatio)
            .clip(round)
            .border(0.75.dp, glassBorder, round)
    ) {
        if (bitmap == null || imageAlpha < 1f) {
            if ((m.local || m.live) && m.art != 0) {
                Image(
                    painterResource(m.art),
                    null,
                    Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                val fallback =
                    remember(m.id, cleanTitle, m.title, m.show) {
                        buildFallbackVodVisual(m, cleanTitle)
                    }
                val label =
                    cleanTitle.ifBlank {
                        cleanVodTitle(m.displayShow.ifBlank { m.displayTitle }, m.releaseYear).title
                    }.ifBlank { m.displayShow.ifBlank { m.displayTitle } }
                Box(
                    Modifier.matchParentSize()
                        .background(Brush.linearGradient(fallback.gradientColors))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    fallback.accentColor.copy(alpha = 0.14f),
                                    Color.Transparent,
                                    Color(0x0AFFFFFF),
                                )
                            )
                        )
                        .padding(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().align(Alignment.TopStart),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.clip(RoundedCornerShape(6.dp))
                                .background(fallback.accentColor.copy(alpha = 0.22f))
                                .border(0.75.dp, fallback.accentColor.copy(alpha = 0.50f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            T(fallback.monogram, 11, true, fallback.accentColor, lines = 1)
                        }
                        if (fallback.badge.isNotBlank()) {
                            Box(
                                Modifier.clip(RoundedCornerShape(6.dp))
                                    .background(obsidian.copy(alpha = 0.65f))
                                    .border(0.5.dp, glassBorder, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                T(fallback.badge, 10, true, cream.copy(alpha = 0.90f), lines = 1)
                            }
                        }
                    }
                    T(
                        label,
                        15,
                        true,
                        cream.copy(alpha = 0.94f),
                        Modifier.align(Alignment.Center).padding(horizontal = 2.dp),
                        lines = 3,
                    )
                    if (fallback.genreTag.isNotBlank()) {
                        T(
                            fallback.genreTag.uppercase(),
                            10,
                            true,
                            fallback.accentColor.copy(alpha = 0.88f),
                            Modifier.align(Alignment.BottomStart),
                            lines = 1,
                        )
                    }
                }
            }
        }
        if (bitmap != null) {
            val imageBitmap = remember(bitmap) { if (bitmap.isRecycled) null else bitmap.asImageBitmap() }
            if (imageBitmap != null) {
                Image(
                    imageBitmap,
                    null,
                    Modifier.matchParentSize().graphicsLayer { alpha = imageAlpha },
                    contentScale = ContentScale.Crop,
                )
            }
        }
        frame.match?.let { ArtworkCredit(it, Modifier.align(Alignment.BottomStart).padding(6.dp)) }
    }
}

private val accentCache = LruCache<Int, Pair<WeakReference<Bitmap>, Color>>(64)

fun extractDominantAccent(bitmap: Bitmap?): Color {
    if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return amber
    if (android.os.Build.VERSION.SDK_INT >= 26 && bitmap.config == Bitmap.Config.HARDWARE) return amber
    val key = System.identityHashCode(bitmap)
    accentCache.get(key)?.let { (ref, color) ->
        if (ref.get() === bitmap) return color
    }
    val w = bitmap.width
    val h = bitmap.height
    var bestScore = -1f
    var bestColor = amber
    val hsv = FloatArray(3)
    val steps = 10
    val ok =
        runCatching {
                for (iy in 1 until steps) {
                    val y = (h * iy) / steps
                    for (ix in 1 until steps) {
                        if (bitmap.isRecycled) return amber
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
            }
            .isSuccess
    if (!ok) return amber
    accentCache.put(key, WeakReference(bitmap) to bestColor)
    return bestColor
}
