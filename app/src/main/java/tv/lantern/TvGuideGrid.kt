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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.util.Date

/**
 * Cable-style EPG grid showing 2-hour timeline windows (Now, +2h, +4h)
 * with a live amber current-time indicator line, Favorites filter, and one-tap tuning.
 */
@Composable
fun Main.TvGuideGrid(
    channelList: List<Item>,
    onClose: () -> Unit,
) {
    var q by remember { mutableStateOf("") }
    var favOnly by remember { mutableStateOf(false) }
    var windowOffsetHours by remember { mutableIntStateOf(0) }
    val now = remember(clock / 60000L) { clock }
    val slotMs = 30 * 60 * 1000L
    val baseStart = remember(now) { (now / slotMs) * slotMs }
    val windowMs = 120 * 60_000L
    val windowStart = baseStart + windowOffsetHours * 60 * 60_000L
    val windowEnd = windowStart + windowMs
    val timeFmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }

    val filtered =
        remember(channelList, q, favOnly, p.revision) {
            channelList.filter { ch ->
                (!favOnly || p.flag("star" + ch.id)) &&
                    (q.isBlank() ||
                        scrubbedChannel(ch).title.contains(q, true) ||
                        ch.title.contains(q, true))
            }
        }
    var upcoming by remember { mutableStateOf<Pair<Item, Program>?>(null) }
    upcoming?.let { (channel, program) ->
        val saved = GameReminderManager.isReminded(p, program.label, program.start)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { upcoming = null },
            title = { T(program.label, 22, true) },
            text = { T("${scrubbedChannel(channel).title}  ·  ${timeFmt.format(Date(program.start))}") },
            confirmButton = {
                B(if (saved) "Remove reminder" else "Remind me", true) {
                    remind(program.label, channel.title, program.start, program.stop)
                    upcoming = null
                    onClose()
                }
            },
            dismissButton = { B("Cancel") { upcoming = null } },
            containerColor = surfaceElevated,
        )
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassCard(
            Modifier.fillMaxSize().padding(14.dp),
            shape = roundLg,
            backgroundColor = Color(0xFF0B0F17),
            hairline = true,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
                val compact = maxWidth < 640.dp
                val channelColWidth = 192.dp
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            T("TV Guide", 21, true, cream, lines = 1)
                            if (!compact) T("Select a live show to watch or a future show for a reminder", 13, false, textSecondary)
                        }
                        H {
                            Chip(if (compact) "★" else "Favorites", favOnly) { favOnly = !favOnly }
                            Chip("Close") { onClose() }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CinemaSearchBar(
                            value = q,
                            onValueChange = { q = it },
                            placeholder = if (compact) "Search" else "Filter channels in guide",
                            modifier = Modifier.weight(1f),
                        )
                        H {
                            Chip("Now", windowOffsetHours == 0) { windowOffsetHours = 0 }
                            Chip("+2h", windowOffsetHours == 2) { windowOffsetHours = 2 }
                            Chip("+4h", windowOffsetHours == 4) { windowOffsetHours = 4 }
                        }
                    }
                    // Compact screens show times under titles instead of compressing a grid.
                    if (compact) {
                        T("Watch live or tap a future show for a reminder", 14, false, textSecondary)
                    } else Row(
                        Modifier.fillMaxWidth().padding(bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(channelColWidth).padding(end = 10.dp)) {
                            T("CHANNEL", 11, true, amberHighlight)
                        }
                        Row(Modifier.weight(1f)) {
                            for (slot in 0 until 4) {
                                val t = windowStart + slot * slotMs
                                Box(
                                    Modifier.weight(1f)
                                        .border(0.5.dp, glassBorder)
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    T(
                                        if (!compact && windowOffsetHours == 0 && slot == 0) "NOW · ${timeFmt.format(Date(t))}"
                                        else timeFmt.format(Date(t)),
                                        12,
                                        windowOffsetHours == 0 && slot == 0,
                                        if (windowOffsetHours == 0 && slot == 0) amberHighlight else textSecondary,
                                        lines = 1,
                                    )
                                }
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            T("No channels match this filter.", 16, false, textSecondary)
                        }
                    } else {
                        val nowFraction =
                            if (now in windowStart until windowEnd) {
                                ((now - windowStart).toFloat() / windowMs.toFloat()).coerceIn(0f, 1f)
                            } else null
                        LazyColumn(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(filtered, key = { ch -> ch.id }) { ch ->
                                val chScrub = scrubbedChannel(ch)
                                val epgList =
                                    remember(ch.channel, programs, windowStart, windowEnd) {
                                        programs[ch.channel]
                                            .orEmpty()
                                            .filter { it.stop > windowStart && it.start < windowEnd }
                                            .sortedBy { it.start }
                                    }
                                if (compact) {
                                    Column(Modifier.fillMaxWidth().clip(round).background(surfaceElevated).padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                            .cinemaFocusable(shape = round, onClick = { onClose(); tune(ch) })
                                            .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            T(chScrub.title, 16, true, cream, Modifier.weight(1f), lines = 2)
                                            T("Watch live", 14, true, amberHighlight)
                                        }
                                        if (epgList.isEmpty()) T("Schedule unavailable", 14, false, textSecondary)
                                        epgList.forEach { prog ->
                                            val current = now in prog.start until prog.stop
                                            Column(Modifier.fillMaxWidth()
                                                .cinemaFocusable(shape = round,
                                                    backgroundColor = if (current) amber.copy(alpha = 0.14f) else glassLight,
                                                    onClick = {
                                                        if (prog.start > System.currentTimeMillis()) upcoming = ch to prog
                                                        else { onClose(); tune(ch) }
                                                    })
                                                .padding(10.dp)) {
                                                T(prog.label, 16, true, lines = 2)
                                                val span = "${timeFmt.format(Date(prog.start))} – ${timeFmt.format(Date(prog.stop))}"
                                                T(if (current) "Now  ·  $span" else span, 14, false,
                                                    if (current) amberHighlight else textSecondary, lines = 2)
                                            }
                                        }
                                    }
                                } else Row(
                                    Modifier.fillMaxWidth().height(76.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier.width(channelColWidth)
                                            .fillMaxHeight()
                                            .padding(end = 10.dp)
                                            .cinemaFocusable(
                                                shape = round,
                                                selected = p.current.id == ch.id,
                                                showIdleBorder = true,
                                                onClick = {
                                                    onClose()
                                                    tune(ch)
                                                },
                                            )
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                    ) {
                                        Row(
                                            Modifier.fillMaxSize(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (!compact) Logo(ch.artworkUrl, 26)
                                            Column(Modifier.weight(1f)) {
                                                T(chScrub.title, 13, true, cream, lines = 1)
                                                chScrub.badges.firstOrNull()?.let {
                                                    T(it, 10, true, amberHighlight, lines = 1)
                                                }
                                            }
                                            if (p.flag("star" + ch.id)) {
                                                T("★", 12, true, amber, lines = 1)
                                            }
                                        }
                                    }
                                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                                        val rowWidth = maxWidth
                                        if (epgList.isEmpty()) {
                                            Box(
                                                Modifier.fillMaxSize()
                                                    .cinemaFocusable(
                                                        shape = RoundedCornerShape(10.dp),
                                                        backgroundColor = glassLight,
                                                        showIdleBorder = true,
                                                        onClick = {
                                                            onClose()
                                                            tune(ch)
                                                        },
                                                    )
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                contentAlignment = Alignment.CenterStart,
                                            ) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    MicroBadge("LIVE", live = true)
                                                    T(chScrub.title, 14, true, cream, lines = 1)
                                                }
                                            }
                                        } else {
                                            Row(Modifier.fillMaxSize()) {
                                                var cursorMs = windowStart
                                                epgList.forEach { prog ->
                                                    val s = prog.start.coerceAtLeast(cursorMs)
                                                    val e = prog.stop.coerceAtMost(windowEnd)
                                                    if (s > cursorMs) {
                                                        val gapFrac = (s - cursorMs).toFloat() / windowMs.toFloat()
                                                        if (gapFrac > 0.005f) {
                                                            Spacer(Modifier.weight(gapFrac))
                                                        }
                                                    }
                                                    val durFrac = ((e - s).toFloat() / windowMs.toFloat()).coerceAtLeast(0.04f)
                                                    val isNow = now in prog.start until prog.stop
                                                    Box(
                                                        Modifier.weight(durFrac)
                                                            .fillMaxHeight()
                                                            .padding(end = 4.dp)
                                                            .cinemaFocusable(
                                                                shape = RoundedCornerShape(10.dp),
                                                                selected = isNow,
                                                                showIdleBorder = true,
                                                                backgroundColor =
                                                                    if (isNow) amber.copy(alpha = 0.16f)
                                                                    else surfaceElevated,
                                                                onClick = {
                                    if (prog.start > System.currentTimeMillis()) upcoming = ch to prog
                                    else { onClose(); tune(ch) }
                                                                },
                                                            )
                                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                                    ) {
                                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                            T(
                                                                prog.label,
                                        15,
                                                                true,
                                                                if (isNow) cream else textSecondary,
                                                                lines = 1,
                                                            )
                                                            T(
                                                                "${timeFmt.format(Date(prog.start))} – ${timeFmt.format(Date(prog.stop))}",
                                        13,
                                                                false,
                                                                if (isNow) amberHighlight else textMuted,
                                                                lines = 1,
                                                            )
                                                        }
                                                    }
                                                    cursorMs = e
                                                }
                                                if (cursorMs < windowEnd) {
                                                    val tailFrac = (windowEnd - cursorMs).toFloat() / windowMs.toFloat()
                                                    if (tailFrac > 0.005f) Spacer(Modifier.weight(tailFrac))
                                                }
                                            }
                                        }
                                        if (nowFraction != null) {
                                            Box(
                                                Modifier.offset(x = rowWidth * nowFraction)
                                                    .width(2.dp)
                                                    .fillMaxHeight()
                                                    .background(amber.copy(alpha = 0.75f))
                                            )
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
