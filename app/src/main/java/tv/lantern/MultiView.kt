@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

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
    var secondError by remember(secondChannel.id) { mutableStateOf(false) }
    var secondRetryTick by remember { mutableIntStateOf(0) }

    val secondPlayer = remember {
        val load =
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 45_000, 2_000, 4_000)
                .build()
        ExoPlayer.Builder(ctx)
            .setLoadControl(load)
            .build()
            .apply {
                setAudioAttributes(AudioAttributes.DEFAULT, false)
                setHandleAudioBecomingNoisy(true)
                repeatMode = Player.REPEAT_MODE_ONE
            }
    }

    LaunchedEffect(inPipMode) {
        if (inPipMode) onClose()
    }

    DisposableEffect(secondPlayer) {
        val listener =
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    secondError = true
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) secondError = false
                }
            }
        secondPlayer.addListener(listener)
        onDispose { secondPlayer.removeListener(listener) }
    }

    LaunchedEffect(secondError) {
        if (secondError) {
            delay(3500)
            secondRetryTick++
        }
    }

    LaunchedEffect(secondChannel.id, secondChannel.url, secondRetryTick) {
        multiViewSecondChannel = secondChannel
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
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        secondPlayer.playWhenReady = false
                        secondPlayer.stop()
                    }
                    Lifecycle.Event.ON_START -> {
                        if (secondChannel.url.isNotBlank()) {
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
            p.player?.volume = 1f
            secondPlayer.release()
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
                                .filter {
                                    it.live &&
                                        it.url.isNotBlank() &&
                                        (q.isBlank() || it.title.contains(q, true))
                                }
                                .take(80)
                        }
                    LazyColumn(
                        Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(list.size, key = { idx -> list[idx].id }) { idx ->
                            val ch = list[idx]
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
                            errorText = if (secondError) "Reconnecting stream…" else null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onFocusAudio = { audioOnRight = true },
                            onSwap = { swapChannelFor = "right" },
                            onExpand = {
                                val chosen = secondChannel
                                onClose()
                                tune(chosen)
                            },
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
                            errorText = if (secondError) "Reconnecting stream…" else null,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            onFocusAudio = { audioOnRight = true },
                            onSwap = { swapChannelFor = "right" },
                            onExpand = {
                                val chosen = secondChannel
                                onClose()
                                tune(chosen)
                            },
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
    modifier: Modifier = Modifier,
    onFocusAudio: () -> Unit,
    onSwap: () -> Unit,
    onExpand: () -> Unit,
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
                update = { v -> if (v.player !== player) v.player = player },
                onRelease = { it.player = null },
            )
        }
        if (errorText != null) {
            Box(
                Modifier.align(Alignment.Center)
                    .clip(pill)
                    .background(obsidian.copy(alpha = 0.85f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                T(errorText, 13, true, amberHighlight)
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
