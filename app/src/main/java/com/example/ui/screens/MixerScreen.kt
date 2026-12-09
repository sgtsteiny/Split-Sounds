package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.audio.AudioOutputDevice
import com.example.audio.AudioStreamKind
import com.example.audio.AudioStreamState
import com.example.audio.BridgeSessionState
import com.example.data.preferences.UserPreferences
import com.example.data.update.UpdateCheckState
import com.example.shizuku.ShizukuAvailability
import com.example.shizuku.ShizukuEngineState
import com.example.ui.components.BridgeGainPillSlider
import com.example.ui.components.OutputDeviceChip
import com.example.ui.components.PixelVolumePillSlider
import com.example.ui.components.UpdateAvailableBanner

@Composable
fun MixerScreen(
    streams: List<AudioStreamState>,
    outputDevices: List<AudioOutputDevice>,
    bridgeState: BridgeSessionState,
    shizukuState: ShizukuEngineState,
    preferences: UserPreferences,
    hasBluetoothPermission: Boolean,
    updateState: UpdateCheckState,
    updateBannerDismissed: Boolean,
    onVolumeChange: (AudioStreamKind, Int) -> Unit,
    onToggleMute: (AudioStreamKind) -> Unit,
    onBridgeGainChange: (Int) -> Unit,
    onSelectOutputDevice: (AudioOutputDevice) -> Unit,
    onStartBridge: () -> Unit,
    onStopBridge: () -> Unit,
    onStopTrueSplit: () -> Unit,
    onOpenRoutingTab: () -> Unit,
    onRequestPinTile: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onDismissSetupBanner: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenQuickPreviewSheet: () -> Unit,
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

        // Hero True Split / Capture Bridge Status Card
        item(key = "hero_bridge") {
            val isTrueSplitActive = shizukuState.availability == ShizukuAvailability.ACTIVE
            val isAnyActive = isTrueSplitActive || bridgeState.isRunning

            val containerBrush = if (isAnyActive) {
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.tertiaryContainer,
                        MaterialTheme.colorScheme.primaryContainer,
                    ),
                )
            } else {
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(containerBrush)
                    .padding(20.dp)
                    .testTag("hero_bridge_card"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isAnyActive) MaterialTheme.colorScheme.tertiary
                                        else MaterialTheme.colorScheme.primary,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (isTrueSplitActive) Icons.Rounded.Bolt else Icons.Rounded.GraphicEq,
                                    contentDescription = "Audio routing status",
                                    tint = if (isAnyActive) MaterialTheme.colorScheme.onTertiary
                                    else MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                            Column {
                                Text(
                                    text = when {
                                        isTrueSplitActive -> "True Split • Exclusive"
                                        bridgeState.isRunning && bridgeState.isUidIsolated -> "Mirror Bridge • Single UID"
                                        bridgeState.isRunning -> "Mirror Bridge Live"
                                        else -> "Mirror Bridge (Copies Audio)"
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = when {
                                        isTrueSplitActive -> shizukuState.activeRouteSummary
                                        bridgeState.isRunning -> "${bridgeState.sourceAppLabel} → ${bridgeState.targetDeviceName} (mirrors both outputs)"
                                        else -> "Target: ${bridgeState.targetDeviceName} • $activeCount active stream${if (activeCount == 1) "" else "s"}"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (!isTrueSplitActive) {
                        Surface(
                            onClick = onOpenRoutingTab,
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            modifier = Modifier.testTag("mixer_shizuku_status_chip"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = when (shizukuState.availability) {
                                        ShizukuAvailability.READY -> "Shizuku Ready • Tap for Exclusive True Split"
                                        ShizukuAvailability.NEEDS_PERMISSION -> "Shizuku Running • Tap to Authorize True Split"
                                        ShizukuAvailability.NOT_RUNNING -> "True Split Standby (Waiting for Shizuku Wi-Fi/USB)"
                                        ShizukuAvailability.NOT_INSTALLED -> "Want Exclusive Separation? Set up Shizuku in Routing"
                                        ShizukuAvailability.ERROR -> "True Split Needs Attention • Open Routing"
                                        ShizukuAvailability.ACTIVE -> "True Split Active"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = bridgeState.isRunning && !isTrueSplitActive) {
                        BridgeGainPillSlider(
                            gainPercent = bridgeState.gainPercent,
                            liveAudioLevel = bridgeState.liveAudioLevel,
                            targetDeviceName = bridgeState.targetDeviceName,
                            hapticsEnabled = preferences.sliderHapticsEnabled,
                            onGainChange = onBridgeGainChange,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        when {
                            isTrueSplitActive -> {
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
                                    Text("Stop True Split")
                                }
                            }
                            bridgeState.isRunning -> {
                                Button(
                                    onClick = onStopBridge,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError,
                                    ),
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("stop_bridge_button"),
                                ) {
                                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Stop Mirror")
                                }
                            }
                            else -> {
                                Button(
                                    onClick = onStartBridge,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("start_bridge_button"),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Start Mirror")
                                }
                            }
                        }

                        FilledTonalButton(
                            onClick = onOpenQuickPreviewSheet,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("open_tile_preview_button"),
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Tile View")
                        }
                    }
                }
            }
        }

        // Pixel Quick Settings Tile & Bluetooth Setup Banner
        if (!preferences.setupBannerDismissed) {
            item(key = "setup_banner") {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Pixel Dropdown Setup",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            IconButton(
                                onClick = onDismissSetupBanner,
                                modifier = Modifier.testTag("dismiss_setup_banner"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss setup card",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            text = "Pin the Split Sounds tile to your Quick Settings shade for instant floating volume sliders anywhere—no permanent notification needed.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onRequestPinTile,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("pin_quick_tile_button"),
                            ) {
                                Icon(Icons.Rounded.DashboardCustomize, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pin Quick Tile")
                            }
                            if (!hasBluetoothPermission) {
                                OutlinedButton(
                                    onClick = onRequestBluetoothPermission,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("grant_bluetooth_button"),
                                ) {
                                    Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("BT Names")
                                }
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
                Column {
                    Text(
                        text = "Output Targets",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Tap a device to set your Capture Bridge sink",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefreshDevices,
                        modifier = Modifier.testTag("refresh_outputs_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh audio outputs",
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
                        Text("Pair")
                    }
                }
            }
        }

        item(key = "outputs_row") {
            if (outputDevices.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No audio outputs reported yet. Tap Refresh or connect a Bluetooth device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(outputDevices, key = { it.id }) { device ->
                        OutputDeviceChip(
                            device = device,
                            onClick = { onSelectOutputDevice(device) },
                        )
                    }
                }
            }
        }

        // Active & System Audio Stream Sliders
        item(key = "streams_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Audio Stream Mixer",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Surface(
                    color = if (activeCount > 0) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = if (activeCount > 0) "$activeCount PLAYING" else "ALL STREAMS",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activeCount > 0) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        item(key = "streams_card") {
            Card(
                shape = RoundedCornerShape(28.dp),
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
