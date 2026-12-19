package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.util.Date

/**
 * Cable-style horizontal timeline EPG grid showing Now, Next, and Later tonight
 * across Live TV channels with one-tap tuning.
 */
@Composable
fun Main.TvGuideGrid(
    channelList: List<Item>,
    onClose: () -> Unit,
) {
    var q by remember { mutableStateOf("") }
    var favOnly by remember { mutableStateOf(false) }
    val scrollX = rememberScrollState()
    val now = remember(clock / 60000L) { clock }
    // Align timeline window to the current half-hour mark so slot headers are crisp.
    val slotMs = 30 * 60 * 1000L
    val windowStart = remember(now) { (now / slotMs) * slotMs }
    val totalMinutes = 180L
    val windowEnd = windowStart + totalMinutes * 60_000L
    val dpPerMinute = 4.6f
    val timelineWidth: Dp = (totalMinutes * dpPerMinute).dp
    val timeFmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }

    val filtered =
        remember(channelList, q, favOnly, p.revision) {
            channelList.filter { ch ->
                (!favOnly || p.flag("star" + ch.id)) &&
                    (q.isBlank() ||
                        scrubbedChannel(ch).title.contains(q, true) ||
                        ch.title.contains(q, true))
            }.take(160)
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
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        T("TV Guide Grid", 24, true, cream)
                        T("Now & next 3 hours · Tap any channel or show to watch", 13, false, textSecondary)
                    }
                    H {
                        Chip("Favorites", favOnly) { favOnly = !favOnly }
                        Chip("Close") { onClose() }
                    }
                }
                CinemaSearchBar(
                    value = q,
                    onValueChange = { q = it },
                    placeholder = "Filter channels in guide",
                    modifier = Modifier.fillMaxWidth(),
                )
                // Time slot header row
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(196.dp).padding(end = 10.dp)) {
                        T("CHANNEL", 11, true, amberHighlight)
                    }
                    Row(
                        Modifier.weight(1f).horizontalScroll(scrollX),
                    ) {
                        Box(Modifier.width(timelineWidth)) {
                            Row {
                                for (slot in 0 until 6) {
                                    val t = windowStart + slot * slotMs
                                    val slotDp = (30 * dpPerMinute).dp
                                    Box(
                                        Modifier.width(slotDp)
                                            .border(0.5.dp, glassBorder)
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        T(
                                            if (slot == 0) "NOW · ${timeFmt.format(Date(t))}"
                                            else timeFmt.format(Date(t)),
                                            12,
                                            slot == 0,
                                            if (slot == 0) amberHighlight else textSecondary,
                                            lines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        T("No channels match this filter.", 16, false, textSecondary)
                    }
                } else {
                    LazyColumn(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(filtered, key = { i, ch -> "$i-${ch.id}" }) { _, ch ->
                            val chScrub = scrubbedChannel(ch)
                            val epgList =
                                remember(ch.channel, programs, windowStart, windowEnd) {
                                    programs[ch.channel]
                                        .orEmpty()
                                        .filter { it.stop > windowStart && it.start < windowEnd }
                                        .sortedBy { it.start }
                                }
                            Row(
                                Modifier.fillMaxWidth().height(64.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Sticky left channel badge
                                Box(
                                    Modifier.width(196.dp)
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
                                        Logo(ch.artworkUrl, 28)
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
                                // Proportional horizontal timeline row
                                Row(
                                    Modifier.weight(1f)
                                        .fillMaxHeight()
                                        .horizontalScroll(scrollX),
                                ) {
                                    Box(Modifier.width(timelineWidth).fillMaxHeight()) {
                                        if (epgList.isEmpty()) {
                                            Box(
                                                Modifier.fillMaxSize()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(glassLight)
                                                    .border(0.75.dp, glassBorder, RoundedCornerShape(10.dp))
                                                    .cinemaFocusable(
                                                        shape = RoundedCornerShape(10.dp),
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
                                                        val gapMin = ((s - cursorMs) / 60_000f).coerceAtLeast(0f)
                                                        Spacer(Modifier.width((gapMin * dpPerMinute).dp))
                                                    }
                                                    val durMin = ((e - s) / 60_000f).coerceAtLeast(15f)
                                                    val isNow = now in prog.start until prog.stop
                                                    Box(
                                                        Modifier.width((durMin * dpPerMinute).dp)
                                                            .fillMaxHeight()
                                                            .padding(end = 4.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(
                                                                if (isNow) amber.copy(alpha = 0.16f)
                                                                else surfaceElevated
                                                            )
                                                            .border(
                                                                0.75.dp,
                                                                if (isNow) amber.copy(alpha = 0.45f) else glassBorder,
                                                                RoundedCornerShape(10.dp),
                                                            )
                                                            .cinemaFocusable(
                                                                shape = RoundedCornerShape(10.dp),
                                                                selected = isNow,
                                                                onClick = {
                                                                    onClose()
                                                                    tune(ch)
                                                                },
                                                            )
                                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                                    ) {
                                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                            T(
                                                                prog.label,
                                                                13,
                                                                true,
                                                                if (isNow) cream else textSecondary,
                                                                lines = 1,
                                                            )
                                                            T(
                                                                "${timeFmt.format(Date(prog.start))} – ${timeFmt.format(Date(prog.stop))}",
                                                                11,
                                                                false,
                                                                if (isNow) amberHighlight else textMuted,
                                                                lines = 1,
                                                            )
                                                        }
                                                    }
                                                    cursorMs = e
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
}
