package tv.lantern

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val recoveryCardBg = Color(0xFF0B0F17)
private val recoveryScrimBg = Color(0xB805070B)
private val recoverySecondaryBg = Color(0xFF141B29)
private val recoveryCardShape = RoundedCornerShape(20.dp)

/**
 * Dad-friendly 10-foot playback recovery overlay matching LanternTV's midnight-obsidian
 * and warm-amber cinema aesthetic. Uses static vector drawing with zero infinite animations.
 */
@Composable
fun PlaybackRecoveryOverlay(
    channelTitle: String = "",
    isLive: Boolean = true,
    isHandoffFailure: Boolean = false,
    statusMessage: String = "",
    backupChannel: Item? = null,
    cleanTitles: Boolean = true,
    onRetry: () -> Unit,
    onSwitchToBackup: ((Item) -> Unit)? = null,
    onBrowseChannels: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val compact = LocalConfiguration.current.screenWidthDp < 600
    val handoff = isHandoffFailure || statusMessage.startsWith("Check", ignoreCase = true)
    val retryFocusRequester = remember { FocusRequester() }
    val backdropInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(handoff, backupChannel?.id) {
        runCatching { retryFocusRequester.requestFocus() }
    }

    val cleanChannelName =
        remember(channelTitle, cleanTitles) {
            scrubTitle(channelTitle, enabled = cleanTitles).title.ifBlank { channelTitle.trim() }
        }
    val cleanBackupName =
        remember(backupChannel?.title, cleanTitles) {
            backupChannel?.let { b ->
                scrubTitle(b.title, enabled = cleanTitles).title.ifBlank { b.title.trim() }
            }
        }

    val headline =
        when {
            handoff -> "Check that the TV has stopped"
            isLive -> "This channel isn't responding"
            else -> "This video isn't responding"
        }

    val detail =
        when {
            handoff &&
                statusMessage.isNotBlank() &&
                !statusMessage.equals("Check that the TV has stopped.", ignoreCase = true) ->
                statusMessage
            handoff -> "Couldn't confirm the TV stopped. Stop playback on the TV, then tap Watch on tablet."
            statusMessage.isNotBlank() &&
                !statusMessage.equals("Can’t play this stream.", ignoreCase = true) &&
                !statusMessage.equals("Can't play this stream.", ignoreCase = true) ->
                statusMessage
            backupChannel != null ->
                "Try again, switch to a backup feed, or browse other channels."
            isLive ->
                "We couldn't load this stream right now. Try again or pick another channel."
            else ->
                "We couldn't load this video right now. Please try again."
        }

    val primaryCtaLabel = if (handoff) "Watch on tablet" else "Retry"

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(recoveryScrimBg)
                .clickable(
                    interactionSource = backdropInteraction,
                    indication = null,
                    onClick = {},
                )
                .padding(horizontal = if (compact) 18.dp else 32.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(min = 300.dp, max = 540.dp)
                    .fillMaxWidth()
                    .clip(recoveryCardShape)
                    .background(recoveryCardBg, recoveryCardShape)
                    .border(1.dp, glassBorder, recoveryCardShape)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (compact) 20.dp else 28.dp, vertical = if (compact) 20.dp else 26.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 18.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RecoverySignalBadge(isHandoff = handoff)
                if (cleanChannelName.isNotBlank()) {
                    Box(
                        modifier =
                            Modifier
                                .clip(pill)
                                .background(glassLight, pill)
                                .border(0.75.dp, glassBorder, pill)
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = cleanChannelName,
                            color = amberHighlight,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = headline,
                    color = cream,
                    fontSize = if (compact) 20.sp else 24.sp,
                    lineHeight = if (compact) 26.sp else 30.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = detail,
                    color = textSecondary,
                    fontSize = if (compact) 14.sp else 16.sp,
                    lineHeight = if (compact) 20.sp else 22.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RecoveryActionButton(
                    label = primaryCtaLabel,
                    primary = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(retryFocusRequester),
                    onClick = onRetry,
                )

                if (backupChannel != null && cleanBackupName != null && onSwitchToBackup != null) {
                    RecoveryActionButton(
                        label = "Switch to Backup: $cleanBackupName",
                        primary = false,
                        accentOutline = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onSwitchToBackup(backupChannel) },
                    )
                }

                if (isLive && !handoff && onBrowseChannels != null) {
                    RecoveryActionButton(
                        label = "Browse Channels",
                        primary = false,
                        accentOutline = false,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onBrowseChannels,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecoverySignalBadge(isHandoff: Boolean) {
    Box(
        modifier =
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(amber.copy(alpha = 0.14f), CircleShape)
                .border(1.dp, amber.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(22.dp)) {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round)
            if (isHandoff) {
                drawRoundRect(
                    color = amber,
                    topLeft = Offset(w * 0.12f, h * 0.20f),
                    size = Size(w * 0.76f, h * 0.50f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke,
                )
                drawLine(
                    color = amber,
                    start = Offset(w * 0.34f, h * 0.84f),
                    end = Offset(w * 0.66f, h * 0.84f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            } else {
                drawCircle(
                    color = amber,
                    radius = w * 0.42f,
                    center = Offset(w * 0.5f, h * 0.5f),
                    style = stroke,
                )
                drawLine(
                    color = amber,
                    start = Offset(w * 0.5f, h * 0.28f),
                    end = Offset(w * 0.5f, h * 0.54f),
                    strokeWidth = stroke.width * 1.1f,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = amber,
                    radius = w * 0.065f,
                    center = Offset(w * 0.5f, h * 0.72f),
                )
            }
        }
    }
}

@Composable
private fun RecoveryActionButton(
    label: String,
    primary: Boolean,
    accentOutline: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (primary) amber else recoverySecondaryBg
    val fg = if (primary) obsidian else cream
    Box(
        modifier =
            modifier
                .defaultMinSize(minHeight = 50.dp)
                .cinemaFocusable(
                    shape = round,
                    selected = primary,
                    showIdleBorder = !primary,
                    backgroundColor = bg,
                    onClick = onClick,
                )
                .then(
                    if (!primary && accentOutline) {
                        Modifier.border(1.dp, amber.copy(alpha = 0.48f), round)
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
