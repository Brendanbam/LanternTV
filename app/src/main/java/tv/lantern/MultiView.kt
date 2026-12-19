@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * Dual-screen Multi-View player for watching two live channels or games side-by-side
 * with one-tap audio focus switching and channel swapping.
 */
@Composable
fun Main.MultiViewOverlay(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val primary = p.current
    val fallbackSecond =
        remember(primary.id, channels) {
            channels.firstOrNull { it.live && it.id != primary.id && it.url.isNotBlank() }
                ?: primary
        }
    var secondChannel by remember { mutableStateOf(multiViewSecondChannel ?: fallbackSecond) }
    var audioOnRight by remember { mutableStateOf(false) }

    val secondPlayer = remember {
        ExoPlayer.Builder(ctx).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    LaunchedEffect(secondChannel.id, secondChannel.url) {
        multiViewSecondChannel = secondChannel
        if (secondChannel.url.isNotBlank()) {
            val item = MediaItem.Builder().setUri(secondChannel.url).apply {
                secondChannel.mime?.let { setMimeType(it) }
            }.build()
            secondPlayer.setMediaItem(item)
            secondPlayer.prepare()
            secondPlayer.playWhenReady = true
        }
    }

    LaunchedEffect(audioOnRight, p.player) {
        p.player?.volume = if (audioOnRight) 0f else 1f
        secondPlayer.volume = if (audioOnRight) 1f else 0f
    }

    DisposableEffect(Unit) {
        onDispose {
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
                            if (slot == "left") "Swap Left Channel" else "Swap Right Channel",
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
                            channels.filter {
                                it.live &&
                                    it.url.isNotBlank() &&
                                    (q.isBlank() || it.title.contains(q, true))
                            }.take(80)
                        }
                    androidx.compose.foundation.lazy.LazyColumn(
                        Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(list.size) { idx ->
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
        Column(
            Modifier.fillMaxSize().background(obsidian).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MicroBadge("MULTI-VIEW", accent = true)
                    T("Watch two live streams side by side", 15, false, textSecondary, lines = 1)
                }
                H {
                    B(if (audioOnRight) "Audio: Right" else "Audio: Left", true) {
                        audioOnRight = !audioOnRight
                    }
                    B("Exit Multi-View") { onClose() }
                }
            }
            Row(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MultiViewPane(
                    title = scrubbedChannel(primary).title,
                    player = p.player,
                    audioActive = !audioOnRight,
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
        }
    }
}

@Composable
private fun MultiViewPane(
    title: String,
    player: ExoPlayer?,
    audioActive: Boolean,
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
        Row(
            Modifier.align(Alignment.TopStart)
                .fillMaxWidth()
                .background(obsidian.copy(alpha = 0.72f))
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MicroBadge(if (audioActive) "🔊 AUDIO" else "MUTED", accent = audioActive)
                T(title, 15, true, cream, lines = 1)
            }
            H {
                Chip(if (audioActive) "Listening" else "Listen", audioActive) { onFocusAudio() }
                Chip("Swap") { onSwap() }
                Chip("Full") { onExpand() }
            }
        }
    }
}
