@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.ui.PlayerView

private const val MB = 1024 * 1024

/**
 * Resolved Media3 buffer and memory-cap profile for a playback session.
 */
data class BufferProfile(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val backBufferDurationMs: Int,
    val targetBufferBytes: Int,
    val prioritizeTimeOverSizeThresholds: Boolean,
)

/**
 * Resolves a Media3 [BufferProfile] tuned for Live TV fast zapping, VOD instant seek-back,
 * or Multi-View secondary tiles while enforcing RAM limits on low-memory TV devices.
 */
fun resolveBufferProfile(
    isLive: Boolean,
    plan: BufferPlan,
    lowRam: Boolean,
    multiView: Boolean = false,
): BufferProfile {
    if (multiView) {
        return BufferProfile(
            minBufferMs = 12_000,
            maxBufferMs = 30_000,
            bufferForPlaybackMs = 1_500,
            bufferForPlaybackAfterRebufferMs = 3_000,
            backBufferDurationMs = 0,
            targetBufferBytes = (if (lowRam) 16 else 20) * MB,
            prioritizeTimeOverSizeThresholds = false,
        )
    }

    val level = plan.level.coerceIn(0, 3)

    if (isLive) {
        return when (level) {
            0 -> BufferProfile(
                minBufferMs = 10_000,
                maxBufferMs = 25_000,
                bufferForPlaybackMs = 650,
                bufferForPlaybackAfterRebufferMs = 2_000,
                backBufferDurationMs = 0,
                targetBufferBytes = (if (lowRam) 20 else 32) * MB,
                prioritizeTimeOverSizeThresholds = false,
            )
            1 -> BufferProfile(
                minBufferMs = 22_000,
                maxBufferMs = 45_000,
                bufferForPlaybackMs = 2_000,
                bufferForPlaybackAfterRebufferMs = 5_000,
                backBufferDurationMs = 0,
                targetBufferBytes = (if (lowRam) 24 else 40) * MB,
                prioritizeTimeOverSizeThresholds = false,
            )
            2 -> BufferProfile(
                minBufferMs = 35_000,
                maxBufferMs = 70_000,
                bufferForPlaybackMs = 4_000,
                bufferForPlaybackAfterRebufferMs = 9_000,
                backBufferDurationMs = 0,
                targetBufferBytes = (if (lowRam) 28 else 48) * MB,
                prioritizeTimeOverSizeThresholds = false,
            )
            else -> BufferProfile(
                minBufferMs = 50_000,
                maxBufferMs = 100_000,
                bufferForPlaybackMs = 6_000,
                bufferForPlaybackAfterRebufferMs = 12_000,
                backBufferDurationMs = 0,
                targetBufferBytes = (if (lowRam) 32 else 64) * MB,
                prioritizeTimeOverSizeThresholds = false,
            )
        }
    }

    return when (level) {
        0 -> BufferProfile(
            minBufferMs = 20_000,
            maxBufferMs = 50_000,
            bufferForPlaybackMs = 1_500,
            bufferForPlaybackAfterRebufferMs = 3_500,
            backBufferDurationMs = 15_000,
            targetBufferBytes = (if (lowRam) 32 else 48) * MB,
            prioritizeTimeOverSizeThresholds = false,
        )
        1 -> BufferProfile(
            minBufferMs = 30_000,
            maxBufferMs = 65_000,
            bufferForPlaybackMs = 2_500,
            bufferForPlaybackAfterRebufferMs = 6_000,
            backBufferDurationMs = 15_000,
            targetBufferBytes = (if (lowRam) 32 else 56) * MB,
            prioritizeTimeOverSizeThresholds = false,
        )
        2 -> BufferProfile(
            minBufferMs = 45_000,
            maxBufferMs = 90_000,
            bufferForPlaybackMs = 4_000,
            bufferForPlaybackAfterRebufferMs = 9_000,
            backBufferDurationMs = 15_000,
            targetBufferBytes = (if (lowRam) 36 else 64) * MB,
            prioritizeTimeOverSizeThresholds = false,
        )
        else -> BufferProfile(
            minBufferMs = 60_000,
            maxBufferMs = 120_000,
            bufferForPlaybackMs = 5_500,
            bufferForPlaybackAfterRebufferMs = 12_000,
            backBufferDurationMs = 15_000,
            targetBufferBytes = (if (lowRam) 40 else 80) * MB,
            prioritizeTimeOverSizeThresholds = false,
        )
    }
}

/**
 * Builds a [DefaultLoadControl] strictly enforcing the buffer durations, back-buffer retention,
 * and RAM byte cap from [profile].
 */
fun buildLoadControl(profile: BufferProfile): DefaultLoadControl =
    DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            profile.minBufferMs,
            profile.maxBufferMs,
            profile.bufferForPlaybackMs,
            profile.bufferForPlaybackAfterRebufferMs,
        )
        .setTargetBufferBytes(profile.targetBufferBytes)
        .setBackBuffer(profile.backBufferDurationMs, false)
        .setPrioritizeTimeOverSizeThresholds(profile.prioritizeTimeOverSizeThresholds)
        .build()

/**
 * Builds a [DefaultRenderersFactory] with automatic software/fallback decoder recovery enabled
 * and extension renderers preferred when available.
 */
fun buildRenderersFactory(ctx: Context): DefaultRenderersFactory =
    DefaultRenderersFactory(ctx)
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

/**
 * Safely detects memory-constrained Android TV / Fire TV / Google TV devices.
 */
fun isLowRamTvDevice(ctx: Context): Boolean {
    val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
    return runCatching { am.isLowRamDevice || am.memoryClass <= 192 }.getOrDefault(false)
}

/**
 * Inflates the hardware-accelerated `SurfaceView`-backed [PlayerView] from
 * [R.layout.lantern_player_view] (preserving `exo_subtitles`), with a safe programmatic fallback.
 */
fun createSurfacePlayerView(ctx: Context): PlayerView =
    runCatching {
        LayoutInflater.from(ctx).inflate(R.layout.lantern_player_view, null, false) as PlayerView
    }.getOrElse {
        PlayerView(ctx).apply {
            useController = false
            isFocusable = false
            isFocusableInTouchMode = false
            setShutterBackgroundColor(Color.TRANSPARENT)
        }
    }
