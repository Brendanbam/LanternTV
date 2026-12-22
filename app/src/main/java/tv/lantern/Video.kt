@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.*
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.delay

@Composable
private fun OsdPill(
    label: String,
    accent: Boolean = false,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg =
        when {
            accent -> amber
            selected -> Color(0x36FFB442)
            else -> Color(0xBF141B29)
        }
    val fg =
        when {
            accent -> obsidian
            selected -> amberHighlight
            else -> cream
        }
    Box(
        modifier
            .defaultMinSize(minHeight = 44.dp)
            .then(
                if (accent) {
                    Modifier.shadow(12.dp, pill, ambientColor = amber, spotColor = amber)
                } else Modifier
            )
            .cinemaFocusable(
                shape = pill,
                selected = selected || accent,
                showIdleBorder = !accent,
                backgroundColor = bg,
                onClick = onClick,
            )
            .padding(
                horizontal = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600) 13.dp else 18.dp,
                vertical = 9.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        T(label, 14, true, fg, lines = 1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmberGlowSeekbar(
    positionMs: Long,
    lengthMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var drag by remember(lengthMs) { mutableStateOf<Float?>(null) }
    val safeLength = lengthMs.toFloat().coerceAtLeast(1f)
    val currentVal = drag ?: positionMs.toFloat().coerceIn(0f, safeLength)
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stamp(drag?.toLong() ?: positionMs),
            color = cream,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
        Slider(
            value = currentVal,
            onValueChange = { drag = it },
            modifier = Modifier.weight(1f),
            valueRange = 0f..safeLength,
            onValueChangeFinished = {
                drag?.let { onSeek(it.toLong()) }
                drag = null
            },
            thumb = {
                Box(
                    Modifier.size(18.dp)
                        .shadow(12.dp, CircleShape, ambientColor = amber, spotColor = amber)
                        .clip(CircleShape)
                        .background(amberHighlight)
                        .border(2.dp, Color.White, CircleShape)
                )
            },
            track = { state ->
                val span = (state.valueRange.endInclusive - state.valueRange.start).coerceAtLeast(1f)
                val fraction = ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f)
                Box(
                    Modifier.fillMaxWidth().height(16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        Modifier.fillMaxWidth()
                            .height(6.dp)
                            .clip(pill)
                            .background(Color(0x30FFFFFF))
                    )
                    if (fraction > 0f) {
                        Box(
                            Modifier.fillMaxWidth(fraction)
                                .height(10.dp)
                                .clip(pill)
                                .background(amber.copy(alpha = 0.28f))
                        )
                        Box(
                            Modifier.fillMaxWidth(fraction)
                                .height(6.dp)
                                .clip(pill)
                                .background(Brush.horizontalGradient(listOf(amber, amberHighlight)))
                        )
                    }
                }
            },
        )
        Text(
            text = stamp(lengthMs),
            color = textSecondary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

@Composable
fun Main.Video(expanded: Boolean) {
    val m = p.current
    val local = p.destination == ""
    var pendingZapSteps by remember { mutableIntStateOf(0) }
    LaunchedEffect(m.id) { pendingZapSteps = 0 }
    fun zapBy(delta: Int) {
        if (m.live && local && channels.isNotEmpty()) {
            pendingZapSteps += delta
            val steps = pendingZapSteps
            p.lifecycleGuard.scheduleZap(p.scope) {
                pendingZapSteps = 0
                val currentCh = p.current
                if (currentCh.live && p.destination.isEmpty() && channels.isNotEmpty()) {
                    val idx = channels.indexOfFirst { it.id == currentCh.id }
                    val nextIdx = Math.floorMod((if (idx >= 0) idx else 0) + steps, channels.size)
                    tune(channels[nextIdx])
                }
            }
        }
    }
    var controls by remember(expanded, m) { mutableStateOf(true) }
    val audioPlayer = p.player
    var mutedAudio by remember(audioPlayer) { mutableStateOf(audioPlayer?.volume == 0f) }
    val compactControls = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 700 ||
        androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f
    fun lastChannel() {
        val previous = channels.firstOrNull { it.id == p.text("previous") }
        if (previous == null) p.notice = "Choose a second channel first."
        else if (expanded) tune(previous) else p.start(previous)
    }
    var more by remember(m.id) { mutableStateOf(false) }
    if (more) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { more = false }) {
            GlassCard(Modifier.fillMaxWidth(), shape = roundLg, backgroundColor = surfaceElevated) {
                Column(Modifier.padding(18.dp).verticalScroll(rememberScrollState()), verticalArrangement = gap) {
                    T("Playback options", 22, true)
                    val info = listOfNotNull(p.detectedQuality.takeIf { it.isNotBlank() },
                        p.detectedFps.takeIf { it > 0 }?.let { "${it}fps" },
                        "HDR".takeIf { p.detectedHdr }, "5.1".takeIf { p.detectedAudioChannels >= 6 })
                    if (info.isNotEmpty()) T(info.joinToString("  ·  "), 15, false, textSecondary)
                    if (compactControls) {
                        Setting("Captions") { more = false; sheet = "Captions" }
                        Setting(if (mutedAudio) "Unmute" else "Mute") {
                            mutedAudio = !mutedAudio
                            audioPlayer?.volume = if (mutedAudio) 0f else 1f
                        }
                        if (m.live) {
                            Setting("Last channel") { more = false; lastChannel() }
                            if (expanded) Setting("Game stats") { more = false; statsOpen = !statsOpen }
                            Setting("Favorite", checked = p.flag("star" + m.id)) {
                                p.save("star" + m.id, !p.flag("star" + m.id))
                            }
                        }
                    }
                    val aspect = p.text("aspectMode", "Fit")
                    Setting("Picture size", aspect) {
                        p.save("aspectMode", when (aspect) { "Fit" -> "Fill"; "Fill" -> "Zoom"; else -> "Fit" })
                    }
                    Setting("Audio track") { more = false; sheet = "Audio" }
                    if (m.live) Setting("Multi-View") { more = false; multiViewOpen = true }
                    Setting("Picture-in-picture") { more = false; enterPip() }
                    B("Done", true) { more = false }
                }
            }
        }
    }
    var guide by remember { mutableStateOf(false) }
    if (guide) TvGuideGrid(channels) { guide = false }
    var surf by remember(m.id) { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(surf) { surf = false }
    val ex = p.player
    val keep = localKeep()
    DisposableEffect(keep, p.playing, p.failed) {
        keep.keepScreenOn = p.playing && !p.failed
        onDispose { keep.keepScreenOn = false }
    }
    LaunchedEffect(controls, p.playing, sheet, guide, surf, more, m.id) {
        if (controls && p.playing && expanded && sheet == "" && !guide && !surf && !more) {
            delay(8000)
            controls = false
        }
    }
    Box(
        Modifier.fillMaxSize()
            .then(if (!expanded) Modifier.clip(round) else Modifier)
            .background(Color.Black)
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        p.toggle()
                        controls = true
                        true
                    }
                    android.view.KeyEvent.KEYCODE_CHANNEL_UP -> {
                        if (m.live) zapBy(1)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                        if (m.live) zapBy(-1)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_UP -> {
                        if (expanded && !controls && !surf) {
                            if (m.live) surf = true else controls = true
                            true
                        } else false
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                    android.view.KeyEvent.KEYCODE_ENTER,
                    android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (expanded && !controls && !surf) {
                            controls = true
                            true
                        } else false
                    }
                    else -> false
                }
            }
    ) {
        if (!local || ex == null || p.status != "") Art(m, Modifier.matchParentSize())
        if (ex != null && !multiViewOpen) {
            val size = p.text("size", "Large")
            val aspectMode = p.text("aspectMode", "Fit")
            AndroidView(
                factory = { c -> createSurfacePlayerView(c) },
                modifier = Modifier.matchParentSize(),
                update = { v ->
                    if (v.player !== ex) v.player = ex
                    val nextResizeMode =
                        when (aspectMode) {
                            "Fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            "Zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    if (v.resizeMode != nextResizeMode) v.resizeMode = nextResizeMode
                    val captionKey = Triple(size, expanded, controls || !p.playing)
                    if (v.tag != captionKey) {
                        v.tag = captionKey
                        applyTvCaptionStyle(v.subtitleView, size, expanded, controls || !p.playing)
                    }
                },
                onRelease = {
                    it.player = null
                    it.tag = null
                },
            )
        }
        Box(
            Modifier.matchParentSize().pointerInput(surf, controls) {
                detectTapGestures {
                    if (surf) surf = false else controls = !controls
                }
            }
        )
        if (!inPipMode && surf) Box(Modifier.align(Alignment.BottomCenter)) { Surf { surf = false } }
        else if (!inPipMode && (!expanded || controls || !p.playing || !local)) {
            val chScrub = scrubbedChannel(m)
            val (nowProg, nextProg) = if (m.live) schedule(m) else "" to ""
            val streamBadges =
                remember(
                    p.detectedQuality,
                    p.detectedFps,
                    p.detectedHdr,
                    p.detectedAudioChannels,
                    chScrub.badges,
                ) {
                    val detected =
                        listOfNotNull(
                            p.detectedQuality.takeIf { it.isNotBlank() },
                            p.detectedFps.takeIf { it > 0 }?.let { "${it}fps" },
                            "HDR".takeIf { p.detectedHdr },
                            "5.1".takeIf { p.detectedAudioChannels >= 6 },
                        )
                    (detected + chScrub.badges).distinct().take(3)
                }

            // Top Frosted-Glass Overlay + Smooth Gradient Scrim
            Row(
                Modifier.align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.0f to obsidian.copy(alpha = 0.90f),
                            0.60f to obsidian.copy(alpha = 0.42f),
                            1.0f to Color.Transparent,
                        )
                    )
                    .padding(horizontal = if (expanded) 20.dp else 12.dp, vertical = if (expanded) 16.dp else 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                H(Modifier.weight(1f)) {
                    if (expanded) OsdPill("‹  Back") { closePlayer() }
                    if (m.live) {
                        LiveBroadcastBadge()
                        if (!expanded || !compactControls) {
                            Box(
                                Modifier.clip(pill)
                                    .background(Color(0x99121826))
                                    .border(1.dp, glassBorder, pill)
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                T(chScrub.title, 13, true, cream, lines = 1)
                            }
                        }
                    }
                    if (!compactControls || !expanded) {
                        streamBadges.take(if (expanded) 3 else 2).forEach {
                            MicroBadge(it, accent = it == "4K" || it == "UHD" || it == "HDR")
                        }
                    }
                    if (!local) MicroBadge(p.destination, accent = true)
                }
                if (expanded) {
                    Spacer(Modifier.width(10.dp))
                    Row(
                        Modifier.clip(pill)
                            .background(Color(0xA60E1420))
                            .border(1.dp, glassBorder, pill)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!compactControls && m.live) {
                            OsdPill("Stats", selected = statsOpen) { statsOpen = !statsOpen }
                        }
                        OsdPill(
                            if (local) (if (compactControls) "Cast" else "Watch on TV") else "Back to tablet",
                            selected = !local,
                        ) { openTv() }
                        if (local) {
                            if (!compactControls) {
                                OsdPill("Captions") { sheet = "Captions" }
                                OsdPill("Audio") { sheet = "Audio" }
                            }
                            OsdPill("More") { more = true }
                        }
                    }
                }
            }

            // Bottom Frosted-Glass Overlay + Smooth Gradient Scrim
            Column(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.35f to obsidian.copy(alpha = 0.56f),
                            1.0f to obsidian.copy(alpha = 0.96f),
                        )
                    )
                    .padding(horizontal = if (expanded) 22.dp else 12.dp, vertical = if (expanded) 18.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (expanded) 12.dp else 8.dp),
            ) {
                val title =
                    if (m.live) nowProg.takeUnless { it == "No guide" } ?: chScrub.title
                    else scrubbed(m).title
                if (expanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!m.live && m.show.isNotBlank()) {
                            val epMeta =
                                if (m.season > 0 && m.episode > 0) "  ·  S${m.season} E${m.episode}"
                                else ""
                            T("${m.show.uppercase()}$epMeta", 12, true, amberHighlight, lines = 1)
                        }
                        T(title, if (compactControls) 22 else 28, true, cream, lines = 2)
                        if (m.live) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                T(chScrub.title, 15, true, amberHighlight, lines = 1)
                                if (nextProg != "—") {
                                    T("·  Next: $nextProg", 15, false, textSecondary, Modifier.weight(1f, false), lines = 1)
                                }
                            }
                        } else if (!compactControls && m.description.isNotBlank()) {
                            T(m.description, 14, false, textSecondary, lines = 1)
                        }
                    }

                    if (!m.live && p.seekable && p.length > 0) {
                        AmberGlowSeekbar(
                            positionMs = p.position,
                            lengthMs = p.length,
                            onSeek = { p.seek(it) },
                        )
                    }

                    if (!p.failed) {
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color(0xBF0E1420))
                                .border(1.dp, glassBorder, RoundedCornerShape(20.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            H(Modifier.fillMaxWidth()) {
                                OsdPill(
                                    label =
                                        if (p.finished) "↻  Replay"
                                        else if (p.showPause) "❚❚  Pause"
                                        else "▶  Play",
                                    accent = true,
                                ) { p.toggle() }
                                if (p.seekable) {
                                    OsdPill("−10s") { p.seek((p.position - 10000).coerceAtLeast(0)) }
                                    OsdPill("+30s") { p.seek((p.position + 30000).coerceAtMost(p.length)) }
                                }
                                if (m.live && local && channels.isNotEmpty()) {
                                    OsdPill("Channels") { surf = true }
                                    OsdPill("Guide") { guide = true }
                                    if (!compactControls) {
                                        OsdPill("↺  Last") { lastChannel() }
                                        val k = "star" + m.id
                                        OsdPill(
                                            if (p.flag(k)) "★  Favorite" else "☆  Favorite",
                                            selected = p.flag(k),
                                        ) { p.save(k, !p.flag(k)) }
                                    }
                                }
                                if (!compactControls && local && audioPlayer != null) {
                                    Box(
                                        Modifier.width(1.dp)
                                            .height(22.dp)
                                            .background(glassBorder)
                                    )
                                    OsdPill(
                                        if (mutedAudio) "Unmute" else "Mute",
                                        selected = mutedAudio,
                                    ) {
                                        mutedAudio = !mutedAudio
                                        audioPlayer.volume = if (mutedAudio) 0f else 1f
                                    }
                                    OsdPill("CC") { sheet = "Captions" }
                                    OsdPill("Audio") { sheet = "Audio" }
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xBF0E1420))
                            .border(1.dp, glassBorder, RoundedCornerShape(16.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        H(Modifier.fillMaxWidth()) {
                            if (!p.failed) {
                                OsdPill(if (p.showPause) "❚❚  Pause" else "▶  Play") { p.toggle() }
                            }
                            if (local && compactControls) OsdPill("More") { more = true }
                            if (local && !compactControls) {
                                if (audioPlayer != null) {
                                    OsdPill(
                                        if (mutedAudio) "Unmute" else "Mute",
                                        selected = mutedAudio,
                                    ) {
                                        mutedAudio = !mutedAudio
                                        audioPlayer.volume = if (mutedAudio) 0f else 1f
                                    }
                                }
                                OsdPill("CC") { sheet = "Captions" }
                                OsdPill("↺  Last") { lastChannel() }
                            }
                            OsdPill("Full Screen", accent = true) {
                                statsOpen = false
                                full = true
                                p.save("full", true)
                            }
                        }
                    }
                }
            }
        }
        if (expanded && !inPipMode && p.flag("ticker") && !p.flag("hideScores") && !p.flag("spoilerFree")) {
            val games = scoreFeed().filter { it.live }
            if (!controls && games.isNotEmpty()) {
                val g = games[Math.floorMod(clock / 15000L, games.size.toLong()).toInt()]
                Row(
                    Modifier.align(Alignment.TopEnd)
                        .padding(18.dp)
                        .clip(pill)
                        .background(Color(0xD90E1420))
                        .border(1.dp, glassBorder, pill)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LivePulseDot(7.dp)
                    T(
                        g.league +
                            "  ·  " +
                            g.sides.joinToString("   ") { it.short + " " + it.points } +
                            "   ·   " +
                            g.detail,
                        14,
                        true,
                        cream,
                        lines = 1,
                    )
                }
            }
        }
        if (p.failed) {
            val backup =
                remember(
                    m.id,
                    channels,
                    p.failed,
                    p.triedFailoverIds.size,
                    p.failoverManager.autoFailoverHops,
                ) {
                    if (m.live) p.availableBackups().firstOrNull() else null
                }
            PlaybackRecoveryOverlay(
                channelTitle = m.title,
                isLive = m.live,
                isHandoffFailure = p.status.startsWith("Check"),
                statusMessage = p.status,
                backupChannel = backup,
                cleanTitles = p.flag("cleanTitles", true),
                onRetry = {
                    p.pauseRequested = false
                    p.plan.tries = 0
                    p.reconnectManager.reset()
                    p.failoverManager.startSession(p.current)
                    p.triedFailoverIds.clear()
                    p.prepare()
                },
                onSwitchToBackup = { alt -> p.switchToBackup(alt) },
                onBrowseChannels =
                    if (m.live && local && channels.isNotEmpty()) {
                        { surf = true }
                    } else null,
                modifier = Modifier.matchParentSize(),
            )
        } else if (p.status != "" && (!local || !p.pauseRequested)) {
            Row(
                Modifier.align(Alignment.Center)
                    .clip(pill)
                    .background(glassSurface)
                    .border(0.75.dp, glassBorder, pill)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    color = amber,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
                T(p.status, 15, true, cream)
            }
        }
        if (expanded && !inPipMode) {
            val controlsVisible = controls || !p.playing || !local
            val hasSeekbar = !m.live && p.seekable && p.length > 0
            val osdClearance =
                when {
                    !controlsVisible -> 24.dp
                    hasSeekbar -> 212.dp
                    else -> 168.dp
                }
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .padding(end = 22.dp, bottom = osdClearance)
            ) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    H {
                        p.active()?.let { (k, s) ->
                            B(if (k == "intro") "Skip Intro" else "Skip Credits", true) { p.skip(s) }
                            if (k == "credits" && m.post == null)
                                p.next()?.let { n -> B("Next Episode") { watch(n, 0) } }
                        }
                        if (p.undo != null) B("Undo") { p.undoSkip() }
                    }
                    val upNext = remember(m.id, p.catalog) { p.next() }
                    if (upNext != null && (p.counter > 0 || p.finished)) {
                        GlassCard(
                            Modifier.widthIn(max = 360.dp),
                            shape = roundLg,
                            backgroundColor = Color(0xE60B0F17),
                            hairline = true,
                        ) {
                            Row(
                                Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Art(upNext, Modifier.size(96.dp, 54.dp).clip(round))
                                Column(
                                    Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    T(
                                        if (p.counter > 0) "UP NEXT IN ${p.counter}S" else "UP NEXT",
                                        11,
                                        true,
                                        amberHighlight,
                                        lines = 1,
                                    )
                                    T(scrubbed(upNext).title, 15, true, cream, lines = 1)
                                    H {
                                        Chip("▶ Play Now", true) { watch(upNext, 0) }
                                        if (p.counter > 0) {
                                            Chip("Cancel") {
                                                p.cancelled = true
                                                p.counter = 0
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun localKeep() = androidx.compose.ui.platform.LocalView.current

@Composable
fun Main.Tracks(audio: Boolean) {
    val player = p.player ?: return
    val item = p.current
    val type = if (audio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
    val tracks = player.currentTracks.groups.filter { it.type == type }
    if (tracks.isEmpty()) T("No tracks available for this program.")
    if (!audio)
        B("Off") {
            p.trackPreferences.saveSubtitlePreference(item, language = null, disabled = true)
            player.trackSelectionParameters =
                player.trackSelectionParameters
                    .buildUpon()
                    .clearOverridesOfType(type)
                    .setTrackTypeDisabled(type, true)
                    .setPreferredTextLanguage(null)
                    .setSelectUndeterminedTextLanguage(false)
                    .build()
            sheet = ""
        }
    tracks.forEachIndexed { g, group ->
        for (i in 0 until group.length) if (group.isTrackSupported(i)) {
            val f = group.getTrackFormat(i)
            val base = f.label ?: f.language ?: "Track ${g + 1}.${i + 1}"
            val extra =
                if (audio && f.channelCount >= 6) "$base · 5.1"
                else if (audio && f.channelCount == 2) "$base · Stereo"
                else base
            B(extra, group.isTrackSelected(i)) {
                if (audio) {
                    p.trackPreferences.saveAudioPreference(item, f.language, f.label ?: base)
                } else {
                    p.trackPreferences.saveSubtitlePreference(item, f.language, disabled = false)
                }
                player.trackSelectionParameters =
                    player.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(type, false)
                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                        .build()
                sheet = ""
            }
        }
    }
}
