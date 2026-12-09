package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.RingVolume
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.AudioOutputDevice
import com.example.audio.AudioOutputType
import com.example.audio.AudioStreamKind
import com.example.audio.AudioStreamState
import com.example.data.update.UpdateCheckState
import kotlin.math.roundToInt

fun streamIcon(kind: AudioStreamKind, muted: Boolean): ImageVector {
    if (muted) {
        return when (kind) {
            AudioStreamKind.NOTIFICATION -> Icons.Rounded.NotificationsOff
            else -> Icons.Rounded.VolumeOff
        }
    }
    return when (kind) {
        AudioStreamKind.MEDIA -> Icons.Rounded.MusicNote
        AudioStreamKind.NOTIFICATION -> Icons.Rounded.NotificationsActive
        AudioStreamKind.RING -> Icons.Rounded.RingVolume
        AudioStreamKind.ALARM -> Icons.Rounded.Alarm
        AudioStreamKind.VOICE_CALL -> Icons.Rounded.Call
        AudioStreamKind.ACCESSIBILITY -> Icons.Rounded.AccessibilityNew
    }
}

fun outputDeviceIcon(type: AudioOutputType): ImageVector = when (type) {
    AudioOutputType.BLUETOOTH_A2DP -> Icons.Rounded.BluetoothAudio
    AudioOutputType.BLE_HEADSET -> Icons.Rounded.Headphones
    AudioOutputType.BLUETOOTH_SCO -> Icons.Rounded.PhoneInTalk
    AudioOutputType.BUILTIN_SPEAKER -> Icons.Rounded.Speaker
    AudioOutputType.BUILTIN_EARPIECE -> Icons.Rounded.Call
    AudioOutputType.WIRED_AUDIO -> Icons.Rounded.Usb
    AudioOutputType.OTHER -> Icons.Rounded.Speaker
}

/**
 * Thick, Pixel-native Material You pill-shaped volume slider with embedded mute button,
 * live playback equalizer badge, exact percentage readout, and boundary haptic detents.
 */
@Composable
fun PixelVolumePillSlider(
    stream: AudioStreamState,
    hapticsEnabled: Boolean,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    var lastHapticVolume by remember { mutableIntStateOf(stream.currentVolume) }

    val animatedFraction by animateFloatAsState(
        targetValue = stream.fraction,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "slider_fraction",
    )

    val fillColor by animateColorAsState(
        targetValue = when {
            stream.isMuted -> MaterialTheme.colorScheme.surfaceVariant
            stream.isActivePlayback -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        },
        label = "slider_fill",
    )

    val iconTint by animateColorAsState(
        targetValue = if (stream.isMuted || animatedFraction < 0.16f) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onPrimary
        },
        label = "slider_icon_tint",
    )

    fun mapOffsetToVolume(x: Float) {
        val ratio = (x / trackWidthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val target = stream.minVolume + ((stream.maxVolume - stream.minVolume) * ratio).roundToInt()
        if (target != stream.currentVolume) {
            if (hapticsEnabled && (target == stream.minVolume || target == stream.maxVolume) && lastHapticVolume != target) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                lastHapticVolume = target
            }
            onVolumeChange(target)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("stream_slider_${stream.kind.name.lowercase()}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (compact) stream.kind.shortTitle else stream.kind.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (stream.isActivePlayback) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AnimatedEqualizerBars(
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(width = 14.dp, height = 10.dp),
                            )
                            Text(
                                text = "LIVE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                }
            }
            Text(
                text = if (stream.isMuted) "MUTED" else "${stream.percent}%",
                style = MaterialTheme.typography.labelMedium,
                color = if (stream.isActivePlayback && !stream.isMuted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        val pillHeight = if (compact) 48.dp else 52.dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(pillHeight)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(stream.kind, stream.maxVolume, stream.minVolume, hapticsEnabled) {
                    detectTapGestures { offset ->
                        mapOffsetToVolume(offset.x)
                    }
                }
                .pointerInput(stream.kind, stream.maxVolume, stream.minVolume, hapticsEnabled) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        mapOffsetToVolume(change.position.x)
                    }
                },
        ) {
            // Active fill capsule
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedFraction.coerceAtLeast(if (stream.isMuted) 0f else 0.12f))
                    .clip(RoundedCornerShape(999.dp))
                    .background(fillColor),
            )

            // Embedded 48dp touch-target mute toggle at start of capsule
            IconButton(
                onClick = {
                    if (hapticsEnabled) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    onToggleMute()
                },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(pillHeight)
                    .testTag("mute_button_${stream.kind.name.lowercase()}"),
            ) {
                Icon(
                    imageVector = streamIcon(stream.kind, stream.isMuted),
                    contentDescription = if (stream.isMuted) {
                        "Unmute ${stream.kind.title}"
                    } else {
                        "Mute ${stream.kind.title}"
                    },
                    tint = iconTint,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

/**
 * Dedicated Pixel Pill Slider for the live Audio Capture Bridge PCM Gain (0%–150%).
 */
@Composable
fun BridgeGainPillSlider(
    gainPercent: Int,
    liveAudioLevel: Float,
    targetDeviceName: String,
    hapticsEnabled: Boolean,
    onGainChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val fraction = (gainPercent / 150f).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "bridge_gain_fraction",
    )

    fun mapOffset(x: Float) {
        val ratio = (x / trackWidthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val next = (ratio * 150f).roundToInt()
        if (next != gainPercent) {
            if (hapticsEnabled && (next == 0 || next == 100 || next == 150)) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onGainChange(next)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = "Bridge → $targetDeviceName",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "${gainPercent}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f))
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(hapticsEnabled) {
                    detectTapGestures { mapOffset(it.x) }
                }
                .pointerInput(hapticsEnabled) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        mapOffset(change.position.x)
                    }
                }
                .testTag("bridge_gain_slider"),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedFraction.coerceAtLeast(0.12f))
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.tertiary),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "Bridge gain",
                    tint = MaterialTheme.colorScheme.onTertiary,
                    modifier = Modifier.size(20.dp),
                )
            }
            // Subtle live RMS meter overlay at right edge
            LiveAudioLevelMeter(
                level = liveAudioLevel,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 16.dp)
                    .size(width = 36.dp, height = 16.dp),
            )
        }
    }
}

@Composable
fun AnimatedEqualizerBars(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "eq")
    val bar1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
        label = "b1",
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(310, easing = LinearEasing), RepeatMode.Reverse),
        label = "b2",
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(510, easing = LinearEasing), RepeatMode.Reverse),
        label = "b3",
    )
    Canvas(modifier = modifier) {
        val barWidth = size.width / 5f
        val heights = listOf(bar1, bar2, bar3)
        heights.forEachIndexed { index, h ->
            val bh = (size.height * h).coerceAtLeast(2f)
            val x = index * (barWidth * 1.8f)
            drawRoundRect(
                color = color,
                topLeft = Offset(x, size.height - bh),
                size = Size(barWidth, bh),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
fun LiveAudioLevelMeter(
    level: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val animated by animateFloatAsState(
        targetValue = level.coerceIn(0.08f, 1f),
        animationSpec = tween(durationMillis = 90),
        label = "rms_meter",
    )
    Canvas(modifier = modifier) {
        val bars = 5
        val gap = 3.dp.toPx()
        val barWidth = (size.width - gap * (bars - 1)) / bars
        for (i in 0 until bars) {
            val weight = when (i) {
                2 -> 1.0f
                1, 3 -> 0.78f
                else -> 0.52f
            }
            val barH = (size.height * animated * weight).coerceAtLeast(3.dp.toPx())
            val x = i * (barWidth + gap)
            drawRoundRect(
                color = color,
                topLeft = Offset(x, (size.height - barH) / 2f),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
fun OutputDeviceChip(
    device: AudioOutputDevice,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = device.isBridgeTarget
    val bgColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    } else {
        Color.Transparent
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .border(1.dp, borderColor, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("output_chip_${device.id}"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = outputDeviceIcon(device.type),
                contentDescription = device.type.label,
                tint = contentColor,
                modifier = Modifier.size(18.dp),
            )
            Column {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (selected) "Selected Target" else device.type.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun UpdateAvailableBanner(
    update: UpdateCheckState.UpdateAvailable,
    onDownloadClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("update_available_banner"),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.tertiary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = "Update available",
                            tint = MaterialTheme.colorScheme.onTertiary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "Update Available • ${update.latestTag}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            text = update.releaseNotes.lineSequence().firstOrNull().orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("dismiss_update_banner"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss update banner",
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onDownloadClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("banner_download_update_button"),
            ) {
                Text("Download ${update.latestTag} from GitHub")
            }
        }
    }
}
