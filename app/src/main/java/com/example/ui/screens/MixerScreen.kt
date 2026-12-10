package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.AudioOutputDevice
import com.example.audio.AudioStreamKind
import com.example.audio.AudioStreamState
import com.example.data.preferences.UserPreferences
import com.example.data.update.UpdateCheckState
import com.example.shizuku.ShizukuAvailability
import com.example.shizuku.ShizukuEngineState
import com.example.ui.components.OutputDeviceChip
import com.example.ui.components.PixelVolumePillSlider
import com.example.ui.components.UpdateAvailableBanner

@Composable
fun MixerScreen(
    streams: List<AudioStreamState>,
    outputDevices: List<AudioOutputDevice>,
    shizukuState: ShizukuEngineState,
    preferences: UserPreferences,
    updateState: UpdateCheckState,
    updateBannerDismissed: Boolean,
    onVolumeChange: (AudioStreamKind, Int) -> Unit,
    onToggleMute: (AudioStreamKind) -> Unit,
    onAuthorizeShizuku: () -> Unit,
    onStartTrueSplit: () -> Unit,
    onStopTrueSplit: () -> Unit,
    onOpenRoutingTab: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onRefreshDevices: () -> Unit,
    onDownloadUpdate: (String) -> Unit,
    onDismissUpdateBanner: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sortedStreams = streams.sortedWith(
        compareByDescending<AudioStreamState> { it.isActivePlayback }
            .thenBy { it.kind.ordinal },
    )
    val activeCount = streams.count { it.isActivePlayback }
    val isSplitActive = shizukuState.availability == ShizukuAvailability.ACTIVE
    val mediaOutputDevices = outputDevices.filter { it.isMediaOutput }
    val connectedBt = mediaOutputDevices.firstOrNull { it.isBluetoothMedia }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (updateState is UpdateCheckState.UpdateAvailable && !updateBannerDismissed) {
            item(key = "update_banner") {
                UpdateAvailableBanner(
                    update = updateState,
                    onDownloadClick = { onDownloadUpdate(updateState.preferredUpdateUrl) },
                    onDismiss = onDismissUpdateBanner,
                )
            }
        }

        // Minimal Split Audio Hero Card
        item(key = "hero_split") {
            val containerBrush = if (isSplitActive) {
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.tertiaryContainer,
                        MaterialTheme.colorScheme.primaryContainer,
                    ),
                )
            } else {
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f),
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(containerBrush)
                    .padding(18.dp)
                    .testTag("hero_split_card"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSplitActive) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.primary,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isSplitActive) Icons.Rounded.CheckCircle else Icons.Rounded.Bolt,
                                contentDescription = "Split Audio status",
                                tint = if (isSplitActive) MaterialTheme.colorScheme.onTertiary
                                else MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when (shizukuState.availability) {
                                    ShizukuAvailability.ACTIVE -> "Split Audio On"
                                    ShizukuAvailability.READY -> "Split Audio Off"
                                    ShizukuAvailability.NEEDS_PERMISSION -> "Authorize Shizuku"
                                    ShizukuAvailability.NOT_RUNNING -> "Shizuku Off"
                                    ShizukuAvailability.NOT_INSTALLED -> "Shizuku Required"
                                    ShizukuAvailability.ERROR -> "Split Audio Error"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = when (shizukuState.availability) {
                                    ShizukuAvailability.ACTIVE -> shizukuState.activeRouteSummary
                                    ShizukuAvailability.READY -> when {
                                        !preferences.hasBluetoothAppSelected -> "No Bluetooth app selected"
                                        connectedBt == null -> "${preferences.bluetoothAppLabel} • No Bluetooth"
                                        else -> "${preferences.bluetoothAppLabel} → ${connectedBt.name}"
                                    }
                                    else -> shizukuState.lastDiagnosticMessage
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        when (shizukuState.availability) {
                            ShizukuAvailability.ACTIVE -> {
                                Button(
                                    onClick = onStopTrueSplit,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError,
                                    ),
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("mixer_stop_true_split_button"),
                                ) {
                                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Stop Split Audio")
                                }
                            }
                            ShizukuAvailability.READY, ShizukuAvailability.ERROR -> {
                                Button(
                                    onClick = if (preferences.hasBluetoothAppSelected) onStartTrueSplit else onOpenRoutingTab,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("mixer_start_true_split_button"),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (preferences.hasBluetoothAppSelected) "Enable Split Audio" else "Choose App")
                                }
                            }
                            ShizukuAvailability.NEEDS_PERMISSION -> {
                                Button(
                                    onClick = onAuthorizeShizuku,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("mixer_authorize_shizuku_button"),
                                ) {
                                    Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Authorize")
                                }
                            }
                            else -> {
                                FilledTonalButton(
                                    onClick = onOpenRoutingTab,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("mixer_open_routing_button"),
                                ) {
                                    Icon(Icons.Rounded.Route, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Routing")
                                }
                            }
                        }

                        if (shizukuState.availability == ShizukuAvailability.ACTIVE ||
                            shizukuState.availability == ShizukuAvailability.READY
                        ) {
                            FilledTonalButton(
                                onClick = onOpenRoutingTab,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("mixer_routing_shortcut_button"),
                            ) {
                                Icon(Icons.Rounded.Route, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        // Connected Outputs Strip
        item(key = "outputs_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Outputs",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefreshDevices,
                        modifier = Modifier.testTag("refresh_outputs_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh outputs",
                        )
                    }
                    FilledTonalButton(
                        onClick = onOpenBluetoothSettings,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("open_bt_settings_button"),
                    ) {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Bluetooth")
                    }
                }
            }
        }

        if (mediaOutputDevices.isNotEmpty()) {
            item(key = "outputs_row") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(mediaOutputDevices, key = { it.id }) { device ->
                        OutputDeviceChip(
                            device = device,
                            onClick = onOpenBluetoothSettings,
                        )
                    }
                }
            }
        }

        // Volume Sliders
        item(key = "streams_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Volumes",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (activeCount > 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = "$activeCount PLAYING",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        item(key = "streams_card") {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    sortedStreams.forEach { stream ->
                        PixelVolumePillSlider(
                            stream = stream,
                            hapticsEnabled = preferences.sliderHapticsEnabled,
                            onVolumeChange = { vol -> onVolumeChange(stream.kind, vol) },
                            onToggleMute = { onToggleMute(stream.kind) },
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
