@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

internal const val MULTI_VIEW_MAX_RETRIES = 4
internal val MULTI_VIEW_RETRY_BACKOFF_MS = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L)
internal const val MULTI_VIEW_TARGET_BUFFER_BYTES = 20 * 1024 * 1024

/**
 * Capped exponential-backoff retry state machine for the secondary Multi-View player.
 */
internal class MultiViewRetryPolicy(
    val maxRetries: Int = MULTI_VIEW_MAX_RETRIES,
    val backoffMs: LongArray = MULTI_VIEW_RETRY_BACKOFF_MS,
) {
    var attempts by mutableIntStateOf(0)
        private set
    var inError by mutableStateOf(false)
        private set
    var exhausted by mutableStateOf(false)
        private set

    fun nextDelayMs(): Long? {
        if (attempts >= maxRetries) return null
        return backoffMs[attempts.coerceAtMost(backoffMs.lastIndex)]
    }

    fun onError(): Long? {
        inError = true
        val delayMs = nextDelayMs()
        if (delayMs == null) {
            exhausted = true
            return null
        }
        exhausted = false
        return delayMs
    }

    fun beginRetry(): Boolean {
        if (attempts >= maxRetries) {
            exhausted = true
            return false
        }
        attempts++
        inError = false
        exhausted = false
        return true
    }

    fun onReady() {
        attempts = 0
        inError = false
        exhausted = false
    }

    fun resetForManualRetry() {
        attempts = 0
        inError = false
        exhausted = false
    }
}

/**
 * Dual-screen Multi-View player for watching two live channels or games side-by-side
 * (or stacked on narrow screens) with one-tap audio focus switching and channel swapping.
 */
@Composable
fun Main.MultiViewOverlay(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val primary = p.current
    val fallbackSecond =
        remember(primary.id, channels) {
            channels.firstOrNull { it.live && it.id != primary.id && it.url.isNotBlank() }
                ?: primary
        }
    var secondChannel by remember { mutableStateOf(multiViewSecondChannel ?: fallbackSecond) }
    var audioOnRight by remember { mutableStateOf(false) }
    val lifecycleGuard = remember { PlayerLifecycleGuard() }
    val retryPolicy = remember(secondChannel.id, secondChannel.url) { MultiViewRetryPolicy() }
    var preparedToken by remember { mutableLongStateOf(0L) }
    var secondRetryTick by remember { mutableIntStateOf(0) }
    var surfaceEpoch by remember { mutableIntStateOf(0) }

    val secondPlayer = remember {
        val renderers = buildRenderersFactory(ctx)
        val load =
            buildLoadControl(
                resolveBufferProfile(
                    isLive = true,
                    plan = BufferPlan(),
                    lowRam = isLowRamTvDevice(ctx),
                    multiView = true,
                )
            )
        lifecycleGuard.registerPlayer(
            ExoPlayer.Builder(ctx, renderers)
                .setLoadControl(load)
                .build()
                .apply {
                    setAudioAttributes(AudioAttributes.DEFAULT, false)
                    setHandleAudioBecomingNoisy(true)
                    repeatMode = Player.REPEAT_MODE_ONE
                }
        )
    }

    LaunchedEffect(inPipMode) {
        if (inPipMode) onClose()
    }

    LaunchedEffect(
        retryPolicy,
        retryPolicy.inError,
        retryPolicy.attempts,
        secondChannel.id,
        secondChannel.url,
    ) {
        if (!retryPolicy.inError || retryPolicy.exhausted) return@LaunchedEffect
        val token = preparedToken
        if (!lifecycleGuard.isCurrent(token)) return@LaunchedEffect
        val delayMs = retryPolicy.nextDelayMs()
        if (delayMs == null) {
            retryPolicy.onError()
            return@LaunchedEffect
        }
        delay(delayMs)
        if (!lifecycleGuard.isCurrent(token)) return@LaunchedEffect
        if (retryPolicy.beginRetry()) {
            secondRetryTick++
        }
    }

    LaunchedEffect(secondChannel.id, secondChannel.url, secondRetryTick) {
        multiViewSecondChannel = secondChannel
        val token = lifecycleGuard.beginSession()
        preparedToken = token
        if (secondChannel.url.isNotBlank()) {
            val item =
                MediaItem.Builder()
                    .setUri(secondChannel.url)
                    .apply { secondChannel.mime?.let { setMimeType(it) } }
                    .build()
            secondPlayer.setMediaItem(item)
            secondPlayer.prepare()
            secondPlayer.playWhenReady = p.foreground
        }
    }

    LaunchedEffect(audioOnRight, p.player) {
        p.player?.volume = if (audioOnRight) 0f else 1f
        secondPlayer.volume = if (audioOnRight) 1f else 0f
    }

    DisposableEffect(lifecycleOwner, secondPlayer) {
        val listener =
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    if (!lifecycleGuard.isCurrent(preparedToken)) return
                    retryPolicy.onError()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (!lifecycleGuard.isCurrent(preparedToken)) return
                    if (playbackState == Player.STATE_READY) retryPolicy.onReady()
                }
            }
        secondPlayer.addListener(listener)

        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        lifecycleGuard.beginSession()
                        secondPlayer.playWhenReady = false
                        secondPlayer.stop()
                        secondPlayer.clearVideoSurface()
                        p.player?.volume = 1f
                    }
                    Lifecycle.Event.ON_START -> {
                        surfaceEpoch++
                        p.player?.volume = if (audioOnRight) 0f else 1f
                        secondPlayer.volume = if (audioOnRight) 1f else 0f
                        if (
                            secondChannel.url.isNotBlank() &&
                                secondPlayer.mediaItemCount > 0 &&
                                !retryPolicy.exhausted
                        ) {
                            preparedToken = lifecycleGuard.beginSession()
                            secondPlayer.prepare()
                            secondPlayer.playWhenReady = true
                        }
                    }
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            lifecycleGuard.beginSession()
            lifecycleGuard.safeRelease(secondPlayer, listener) {
                p.player?.volume = 1f
            }
        }
    }

    var swapChannelFor by remember { mutableStateOf<String?>(null) }
    swapChannelFor?.let { slot ->
        var q by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { swapChannelFor = null }) {
            GlassCard(
                Modifier.fillMaxWidth().padding(4.dp),
                shape = roundLg,
                backgroundColor = surfaceElevated,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = gap) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        T(
                            if (slot == "left") "Swap Channel 1" else "Swap Channel 2",
                            18,
                            true,
                            cream,
                        )
                        Chip("Close") { swapChannelFor = null }
                    }
                    CinemaSearchBar(
                        value = q,
                        onValueChange = { q = it },
                        placeholder = "Find a channel",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val list =
                        remember(channels, q) {
                            channels
                                .asSequence()
                                .filter {
                                    it.live &&
                                        it.url.isNotBlank() &&
                                        (q.isBlank() || it.title.contains(q, true))
                                }
                                .distinctBy { it.id }
                                .take(80)
                                .toList()
                        }
                    LazyColumn(
                        Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            list,
                            key = { ch -> ch.id },
                            contentType = { "multiViewSwapChannel" },
                        ) { ch ->
                            val sc = scrubbedChannel(ch)
                            Box(
                                Modifier.fillMaxWidth()
                                    .cinemaFocusable(
                                        shape = round,
                                        onClick = {
                                            if (slot == "left") p.start(ch)
                                            else secondChannel = ch
                                            swapChannelFor = null
                                        },
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Logo(ch.artworkUrl, 28)
                                    T(sc.title, 15, true, cream, Modifier.weight(1f), lines = 1)
                                    sc.badges.firstOrNull()?.let { MicroBadge(it, accent = true) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().background(obsidian).padding(14.dp)) {
            val sideBySide = maxWidth >= 720.dp
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MicroBadge("MULTI-VIEW", accent = true)
                        if (sideBySide) {
                            T("Watch two live streams side by side", 15, false, textSecondary, lines = 1)
                        }
                    }
                    H {
                        B(if (audioOnRight) "Audio: 2" else "Audio: 1", true) {
                            audioOnRight = !audioOnRight
                        }
                        B("Exit") { onClose() }
                    }
                }
                val secondErrorText =
                    when {
                        retryPolicy.exhausted -> "Stream unavailable"
                        retryPolicy.inError -> "Reconnecting stream…"
                        else -> null
                    }
                val secondOnRetry: (() -> Unit)? =
                    if (retryPolicy.exhausted) {
                        {
                            retryPolicy.resetForManualRetry()
                            secondRetryTick++
                        }
                    } else null
                if (sideBySide) {
                    Row(
                        Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MultiViewPane(
                            title = scrubbedChannel(primary).title,
                            player = p.player,
                            audioActive = !audioOnRight,
                            errorText = null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onFocusAudio = { audioOnRight = false },
                            onSwap = { swapChannelFor = "left" },
                            onExpand = {
                                onClose()
                                tune(primary)
                            },
                        )
                        MultiViewPane(
                            title = scrubbedChannel(secondChannel).title,
                            player = secondPlayer,
                            audioActive = audioOnRight,
                            errorText = secondErrorText,
                            surfaceEpoch = surfaceEpoch,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onFocusAudio = { audioOnRight = true },
                            onSwap = { swapChannelFor = "right" },
                            onExpand = {
                                val chosen = secondChannel
                                onClose()
                                tune(chosen)
                            },
                            onRetry = secondOnRetry,
                        )
                    }
                } else {
                    Column(
                        Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MultiViewPane(
                            title = scrubbedChannel(primary).title,
                            player = p.player,
                            audioActive = !audioOnRight,
                            errorText = null,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            onFocusAudio = { audioOnRight = false },
                            onSwap = { swapChannelFor = "left" },
                            onExpand = {
                                onClose()
                                tune(primary)
                            },
                        )
                        MultiViewPane(
                            title = scrubbedChannel(secondChannel).title,
                            player = secondPlayer,
                            audioActive = audioOnRight,
                            errorText = secondErrorText,
                            surfaceEpoch = surfaceEpoch,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            onFocusAudio = { audioOnRight = true },
                            onSwap = { swapChannelFor = "right" },
                            onExpand = {
                                val chosen = secondChannel
                                onClose()
                                tune(chosen)
                            },
                            onRetry = secondOnRetry,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiViewPane(
    title: String,
    player: ExoPlayer?,
    audioActive: Boolean,
    errorText: String?,
    surfaceEpoch: Int = 0,
    modifier: Modifier = Modifier,
    onFocusAudio: () -> Unit,
    onSwap: () -> Unit,
    onExpand: () -> Unit,
    onRetry: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .clip(shape)
            .background(Color.Black)
            .border(
                if (audioActive) 2.dp else 1.dp,
                if (audioActive) amber else glassBorder,
                shape,
            )
    ) {
        if (player != null) {
            AndroidView(
                factory = { c ->
                    PlayerView(c).apply {
                        useController = false
                        isFocusable = false
                        isFocusableInTouchMode = false
                    }
                },
                modifier = Modifier.matchParentSize(),
                update = { v ->
                    if (v.player !== player || v.tag != surfaceEpoch) {
                        v.player = null
                        v.player = player
                        v.tag = surfaceEpoch
                    }
                },
                onRelease = {
                    it.player = null
                    it.tag = null
                },
            )
        }
        if (errorText != null) {
            Column(
                Modifier.align(Alignment.Center)
                    .clip(if (onRetry != null) roundLg else pill)
                    .background(obsidian.copy(alpha = 0.88f))
                    .border(1.dp, glassBorder, if (onRetry != null) roundLg else pill)
                    .padding(horizontal = 16.dp, vertical = if (onRetry != null) 12.dp else 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                T(errorText, 13, true, amberHighlight)
                if (onRetry != null) {
                    Chip("Retry", selected = true, accent = true) { onRetry() }
                }
            }
        }
        Row(
            Modifier.align(Alignment.TopStart)
                .fillMaxWidth()
                .background(obsidian.copy(alpha = 0.72f))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MicroBadge(if (audioActive) "🔊" else "🔇", accent = audioActive)
                T(title, 14, true, cream, Modifier.weight(1f), lines = 1)
            }
            H {
                Chip(if (audioActive) "Audio" else "Listen", audioActive) { onFocusAudio() }
                Chip("Swap") { onSwap() }
                Chip("Full") { onExpand() }
            }
        }
    }
}
