package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val guideCategories = listOf("All", "Favorites", "Sports", "News", "Movies")

private fun guideMonogram(title: String): String {
    val words =
        title
            .trim()
            .split(Regex("""\s+"""))
            .map { w -> w.filter { it.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }
    if (words.size >= 2) {
        return "${words[0].first()}${words[1].first()}".uppercase()
    }
    return (words.firstOrNull() ?: title.filter { it.isLetterOrDigit() })
        .take(3)
        .uppercase()
        .ifEmpty { "TV" }
}

@Composable
private fun GuideChannelBadge(
    channel: Item,
    cleaned: CleanedChannel,
    brokenImage: Boolean,
    active: Boolean,
    sizeDp: Int = 40,
) {
    val cleanTitle = cleaned.displayTitle
    val brand = cleaned.brandInfo
    val showLogo = !channel.artworkUrl.isNullOrBlank() && !brokenImage
    val seed = kotlin.math.abs(cleanTitle.hashCode()) % 4
    val bgBrush =
        when {
            brand != null && !showLogo ->
                Brush.linearGradient(
                    listOf(
                        brand.accentColor.copy(alpha = if (active) 0.95f else 0.78f),
                        brand.secondaryColor,
                    )
                )
            active ->
                Brush.linearGradient(listOf(Color(0xFF33230E), Color(0xFF17130D)))
            seed == 0 ->
                Brush.linearGradient(listOf(Color(0xFF241C14), Color(0xFF111521)))
            seed == 1 ->
                Brush.linearGradient(listOf(Color(0xFF132438), Color(0xFF0E1420)))
            seed == 2 ->
                Brush.linearGradient(listOf(Color(0xFF132822), Color(0xFF0E1420)))
            else ->
                Brush.linearGradient(listOf(Color(0xFF201830), Color(0xFF0E1420)))
        }
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.size(sizeDp.dp)
            .clip(shape)
            .background(bgBrush)
            .border(
                0.75.dp,
                when {
                    active -> amber.copy(alpha = 0.65f)
                    brand != null && !showLogo -> brand.accentColor.copy(alpha = 0.55f)
                    else -> glassBorder
                },
                shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (showLogo) {
            Logo(channel.artworkUrl, sizeDp - 10)
        } else {
            val label = brand?.monogram ?: guideMonogram(cleanTitle)
            T(
                label,
                when {
                    label.length >= 4 && sizeDp < 40 -> 10
                    label.length >= 4 -> 11
                    sizeDp >= 40 -> 13
                    else -> 11
                },
                true,
                if (active && brand == null) amberHighlight else cream,
                lines = 1,
            )
        }
    }
}

/**
 * Spacious dark-glass EPG grid showing 2-hour timeline windows (Now, +2h, +4h)
 * with category filter pills, live amber progress bars, vertical NOW indicator line,
 * and one-tap tuning or reminders.
 */
@Composable
fun Main.TvGuideGrid(
    channelList: List<Item>,
    onClose: () -> Unit,
) {
    var q by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var windowOffsetHours by remember { mutableIntStateOf(0) }
    val now = remember(clock / 60000L) { clock }
    val slotMs = 30 * 60 * 1000L
    val baseStart = remember(now) { (now / slotMs) * slotMs }
    val windowMs = 120 * 60_000L
    val windowStart = baseStart + windowOffsetHours * 60 * 60_000L
    val windowEnd = windowStart + windowMs
    val timeFmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }

    val syncOrderedChannels =
        remember(channelList, p.revision) {
            if (channelList.size <= 200) healthSweeper.filterAndOrderChannels(channelList, p.mirrorHealth)
            else null
        }
    val asyncOrderedChannels by
        produceState(
            initialValue = channelList,
            channelList,
            p.revision,
        ) {
            if (channelList.size > 200) {
                value =
                    withContext(Dispatchers.Default) {
                        healthSweeper.filterAndOrderChannels(channelList, p.mirrorHealth)
                    }
            }
        }
    val orderedChannels = syncOrderedChannels ?: asyncOrderedChannels
    val filtered =
        remember(orderedChannels, q, selectedCategory, p.revision) {
            orderedChannels.filter { ch ->
                val catMatch =
                    when (selectedCategory) {
                        "All" -> true
                        "Favorites" -> p.flag("star" + ch.id)
                        else -> matchesLiveCategory(ch, selectedCategory)
                    }
                val queryMatch =
                    q.isBlank() ||
                        cleanedChannel(ch).displayTitle.contains(q, true) ||
                        ch.title.contains(q, true) ||
                        ch.now.contains(q, true)
                catMatch && queryMatch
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
            backgroundColor = Color(0xFF070B12),
            hairline = true,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(18.dp)) {
                val compact = maxWidth < 680.dp
                val channelColWidth = if (maxWidth < 960.dp) 196.dp else 224.dp
                val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val nowFraction =
                    if (now in windowStart until windowEnd) {
                        ((now - windowStart).toFloat() / windowMs.toFloat()).coerceIn(0f, 1f)
                    } else null

                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Header row: Title + window selector + Close
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                T("TV Guide", if (compact) 21 else 24, true, cream, lines = 1)
                                MicroBadge("LIVE", live = true)
                                T(
                                    "${filtered.size} ch",
                                    13,
                                    true,
                                    textSecondary,
                                    Modifier.clip(pill)
                                        .background(glassLight)
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                    lines = 1,
                                )
                            }
                            if (!compact) {
                                T(
                                    "Select a live show to tune now or a future show to set a reminder",
                                    13,
                                    false,
                                    textSecondary,
                                    lines = 1,
                                )
                            }
                        }
                        H {
                            if (!compact) {
                                Chip("Now", windowOffsetHours == 0, accent = true) { windowOffsetHours = 0 }
                                Chip("+2h", windowOffsetHours == 2, accent = true) { windowOffsetHours = 2 }
                                Chip("+4h", windowOffsetHours == 4, accent = true) { windowOffsetHours = 4 }
                            }
                            Chip("Close") { onClose() }
                        }
                    }

                    // Filter bar: Category pills + search bar (+ time pills on compact)
                    if (compact) {
                        CinemaSearchBar(
                            value = q,
                            onValueChange = { q = it },
                            placeholder = "Search channels or shows",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        H(Modifier.fillMaxWidth()) {
                            guideCategories.forEach { cat ->
                                Chip(cat, selectedCategory == cat, accent = true) {
                                    selectedCategory = cat
                                }
                            }
                        }
                        H(Modifier.fillMaxWidth()) {
                            Chip("Now", windowOffsetHours == 0, accent = true) { windowOffsetHours = 0 }
                            Chip("+2h", windowOffsetHours == 2, accent = true) { windowOffsetHours = 2 }
                            Chip("+4h", windowOffsetHours == 4, accent = true) { windowOffsetHours = 4 }
                        }
                    } else {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                guideCategories.forEach { cat ->
                                    Chip(cat, selectedCategory == cat, accent = true) {
                                        selectedCategory = cat
                                    }
                                }
                            }
                            CinemaSearchBar(
                                value = q,
                                onValueChange = { q = it },
                                placeholder = "Filter channels or shows",
                                modifier = Modifier.widthIn(min = 240.dp, max = 320.dp),
                            )
                        }
                    }

                    // Timeline header
                    if (compact) {
                        T("Tap a channel or live show to tune, or tap upcoming for a reminder", 14, false, textSecondary)
                    } else {
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(round)
                                .background(Color(0xFF0D131F))
                                .border(0.75.dp, glassBorder, round),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.width(channelColWidth)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                T("CHANNEL", 12, true, amberHighlight, lines = 1)
                            }
                            BoxWithConstraints(Modifier.weight(1f)) {
                                val headerWidth = maxWidth
                                Row(Modifier.fillMaxWidth()) {
                                    for (slot in 0 until 4) {
                                        val t = windowStart + slot * slotMs
                                        val isCurrentSlot = windowOffsetHours == 0 && slot == 0
                                        val shiftSlotLabel = isCurrentSlot && nowFraction != null && nowFraction < 0.15f
                                        Box(
                                            Modifier.weight(1f)
                                                .border(0.5.dp, glassBorder)
                                                .padding(horizontal = 10.dp, vertical = 10.dp),
                                            contentAlignment = if (shiftSlotLabel) Alignment.CenterEnd else Alignment.CenterStart,
                                        ) {
                                            T(
                                                timeFmt.format(Date(t)),
                                                13,
                                                isCurrentSlot,
                                                if (isCurrentSlot) amberHighlight else textSecondary,
                                                lines = 1,
                                            )
                                        }
                                    }
                                }
                                if (nowFraction != null) {
                                    Box(
                                        Modifier.offset(x = (headerWidth * nowFraction - 20.dp).coerceIn(0.dp, (headerWidth - 42.dp).coerceAtLeast(0.dp)))
                                            .align(Alignment.CenterStart)
                                            .clip(pill)
                                            .background(amber)
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        T("NOW", 10, true, obsidian, lines = 1)
                                    }
                                }
                            }
                        }
                    }

                    // Channel & program rows
                    if (filtered.isEmpty()) {
                        Column(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            T("No channels match this filter.", 17, true, textSecondary)
                            B("Show all channels", true) {
                                selectedCategory = "All"
                                q = ""
                            }
                        }
                    } else {
                        val uniqueFiltered = remember(filtered) { filtered.distinctBy { it.id } }
                        val prefsSnapshot = remember(p.revision) { p.prefs.all }
                        LazyColumn(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(
                                uniqueFiltered,
                                key = { ch -> ch.id },
                                contentType = { if (compact) "guideChannelCompact" else "guideChannelRow" },
                            ) { ch ->
                                val chCleaned = remember(ch.id, p.revision) { cleanedChannel(ch) }
                                val brokenImage =
                                    ch.artworkUrl?.let { healthSweeper.isImageKnownBroken(it) } == true
                                val tuned = p.current.id == ch.id
                                val starred = (prefsSnapshot["star" + ch.id] as? Boolean) == true
                                val timelineSlots =
                                    remember(ch.channel, programs, windowStart, windowEnd) {
                                        buildGuideTimelineSlots(
                                            programs[ch.channel].orEmpty(),
                                            windowStart,
                                            windowEnd,
                                        )
                                    }
                                if (compact) {
                                    Column(
                                        Modifier.fillMaxWidth()
                                            .clip(round)
                                            .background(Color(0xFF0D131F))
                                            .border(0.75.dp, if (tuned) amber.copy(alpha = 0.6f) else glassBorder, round)
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .cinemaFocusable(shape = round, onClick = { onClose(); tune(ch) })
                                                .padding(horizontal = 6.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            GuideChannelBadge(ch, chCleaned, brokenImage, tuned, sizeDp = 38)
                                            Column(Modifier.weight(1f)) {
                                                T(chCleaned.displayTitle, 16, true, cream, lines = 1)
                                                if (starred) T("★ Favorite", 11, true, amber, lines = 1)
                                            }
                                            T("Watch live", 14, true, amberHighlight, lines = 1)
                                        }
                                        timelineSlots.forEach { slot ->
                                            val prog = slot.program
                                            val current = !slot.isPlaceholder && now in slot.startMs until slot.endMs
                                            val progFrac =
                                                if (current) {
                                                    ((now - slot.startMs).toFloat() /
                                                        slot.durationMs.coerceAtLeast(1L).toFloat())
                                                        .coerceIn(0f, 1f)
                                                } else null
                                            Column(
                                                Modifier.fillMaxWidth()
                                                    .cinemaFocusable(
                                                        shape = round,
                                                        selected = current,
                                                        showIdleBorder = true,
                                                        backgroundColor =
                                                            when {
                                                                current -> amber.copy(alpha = 0.14f)
                                                                slot.isPlaceholder -> Color(0x990B101A)
                                                                else -> glassLight
                                                            },
                                                        onClick = {
                                                            if (!slot.isPlaceholder && prog != null && prog.start > System.currentTimeMillis()) {
                                                                upcoming = ch to prog
                                                            } else {
                                                                onClose()
                                                                tune(ch)
                                                            }
                                                        },
                                                    )
                                                    .padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                T(
                                                    slot.label,
                                                    16,
                                                    !slot.isPlaceholder,
                                                    if (slot.isPlaceholder) textSecondary else cream,
                                                    lines = 2,
                                                )
                                                val span = "${timeFmt.format(Date(slot.startMs))} – ${timeFmt.format(Date(slot.endMs))}"
                                                T(
                                                    when {
                                                        current -> "Now  ·  $span"
                                                        slot.isPlaceholder -> "$span  ·  Tap to watch live"
                                                        else -> span
                                                    },
                                                    13,
                                                    current,
                                                    if (current) amberHighlight else textSecondary,
                                                    lines = 1,
                                                )
                                                if (progFrac != null) {
                                                    Box(
                                                        Modifier.fillMaxWidth()
                                                            .height(4.dp)
                                                            .clip(pill)
                                                            .background(glassLight)
                                                    ) {
                                                        Box(
                                                            Modifier.fillMaxHeight()
                                                                .fillMaxWidth(progFrac)
                                                                .clip(pill)
                                                                .background(amber)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Row(
                                        Modifier.fillMaxWidth().height(84.dp * fontScale),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        // Channel cell with logo badge
                                        Box(
                                            Modifier.width(channelColWidth)
                                                .fillMaxHeight()
                                                .padding(end = 10.dp)
                                                .cinemaFocusable(
                                                    shape = round,
                                                    selected = tuned,
                                                    showIdleBorder = true,
                                                    backgroundColor =
                                                        if (tuned) amber.copy(alpha = 0.14f)
                                                        else Color(0xFF0D131F),
                                                    onClick = {
                                                        onClose()
                                                        tune(ch)
                                                    },
                                                )
                                                .then(
                                                    if (tuned) Modifier.border(1.dp, amber.copy(alpha = 0.7f), round)
                                                    else Modifier
                                                )
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                        ) {
                                            Row(
                                                Modifier.fillMaxSize(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                GuideChannelBadge(ch, chCleaned, brokenImage, tuned, sizeDp = 42)
                                                Column(
                                                    Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    T(chCleaned.displayTitle, 15, true, cream, lines = 1)
                                                    val badge = chCleaned.qualityBadges.firstOrNull()
                                                    if (badge != null) {
                                                        T(badge, 11, true, amberHighlight, lines = 1)
                                                    } else if (tuned) {
                                                        T("Watching", 11, true, emeraldLive, lines = 1)
                                                    }
                                                }
                                                if (starred) {
                                                    T("★", 14, true, amber, lines = 1)
                                                }
                                            }
                                        }

                                        // Program timeline with vertical NOW line behind translucent dark-glass cards
                                        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                                            val rowWidth = maxWidth

                                            // Subtle 30-min slot dividers
                                            Row(Modifier.fillMaxSize()) {
                                                for (slot in 0 until 4) {
                                                    Box(
                                                        Modifier.weight(1f)
                                                            .fillMaxHeight()
                                                            .border(0.5.dp, Color(0x10FFFFFF))
                                                    )
                                                }
                                            }

                                            // Vertical amber NOW indicator line drawn beneath card text so titles stay 100% legible
                                            if (nowFraction != null) {
                                                Box(
                                                    Modifier.offset(x = rowWidth * nowFraction)
                                                        .width(2.dp)
                                                        .fillMaxHeight()
                                                        .background(amber.copy(alpha = 0.90f))
                                                )
                                            }

                                            Row(Modifier.fillMaxSize()) {
                                                timelineSlots.forEach { slot ->
                                                    val prog = slot.program
                                                    val isNow = !slot.isPlaceholder && now in slot.startMs until slot.endMs
                                                    val progFrac =
                                                        if (isNow) {
                                                            ((now - slot.startMs).toFloat() /
                                                                slot.durationMs.coerceAtLeast(1L).toFloat())
                                                                .coerceIn(0f, 1f)
                                                        } else null
                                                    val reminded =
                                                        !isNow && !slot.isPlaceholder && prog != null &&
                                                            GameReminderManager.isReminded(p, prog.label, prog.start)
                                                    Box(
                                                        Modifier.weight(slot.weightFraction.coerceAtLeast(0.01f))
                                                            .fillMaxHeight()
                                                            .padding(end = 6.dp)
                                                            .cinemaFocusable(
                                                                shape = RoundedCornerShape(12.dp),
                                                                selected = isNow,
                                                                showIdleBorder = true,
                                                                backgroundColor =
                                                                    when {
                                                                        isNow -> Color(0xD622190D)
                                                                        slot.isPlaceholder -> Color(0x990B101A)
                                                                        else -> Color(0xD00D131F)
                                                                    },
                                                                onClick = {
                                                                    if (!slot.isPlaceholder && prog != null && prog.start > System.currentTimeMillis()) {
                                                                        upcoming = ch to prog
                                                                    } else {
                                                                        onClose()
                                                                        tune(ch)
                                                                    }
                                                                },
                                                            )
                                                            .then(
                                                                if (isNow) {
                                                                    Modifier.border(
                                                                        1.dp,
                                                                        amber.copy(alpha = 0.55f),
                                                                        RoundedCornerShape(12.dp),
                                                                    )
                                                                } else Modifier
                                                            )
                                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                                    ) {
                                                        Column(
                                                            Modifier.fillMaxSize(),
                                                            verticalArrangement = Arrangement.SpaceBetween,
                                                        ) {
                                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                                Row(
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                                ) {
                                                                    if (isNow) {
                                                                        Box(
                                                                            Modifier.size(7.dp)
                                                                                .clip(CircleShape)
                                                                                .background(amber)
                                                                        )
                                                                    }
                                                                    T(
                                                                        slot.label,
                                                                        if (slot.isPlaceholder) 14 else 16,
                                                                        !slot.isPlaceholder,
                                                                        when {
                                                                            isNow -> cream
                                                                            slot.isPlaceholder -> textSecondary
                                                                            else -> Color(0xFFD6DFEB)
                                                                        },
                                                                        Modifier.weight(1f),
                                                                        lines = 1,
                                                                    )
                                                                    if (reminded) {
                                                                        MicroBadge("REMINDER", accent = true)
                                                                    }
                                                                }
                                                                T(
                                                                    "${timeFmt.format(Date(slot.startMs))} – ${timeFmt.format(Date(slot.endMs))}",
                                                                    13,
                                                                    false,
                                                                    if (isNow) amberHighlight else textSecondary,
                                                                    lines = 1,
                                                                )
                                                            }
                                                            if (progFrac != null) {
                                                                Box(
                                                                    Modifier.fillMaxWidth()
                                                                        .height(4.dp)
                                                                        .clip(pill)
                                                                        .background(glassLight)
                                                                ) {
                                                                    Box(
                                                                        Modifier.fillMaxHeight()
                                                                            .fillMaxWidth(progFrac)
                                                                            .clip(pill)
                                                                            .background(amber)
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }

                                            // Subtle top & bottom amber notch where NOW line meets the row edges
                                            if (nowFraction != null) {
                                                Box(
                                                    Modifier.offset(x = rowWidth * nowFraction - 1.dp)
                                                        .align(Alignment.TopStart)
                                                        .width(4.dp)
                                                        .height(4.dp)
                                                        .clip(CircleShape)
                                                        .background(amber)
                                                )
                                                Box(
                                                    Modifier.offset(x = rowWidth * nowFraction - 1.dp)
                                                        .align(Alignment.BottomStart)
                                                        .width(4.dp)
                                                        .height(4.dp)
                                                        .clip(CircleShape)
                                                        .background(amber)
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
}
