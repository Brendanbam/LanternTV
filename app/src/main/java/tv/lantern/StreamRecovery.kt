@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.dash.DashManifestStaleException
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import androidx.media3.exoplayer.source.BehindLiveWindowException
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.Loader
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Media3 [LoadErrorHandlingPolicy] tailored for LanternTV live and VOD playback.
 *
 * Fails fast (`C.TIME_UNSET`) on permanent HTTP errors (`400`, `401`, `403`, `404`, `410`),
 * [ParserException], and [BehindLiveWindowException], while retrying transient network,
 * HTTP (`408`, `429`, `500`, `502`, `503`, `504`), and HLS/DASH playlist/manifest glitches
 * using capped exponential backoff with deterministic jitter.
 */
class LanternLoadErrorHandlingPolicy(
    val isLive: Boolean,
) : DefaultLoadErrorHandlingPolicy() {

    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        if (isLive) LIVE_MIN_RETRY_COUNT else VOD_MIN_RETRY_COUNT

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val exception = loadErrorInfo.exception
        if (isPermanentError(exception)) {
            return C.TIME_UNSET
        }

        val errorCount = loadErrorInfo.errorCount.coerceAtLeast(1)
        // Return control to the session recovery manager after the retry budget.
        if (errorCount > getMinimumLoadableRetryCount(loadErrorInfo.mediaLoadData.dataType)) {
            return C.TIME_UNSET
        }
        val baseDelayMs = if (isLive) LIVE_BASE_DELAY_MS else VOD_BASE_DELAY_MS
        val maxDelayMs = if (isLive) LIVE_MAX_DELAY_MS else VOD_MAX_DELAY_MS
        val maxJitterMs = (baseDelayMs / 2L).coerceAtMost(MAX_JITTER_MS)
        val shift = (errorCount - 1).coerceIn(0, 6)
        val tierDelayMs = (baseDelayMs shl shift).coerceAtMost(maxDelayMs - maxJitterMs)

        val jitterRangeMs = (tierDelayMs / 5L).coerceIn(1L, maxJitterMs)
        val jitterMs = deterministicJitterMs(loadErrorInfo, errorCount, jitterRangeMs)
        return (tierDelayMs + jitterMs).coerceAtMost(maxDelayMs)
    }

    override fun isEligibleForFallback(exception: IOException): Boolean {
        val httpError = findCause<HttpDataSource.InvalidResponseCodeException>(exception)
        if (httpError != null && httpError.responseCode in TRANSIENT_HTTP_CODES) {
            return true
        }
        return super.isEligibleForFallback(exception)
    }

    private fun isPermanentError(exception: IOException): Boolean {
        if (DataSourceException.isCausedByPositionOutOfRange(exception)) return true
        for (cause in causeChain(exception)) {
            when (cause) {
                is ParserException,
                is BehindLiveWindowException,
                is FileNotFoundException,
                is HttpDataSource.CleartextNotPermittedException,
                is Loader.UnexpectedLoaderException -> return true

                is HttpDataSource.InvalidResponseCodeException -> {
                    val code = cause.responseCode
                    if (code in PERMANENT_HTTP_CODES) return true
                    if (code !in TRANSIENT_HTTP_CODES && code !in 500..599) return true
                }
            }
        }
        return false
    }

    private fun deterministicJitterMs(
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
        errorCount: Int,
        jitterRangeMs: Long,
    ): Long {
        if (jitterRangeMs <= 0L) return 0L
        val event = loadErrorInfo.loadEventInfo
        var seed = 31L * event.loadTaskId
        seed = 31L * seed + errorCount
        seed = 31L * seed + event.uri.toString().hashCode().toLong()
        seed = 31L * seed + loadErrorInfo.exception.javaClass.name.hashCode().toLong()
        val mixed = (seed xor (seed ushr 16)) * 0x45d9f3bL
        return (mixed and Long.MAX_VALUE) % (jitterRangeMs + 1L)
    }

    companion object {
        const val LIVE_MIN_RETRY_COUNT = 4
        const val VOD_MIN_RETRY_COUNT = 3

        private const val LIVE_BASE_DELAY_MS = 500L
        private const val LIVE_MAX_DELAY_MS = 4_000L
        private const val VOD_BASE_DELAY_MS = 750L
        private const val VOD_MAX_DELAY_MS = 5_000L
        private const val MAX_JITTER_MS = 250L

        private val PERMANENT_HTTP_CODES = setOf(400, 401, 403, 404, 410)
        private val TRANSIENT_HTTP_CODES = setOf(408, 429, 500, 502, 503, 504)
    }
}

sealed class RecoveryAction {
    data object SeekLiveEdge : RecoveryAction()

    data class SilentReconnect(
        val delayMs: Long,
        val attempt: Int,
        val maxAttempts: Int,
        val seekToLiveEdge: Boolean,
    ) : RecoveryAction()

    data object FailoverOrFail : RecoveryAction()
}

/**
 * Strictly bounded stream recovery state machine.
 *
 * Allows up to [maxLiveEdgeSnaps] silent live-edge snaps for [BehindLiveWindowException]
 * on live streams before counting toward the bounded [maxLiveRetries] / [maxVodRetries]
 * reconnect budget, and resets all counters after [healthyResetThresholdMs] of continuous
 * healthy playback.
 */
class StreamReconnectManager(
    val maxLiveRetries: Int = 3,
    val maxVodRetries: Int = 3,
    val maxLiveEdgeSnaps: Int = 2,
    val healthyResetThresholdMs: Long = 30_000L,
    private val backoffScheduleMs: List<Long> = listOf(750L, 1_800L, 4_000L),
) {
    var reconnectAttempts: Int = 0
        private set

    var liveEdgeSnapCount: Int = 0
        private set

    val isExhausted: Boolean
        get() = reconnectAttempts >= maxOf(maxLiveRetries, maxVodRetries)

    fun isBehindLiveWindowError(error: Throwable?): Boolean {
        if (error == null) return false
        for (cause in causeChain(error)) {
            if (cause is BehindLiveWindowException) return true
            if (cause is PlaybackException &&
                cause.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
            ) {
                return true
            }
            if (cause is ExoPlaybackException && cause.type == ExoPlaybackException.TYPE_SOURCE) {
                val source = runCatching { cause.sourceException }.getOrNull()
                if (source != null && isBehindLiveWindowError(source)) {
                    return true
                }
            }
        }
        return false
    }

    fun onError(error: Throwable?, isLive: Boolean): RecoveryAction {
        if (providerRefused(error)) return RecoveryAction.FailoverOrFail
        if (isLive && isBehindLiveWindowError(error) && liveEdgeSnapCount < maxLiveEdgeSnaps) {
            liveEdgeSnapCount++
            return RecoveryAction.SeekLiveEdge
        }

        val maxAttempts = (if (isLive) maxLiveRetries else maxVodRetries).coerceAtLeast(0)
        if (reconnectAttempts >= maxAttempts) {
            return RecoveryAction.FailoverOrFail
        }

        reconnectAttempts++
        val attempt = reconnectAttempts
        val baseDelayMs =
            backoffScheduleMs.getOrElse(attempt - 1) { backoffScheduleMs.lastOrNull() ?: 4_000L }
        val delayMs = baseDelayMs + deterministicReconnectJitterMs(attempt, baseDelayMs, isLive)

        return RecoveryAction.SilentReconnect(
            delayMs = delayMs,
            attempt = attempt,
            maxAttempts = maxAttempts,
            seekToLiveEdge = isLive,
        )
    }

    fun onHealthyPlayback(elapsedMs: Long) {
        if (elapsedMs >= healthyResetThresholdMs) {
            reconnectAttempts = 0
            liveEdgeSnapCount = 0
        }
    }

    fun reset() {
        reconnectAttempts = 0
        liveEdgeSnapCount = 0
    }

    private fun deterministicReconnectJitterMs(
        attempt: Int,
        baseDelayMs: Long,
        isLive: Boolean,
    ): Long {
        val maxJitterMs = (baseDelayMs / 10L).coerceAtLeast(0L)
        if (maxJitterMs == 0L) return 0L
        val seed = 31L * attempt + (if (isLive) 7L else 13L) + 17L * liveEdgeSnapCount
        val mixed = (seed xor (seed ushr 12)) * 0x45d9f3bL
        return (mixed and Long.MAX_VALUE) % (maxJitterMs + 1L)
    }
}

sealed class WatchdogAction {
    data object None : WatchdogAction()
    data object SoftLiveResync : WatchdogAction()
    data object TriggerReconnect : WatchdogAction()
}

/**
 * Detects both prolonged `STATE_BUFFERING` stalls (scaled by buffer plan level and live/VOD)
 * and frozen live playback (`STATE_READY && isPlaying` without position advancement).
 */
class PlaybackWatchdog(
    val liveFreezeThresholdMs: Long = 12_000L,
    val healthyResetThresholdMs: Long = 30_000L,
) {
    private var bufferingSinceMs: Long = C.TIME_UNSET
    private var frozenSinceMs: Long = C.TIME_UNSET
    private var lastObservedPositionMs: Long = Long.MIN_VALUE
    private var healthyAdvanceSinceMs: Long = C.TIME_UNSET

    var softResyncUsed: Boolean = false
        private set

    fun evaluate(
        nowMs: Long,
        playbackState: Int,
        playWhenReady: Boolean,
        isPlaying: Boolean,
        currentPositionMs: Long,
        isLive: Boolean,
        bufferLevel: Int,
    ): WatchdogAction {
        if (playbackState == Player.STATE_BUFFERING && playWhenReady) {
            clearReadyTracking()
            if (bufferingSinceMs == C.TIME_UNSET || nowMs < bufferingSinceMs) {
                bufferingSinceMs = nowMs
                return WatchdogAction.None
            }
            val elapsed = nowMs - bufferingSinceMs
            val threshold = bufferingThresholdMs(isLive, bufferLevel)
            if (elapsed >= threshold) {
                bufferingSinceMs = nowMs
                return emitLiveSoftOrReconnect(isLive)
            }
            return WatchdogAction.None
        }

        bufferingSinceMs = C.TIME_UNSET

        if (playbackState == Player.STATE_READY && isPlaying && isLive) {
            if (lastObservedPositionMs == Long.MIN_VALUE ||
                currentPositionMs != lastObservedPositionMs ||
                frozenSinceMs == C.TIME_UNSET ||
                nowMs < frozenSinceMs
            ) {
                lastObservedPositionMs = currentPositionMs
                frozenSinceMs = nowMs
                if (healthyAdvanceSinceMs == C.TIME_UNSET || nowMs < healthyAdvanceSinceMs) {
                    healthyAdvanceSinceMs = nowMs
                } else if (nowMs - healthyAdvanceSinceMs >= healthyResetThresholdMs) {
                    softResyncUsed = false
                }
                return WatchdogAction.None
            }

            if (nowMs - frozenSinceMs >= liveFreezeThresholdMs) {
                frozenSinceMs = nowMs
                healthyAdvanceSinceMs = C.TIME_UNSET
                return emitLiveSoftOrReconnect(isLive = true)
            }
            return WatchdogAction.None
        }

        clearReadyTracking()
        return WatchdogAction.None
    }

    fun reset() {
        bufferingSinceMs = C.TIME_UNSET
        clearReadyTracking()
        softResyncUsed = false
    }

    private fun clearReadyTracking() {
        frozenSinceMs = C.TIME_UNSET
        lastObservedPositionMs = Long.MIN_VALUE
        healthyAdvanceSinceMs = C.TIME_UNSET
    }

    private fun emitLiveSoftOrReconnect(isLive: Boolean): WatchdogAction =
        if (isLive && !softResyncUsed) {
            softResyncUsed = true
            WatchdogAction.SoftLiveResync
        } else {
            WatchdogAction.TriggerReconnect
        }

    companion object {
        fun bufferingThresholdMs(isLive: Boolean, bufferLevel: Int): Long =
            if (isLive) {
                when (bufferLevel.coerceAtLeast(0)) {
                    0 -> 12_000L
                    1 -> 16_000L
                    2 -> 22_000L
                    else -> 28_000L
                }
            } else {
                when (bufferLevel.coerceAtLeast(0)) {
                    0 -> 20_000L
                    1 -> 26_000L
                    2 -> 32_000L
                    else -> 40_000L
                }
            }
    }
}

private fun responseStatus(error: Throwable?): Int? =
    error?.let { findCause<HttpDataSource.InvalidResponseCodeException>(it)?.responseCode }

internal fun providerRefused(error: Throwable?): Boolean =
    responseStatus(error) in listOf(401, 403, 429)

internal fun playbackFailureMessage(error: Throwable?): String {
    val code = responseStatus(error)
    return when {
        code == 401 || code == 403 -> "Provider denied playback ($code). Check your account or connection limit."
        code == 429 -> "Provider is limiting requests (429). Wait a minute and retry."
        code != null -> "Stream unavailable (HTTP $code). Try again later."
        error == null || findCause<SocketTimeoutException>(error) != null -> "Playback timed out. Check Wi-Fi or retry."
        else -> "Can’t play this stream."
    }
}

private inline fun <reified T : Throwable> findCause(root: Throwable): T? =
    causeChain(root).filterIsInstance<T>().firstOrNull()

private fun causeChain(root: Throwable): List<Throwable> {
    val result = ArrayList<Throwable>(4)
    val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    var cur: Throwable? = root
    while (cur != null && seen.add(cur) && result.size < 16) {
        result.add(cur)
        cur = cur.cause
    }
    return result
}
