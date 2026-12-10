package com.example.ui.screens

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
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MusicNote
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
import com.example.audio.InstalledAudioApp
import com.example.data.preferences.UserPreferences
import com.example.shizuku.ShizukuAvailability
import com.example.shizuku.ShizukuEngineState
import com.example.shizuku.ShizukuRoutingManager
import com.example.ui.components.ShizukuDetailsSheet
import com.example.ui.components.ShizukuEngineHeroCard

@Composable
fun RoutingRulesScreen(
    preferences: UserPreferences,
    installedApps: List<InstalledAudioApp>,
    outputDevices: List<AudioOutputDevice>,
    shizukuState: ShizukuEngineState,
    shizukuDiagnostics: String,
    onSelectBluetoothApp: (InstalledAudioApp) -> Unit,
    onToggleAutoMultiSound: (Boolean) -> Unit,
    onAuthorizeShizuku: () -> Unit,
    onStartTrueSplit: () -> Unit,
    onStopTrueSplit: () -> Unit,
    onToggleMultiSoundDirect: (String, String, Boolean) -> Unit,
    onRestoreAllMultiSound: () -> Unit,
    onRefreshShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onOpenTargetApp: (String) -> Unit,
    onRefreshApps: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showBtAppPicker by remember { mutableStateOf(false) }
    var showDetailsSheet by remember { mutableStateOf(false) }

    val connectedBluetooth = remember(outputDevices) {
        outputDevices.firstOrNull { it.isBluetoothMedia }
    }
    val isExclusiveSplitActive = shizukuState.availability == ShizukuAvailability.ACTIVE

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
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
                onOpenDetails = { showDetailsSheet = true },
            )
        }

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
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Separate App Sound",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )

                    // Lane A: Bluetooth App -> Connected Bluetooth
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
                                        contentDescription = "Bluetooth app",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    Column {
                                        Text(
                                            text = "Bluetooth App",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                        )
                                        Text(
                                            text = if (preferences.hasBluetoothAppSelected) {
                                                preferences.bluetoothAppLabel
                                            } else {
                                                "Not selected"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = connectedBluetooth?.name ?: "No Bluetooth connected",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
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
                                Text(if (preferences.hasBluetoothAppSelected) "Change App" else "Choose App")
                            }
                        }
                    }

                    // Lane B: All Other Audio -> Phone Speaker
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
                                contentDescription = "Phone speaker",
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "All Other Audio",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                                Text(
                                    text = "Phone Speaker",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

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
                            Text(
                                text = "Keep ${preferences.bluetoothAppLabel.ifBlank { "Bluetooth App" }} Playing",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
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
                                text = "${shizukuState.multiSoundIgnoredPackages.size} Multi-Sound active",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                            TextButton(onClick = onRestoreAllMultiSound) {
                                Text("Reset Focus")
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
            title = "Bluetooth App",
            installedApps = installedApps,
            currentPackage = preferences.bluetoothAppPackage,
            onDismiss = { showBtAppPicker = false },
            onConfirm = { chosen ->
                onSelectBluetoothApp(chosen)
                showBtAppPicker = false
            },
        )
    }

    if (showDetailsSheet) {
        ShizukuDetailsSheet(
            shizukuState = shizukuState,
            diagnostics = shizukuDiagnostics,
            selectedBtAppPackage = preferences.bluetoothAppPackage,
            onDismiss = { showDetailsSheet = false },
            onToggleMultiSoundDirect = onToggleMultiSoundDirect,
            onRestoreAllMultiSound = onRestoreAllMultiSound,
            onOpenShizukuApp = onOpenShizukuApp,
            onOpenExternalUrl = onOpenExternalUrl,
            onRefreshDiagnostics = onRefreshShizuku,
        )
    }
}

@Composable
private fun AppPickerDialog(
    title: String,
    installedApps: List<InstalledAudioApp>,
    currentPackage: String,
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
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search apps") },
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
                            text = "No apps found.",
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
                Text("Select")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
