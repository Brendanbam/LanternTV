@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import android.util.TypedValue
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.*
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

@Composable
fun Main.Video(expanded: Boolean) {
    val m = p.current
    val local = p.destination == ""
    fun step(n: Int) {
        if (m.live && local && channels.isNotEmpty()) {
            tune(
                channels[
                    Math.floorMod(
                        channels.indexOfFirst { it.id == m.id } + n,
                        channels.size,
                    )]
            )
        }
    }
    var controls by remember(expanded, m) { mutableStateOf(true) }
    val audioPlayer = p.player
    var mutedAudio by remember(audioPlayer) { mutableStateOf(audioPlayer?.volume == 0f) }
    @Composable
    fun sound() {
        if (local && audioPlayer != null) {
            B(if (mutedAudio) "Unmute" else "Mute") {
                mutedAudio = !mutedAudio
                audioPlayer.volume = if (mutedAudio) 0f else 1f
            }
        }
    }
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
                        if (m.live) step(1)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                        if (m.live) step(-1)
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
                factory = { c ->
                    PlayerView(c).apply {
                        useController = false
                        isFocusable = false
                        isFocusableInTouchMode = false
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    }
                },
                modifier = Modifier.matchParentSize(),
                update = { v ->
                    if (v.player !== ex) v.player = ex
                    v.resizeMode =
                        when (aspectMode) {
                            "Fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            "Zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    v.subtitleView?.setBottomPaddingFraction(
                        if (expanded && (controls || !p.playing)) 0.22f else 0.08f
                    )
                    v.subtitleView?.setFixedTextSize(
                        TypedValue.COMPLEX_UNIT_SP,
                        when (size) {
                            "Small" -> 15f
                            "Normal" -> 18f
                            "Large" -> 26f
                            else -> 34f
                        },
                    )
                },
                onRelease = { it.player = null },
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
            Column(
                Modifier.align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(obsidian.copy(alpha = 0.88f), Color.Transparent))
                    )
                    .padding(14.dp)
            ) {
                H {
                    if (expanded) B("‹  Back") { closePlayer() }
                    if (!compactControls && expanded && m.live) B("Stats", statsOpen) { statsOpen = !statsOpen }
                    if (m.live && (!expanded || !compactControls)) {
                        MicroBadge("LIVE", live = true)
                        if (!expanded) {
                            T(chScrub.title, 15, true, cream, lines = 1)
                            chScrub.badges.take(2).forEach { MicroBadge(it, accent = true) }
                        }
                    }
                    if (!local) MicroBadge(p.destination, accent = true)
                    if (expanded) {
                        B(if (local) "Watch on TV" else "Back to tablet") { openTv() }
                        if (local) {
                    if (!compactControls) B("Captions") { sheet = "Captions" }
                    B("More") { more = true }
                        }
                    }
                }
            }
            Column(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                obsidian.copy(alpha = 0.65f),
                                obsidian.copy(alpha = 0.94f),
                            )
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!m.live && p.seekable && p.length > 0) {
                    var drag by remember(m) { mutableStateOf<Float?>(null) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T(stamp(drag?.toLong() ?: p.position), 16, true)
                        Slider(
                            drag ?: p.position.toFloat().coerceIn(0f, p.length.toFloat()),
                            { drag = it },
                            Modifier.weight(1f),
                            valueRange = 0f..p.length.toFloat(),
                            colors =
                                SliderDefaults.colors(
                                    thumbColor = activePillBg,
                                    activeTrackColor = amber,
                                    inactiveTrackColor = glassLight,
                                ),
                            onValueChangeFinished = {
                                drag?.let { p.seek(it.toLong()) }
                                drag = null
                            },
                        )
                        T(stamp(p.length), 16, true)
                    }
                }
                val title =
                    if (m.live) nowProg.takeUnless { it == "No guide" } ?: chScrub.title
                    else scrubbed(m).title
                if (expanded) {
                    T(title, 24, true, cream, lines = 2)
                    if (m.live)
                        T(
                            buildString {
                                append(chScrub.title)
                                if (nextProg != "—") append("   ·   Next: $nextProg")
                            },
                            16,
                            false,
                            textSecondary,
                            lines = 2,
                        )
                    H {
                        if (!p.failed) {
                            B(
                                if (p.finished) "Replay" else if (p.playing) "Pause" else "Play",
                                true,
                            ) {
                                p.toggle()
                            }
                            if (!compactControls) sound()
                        if (m.live && local && channels.isNotEmpty()) {
                            B("Channels") { surf = true }
                            B("Guide") { guide = true }
                            if (!compactControls) {
                                B("Last Channel") { lastChannel() }
                                val k = "star" + m.id
                                B(if (p.flag(k)) "★ Favorite" else "☆ Favorite", p.flag(k)) {
                                    p.save(k, !p.flag(k))
                                }
                            }
                        }
                        if (p.seekable) {
                                B("−10s") { p.seek((p.position - 10000).coerceAtLeast(0)) }
                                B("+30s") { p.seek((p.position + 30000).coerceAtMost(p.length)) }
                            }
                        }
                    }
                } else {
                H {
                    if (!p.failed) B(if (p.playing) "Pause" else "Play") { p.toggle() }
                    if (local && compactControls) B("More") { more = true }
                    if (local && !compactControls) {
                        sound()
                        B("CC") { sheet = "Captions" }
                        B("↺ Last") { lastChannel() }
                    }
                    B("Full Screen", true) {
                            statsOpen = false
                            full = true
                            p.save("full", true)
                        }
                    }
                }
            }
        }
        if (expanded && !inPipMode && p.flag("ticker") && !p.flag("hideScores") && !p.flag("spoilerFree")) {
            val games = scoreFeed().filter { it.live }
            if (!controls && games.isNotEmpty()) {
                val g = games[((clock / 15000) % games.size).toInt()]
                T(
                    g.league +
                        "  ·  " +
                        g.sides.joinToString("    ") { it.short + "  " + it.points } +
                        "    " +
                        g.detail,
                    16,
                    true,
                    cream,
                    Modifier.align(Alignment.TopEnd)
                        .padding(16.dp)
                        .background(obsidian.copy(.86f), round)
                        .padding(12.dp),
                )
            }
        }
        if (p.status != "" || p.failed) {
            val statusShape = if (p.failed) roundLg else pill
            Column(
                Modifier.align(Alignment.Center)
                    .clip(statusShape)
                    .background(glassSurface)
                    .border(0.75.dp, glassBorder, statusShape)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = gap,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!p.failed) {
                        CircularProgressIndicator(
                            color = amber,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    T(p.status, 15, true, cream)
                }
                if (p.failed)
                    B(if (p.status.startsWith("Check")) "Watch on tablet" else "Try again", true) {
                        p.plan.tries = 0
                        p.triedFailoverIds.clear()
                        p.prepare()
                    }
            }
        }
        if (expanded && !inPipMode)
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .padding(
                        end = 20.dp,
                        bottom = if (controls || !p.playing || !local) 156.dp else 20.dp,
                    )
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
                    val upNext = p.next()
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

@Composable private fun localKeep() = androidx.compose.ui.platform.LocalView.current

@Composable
fun Main.Tracks(audio: Boolean) {
    val player = p.player ?: return
    val type = if (audio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
    val tracks = player.currentTracks.groups.filter { it.type == type }
    if (tracks.isEmpty()) T("No tracks available for this program.")
    if (!audio)
        B("Off") {
            player.trackSelectionParameters =
                player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build()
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
