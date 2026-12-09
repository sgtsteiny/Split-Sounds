package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.AudioOutputDevice
import com.example.audio.BridgeSessionState
import com.example.audio.InstalledAudioApp
import com.example.data.local.AppRouteRuleEntity
import com.example.data.preferences.UserPreferences
import com.example.shizuku.ShizukuAvailability
import com.example.shizuku.ShizukuEngineState
import com.example.shizuku.ShizukuRoutingManager
import com.example.ui.SplitSoundsViewModel
import com.example.ui.components.ShizukuActivationAndMultiSoundSheet
import com.example.ui.components.ShizukuEngineHeroCard

@Composable
fun RoutingRulesScreen(
    preferences: UserPreferences,
    rules: List<AppRouteRuleEntity>,
    installedApps: List<InstalledAudioApp>,
    outputDevices: List<AudioOutputDevice>,
    bridgeState: BridgeSessionState,
    shizukuState: ShizukuEngineState,
    shizukuDiagnostics: String,
    onSelectBluetoothApp: (InstalledAudioApp) -> Unit,
    onToggleAutoMultiSound: (Boolean) -> Unit,
    onLaunchBridgeForApp: (String, String, String) -> Unit,
    onStopBridge: () -> Unit,
    onAuthorizeShizuku: () -> Unit,
    onStartTrueSplit: () -> Unit,
    onStopTrueSplit: () -> Unit,
    onToggleMultiSoundDirect: (String, String, Boolean) -> Unit,
    onRestoreAllMultiSound: () -> Unit,
    onRefreshShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onOpenTargetApp: (String) -> Unit,
    onRefreshApps: () -> Unit,
    onCopyCommand: (String, String) -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showBtAppPicker by remember { mutableStateOf(false) }
    var showMirrorAppPicker by remember { mutableStateOf(false) }
    var showActivationSheet by remember { mutableStateOf(false) }
    var mirrorFallbackExpanded by remember { mutableStateOf(false) }

    val connectedBluetooth = remember(outputDevices) {
        outputDevices.firstOrNull { it.isBluetooth }
    }
    val isExclusiveSplitActive = shizukuState.availability == ShizukuAvailability.ACTIVE

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Shizuku True Split Engine Hero Card
        item(key = "shizuku_engine_hero") {
            ShizukuEngineHeroCard(
                shizukuState = shizukuState,
                selectedBtAppLabel = preferences.bluetoothAppLabel,
                connectedBluetoothName = connectedBluetooth?.name,
                onAuthorizeShizuku = onAuthorizeShizuku,
                onStartTrueSplit = onStartTrueSplit,
                onStopTrueSplit = onStopTrueSplit,
                onRefreshShizuku = onRefreshShizuku,
                onOpenShizukuApp = onOpenShizukuApp,
                onInstallShizukuGitHub = { onOpenExternalUrl(ShizukuRoutingManager.SHIZUKU_GITHUB_URL) },
                onOpenActivationGuide = { showActivationSheet = true },
            )
        }

        // 2. Primary Separate App Sound Layout: 1 Bluetooth App + Everything Else on Phone Speakers
        item(key = "separate_app_sound_card") {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("separate_app_sound_card"),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Separate App Sound",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Pin one app to Bluetooth—all other phone audio plays on your Pixel speakers as if Bluetooth were not connected.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // Lane A: Selected Bluetooth Exclusive App -> Connected Bluetooth
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isExclusiveSplitActive) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.BluetoothAudio,
                                        contentDescription = "Bluetooth exclusive lane",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    Column {
                                        Text(
                                            text = "Bluetooth Exclusive App",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                        )
                                        Text(
                                            text = if (preferences.hasBluetoothAppSelected) {
                                                preferences.bluetoothAppLabel
                                            } else {
                                                "Tap Choose App (e.g. Spotify)"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = if (connectedBluetooth != null) {
                                                "→ Connected Bluetooth (${connectedBluetooth.name})"
                                            } else {
                                                "→ Connected Bluetooth (waiting for BT device)"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                        )
                                    }
                                }
                                if (preferences.hasBluetoothAppSelected) {
                                    IconButton(
                                        onClick = { onOpenTargetApp(preferences.bluetoothAppPackage) },
                                        modifier = Modifier.testTag("launch_selected_bt_app"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = "Open ${preferences.bluetoothAppLabel}",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                            }

                            FilledTonalButton(
                                onClick = {
                                    onRefreshApps()
                                    showBtAppPicker = true
                                },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("choose_bluetooth_app_button"),
                            ) {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (preferences.hasBluetoothAppSelected) "Change Bluetooth App" else "Choose Bluetooth App",
                                )
                            }
                        }
                    }

                    // Lane B: Everything Else -> Phone Speaker (Automatic)
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isExclusiveSplitActive) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speaker,
                                contentDescription = "Phone speaker default lane",
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "All Other Apps (Automatic)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                                Text(
                                    text = "TikTok, YouTube, Instagram, browser videos, and system media → Phone Speaker (silent on Bluetooth when Split Audio is active).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f),
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    // Multi-Sound Focus Protection Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column {
                                Text(
                                    text = "Keep ${preferences.bluetoothAppLabel.ifBlank { "Bluetooth App" }} Playing",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    text = "Automatically prevents TikTok & social apps from pausing your Bluetooth music (calls still pause normally).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = preferences.autoMultiSoundProtection,
                            onCheckedChange = onToggleAutoMultiSound,
                            modifier = Modifier.testTag("toggle_auto_multisound_switch"),
                        )
                    }

                    if (shizukuState.canApplyTrueSplit && shizukuState.multiSoundIgnoredPackages.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${shizukuState.multiSoundIgnoredPackages.size} app(s) set to Multi-Sound",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                            TextButton(onClick = onRestoreAllMultiSound) {
                                Text("Restore Default Focus")
                            }
                        }
                    }
                }
            }
        }

        // 3. Collapsible Legacy Mirror Bridge Fallback (honestly labeled)
        item(key = "mirror_fallback_section") {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { mirrorFallbackExpanded = !mirrorFallbackExpanded }
                            .testTag("toggle_mirror_fallback_section"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Fallback: Mirror Bridge (No Shizuku)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (bridgeState.isRunning) {
                                    "Active: copying ${bridgeState.sourceAppLabel} → ${bridgeState.targetDeviceName}"
                                } else {
                                    "Copies audio to Phone Speaker—cannot mute Bluetooth without Shizuku"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = if (mirrorFallbackExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "Expand mirror fallback",
                        )
                    }

                    AnimatedVisibility(visible = mirrorFallbackExpanded) {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Without Shizuku, Android's AudioPlaybackCapture API only mirrors an app's audio to a second speaker—it will still play over Bluetooth simultaneously.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (bridgeState.isRunning) {
                                    OutlinedButton(
                                        onClick = onStopBridge,
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                    ) {
                                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Stop Mirror Copy")
                                    }
                                } else {
                                    FilledTonalButton(
                                        onClick = {
                                            onRefreshApps()
                                            showMirrorAppPicker = true
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Mirror One App to Speaker")
                                    }
                                }
                            }
                            if (rules.isNotEmpty()) {
                                Text(
                                    text = "Saved legacy shortcuts: ${rules.joinToString(", ") { it.appLabel }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    if (showBtAppPicker) {
        AppPickerDialog(
            title = "Choose Bluetooth Exclusive App",
            subtitle = "This app will play ONLY on your connected Bluetooth device. Everything else will play on your Pixel speakers.",
            installedApps = installedApps,
            currentPackage = preferences.bluetoothAppPackage,
            confirmLabel = "Select App",
            onDismiss = { showBtAppPicker = false },
            onConfirm = { chosen ->
                onSelectBluetoothApp(chosen)
                showBtAppPicker = false
            },
        )
    }

    if (showMirrorAppPicker) {
        AppPickerDialog(
            title = "Mirror App to Phone Speaker",
            subtitle = "Copies this app's audio to your phone speaker (note: Bluetooth playback continues until Shizuku is enabled).",
            installedApps = installedApps,
            currentPackage = "",
            confirmLabel = "Start Mirror",
            onDismiss = { showMirrorAppPicker = false },
            onConfirm = { chosen ->
                showMirrorAppPicker = false
                onLaunchBridgeForApp(
                    chosen.label,
                    chosen.packageName,
                    SplitSoundsViewModel.TARGET_PHONE_SPEAKER,
                )
            },
        )
    }

    if (showActivationSheet) {
        ShizukuActivationAndMultiSoundSheet(
            shizukuState = shizukuState,
            diagnostics = shizukuDiagnostics,
            selectedBtAppPackage = preferences.bluetoothAppPackage,
            selectedBtAppLabel = preferences.bluetoothAppLabel,
            onDismiss = { showActivationSheet = false },
            onToggleMultiSoundDirect = onToggleMultiSoundDirect,
            onRestoreAllMultiSound = onRestoreAllMultiSound,
            onCopyCommand = onCopyCommand,
            onOpenDeveloperOptions = onOpenDeveloperOptions,
            onOpenExternalUrl = onOpenExternalUrl,
            onRefreshDiagnostics = onRefreshShizuku,
        )
    }
}

@Composable
private fun AppPickerDialog(
    title: String,
    subtitle: String,
    installedApps: List<InstalledAudioApp>,
    currentPackage: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (InstalledAudioApp) -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedApp by remember(installedApps, currentPackage) {
        mutableStateOf(
            installedApps.firstOrNull { it.packageName == currentPackage }
                ?: installedApps.firstOrNull { it.packageName == "com.spotify.music" }
                ?: installedApps.firstOrNull(),
        )
    }

    val filteredApps = remember(installedApps, searchQuery) {
        if (searchQuery.isBlank()) installedApps
        else installedApps.filter {
            it.label.contains(searchQuery, ignoreCase = true) ||
                it.packageName.contains(searchQuery, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search Spotify, YouTube Music, Podcasts...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_apps_input"),
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                ) {
                    if (filteredApps.isEmpty()) {
                        Text(
                            text = "No matching apps found.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    } else {
                        LazyColumn(contentPadding = PaddingValues(6.dp)) {
                            items(filteredApps, key = { it.packageName }) { app ->
                                val isSelected = selectedApp?.packageName == app.packageName
                                Surface(
                                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedApp = app },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (app.isMediaCategory) Icons.Rounded.MusicNote else Icons.Rounded.Apps,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = app.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { selectedApp?.let(onConfirm) },
                enabled = selectedApp != null,
                modifier = Modifier.testTag("confirm_pick_app_button"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
