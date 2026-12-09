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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.example.shizuku.ShizukuAvailability
import com.example.shizuku.ShizukuEngineState
import com.example.shizuku.ShizukuRoutingManager
import com.example.ui.SplitSoundsViewModel
import com.example.ui.components.ShizukuActivationAndMultiSoundSheet
import com.example.ui.components.ShizukuEngineHeroCard
import kotlin.math.roundToInt

@Composable
fun RoutingRulesScreen(
    rules: List<AppRouteRuleEntity>,
    installedApps: List<InstalledAudioApp>,
    outputDevices: List<AudioOutputDevice>,
    bridgeState: BridgeSessionState,
    shizukuState: ShizukuEngineState,
    shizukuDiagnostics: String,
    onAddRule: (InstalledAudioApp, String, String, Int) -> Unit,
    onToggleRule: (AppRouteRuleEntity, Boolean) -> Unit,
    onDeleteRule: (AppRouteRuleEntity) -> Unit,
    onLaunchBridgeForRule: (AppRouteRuleEntity) -> Unit,
    onAuthorizeShizuku: () -> Unit,
    onStartTrueSplit: () -> Unit,
    onStopTrueSplit: () -> Unit,
    onToggleMultiSoundDirect: (String, String, Boolean) -> Unit,
    onRefreshShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onOpenTargetApp: (String) -> Unit,
    onRefreshApps: () -> Unit,
    onCopyCommand: (String, String) -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var multiSoundRuleTarget by remember { mutableStateOf<AppRouteRuleEntity?>(null) }
    var showActivationSheet by remember { mutableStateOf(false) }

    val connectedBluetooth = remember(outputDevices) {
        outputDevices.firstOrNull { it.isBluetooth }
    }
    val enabledRulesCount = remember(rules) { rules.count { it.isEnabled } }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "shizuku_engine_hero") {
            ShizukuEngineHeroCard(
                shizukuState = shizukuState,
                enabledRulesCount = enabledRulesCount,
                onAuthorizeShizuku = onAuthorizeShizuku,
                onStartTrueSplit = onStartTrueSplit,
                onStopTrueSplit = onStopTrueSplit,
                onRefreshShizuku = onRefreshShizuku,
                onOpenShizukuApp = onOpenShizukuApp,
                onInstallShizuku = { onOpenExternalUrl(ShizukuRoutingManager.SHIZUKU_PLAY_STORE_URL) },
                onOpenActivationGuide = {
                    multiSoundRuleTarget = null
                    showActivationSheet = true
                },
            )
        }

        item(key = "add_rule_row") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Saved App Routes (${rules.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Button(
                    onClick = {
                        onRefreshApps()
                        showAddDialog = true
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("add_app_route_button"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add App Route")
                }
            }
        }

        if (rules.isEmpty()) {
            item(key = "empty_rules") {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp),
                        )
                        Text(
                            text = "No app routes saved yet",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Assign Spotify to Connected Bluetooth and TikTok to Phone Speaker. When Shizuku is active, True Split routes each app exclusively with zero bleed.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(rules, key = { it.id }) { rule ->
                val isTrueSplitActive = shizukuState.availability == ShizukuAvailability.ACTIVE &&
                    shizukuState.activeRoutePackages.contains(rule.packageName)
                val isMirrorBridgeActive = bridgeState.isRunning &&
                    (bridgeState.sourcePackageName == rule.packageName ||
                        bridgeState.sourceAppLabel.equals(rule.appLabel, ignoreCase = true))
                val isMultiSoundEnabled = shizukuState.multiSoundIgnoredPackages.contains(rule.packageName)

                val isBtRule = rule.targetDeviceName.equals(SplitSoundsViewModel.TARGET_CONNECTED_BLUETOOTH, ignoreCase = true) ||
                    rule.targetDeviceType.contains("Bluetooth", ignoreCase = true)

                val resolvedTargetLabel = if (isBtRule) {
                    if (connectedBluetooth != null) {
                        "Connected Bluetooth (${connectedBluetooth.name})"
                    } else {
                        "Connected Bluetooth (none connected)"
                    }
                } else {
                    SplitSoundsViewModel.TARGET_PHONE_SPEAKER
                }

                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = when {
                            isTrueSplitActive -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.8f)
                            isMirrorBridgeActive -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            else -> MaterialTheme.colorScheme.surfaceContainer
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("route_rule_card_${rule.id}"),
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
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = rule.appLabel,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isTrueSplitActive) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiary,
                                            shape = RoundedCornerShape(999.dp),
                                        ) {
                                            Text(
                                                text = "TRUE SPLIT",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onTertiary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    } else if (isMirrorBridgeActive) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = RoundedCornerShape(999.dp),
                                        ) {
                                            Text(
                                                text = "MIRROR COPY",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    if (isMultiSoundEnabled) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(999.dp),
                                        ) {
                                            Text(
                                                text = "MULTI-SOUND",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "→ $resolvedTargetLabel • Bridge Gain ${rule.targetVolumePercent}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Switch(
                                checked = rule.isEnabled,
                                onCheckedChange = { onToggleRule(rule, it) },
                                modifier = Modifier.testTag("toggle_rule_${rule.id}"),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (shizukuState.canApplyTrueSplit) {
                                FilledTonalButton(
                                    onClick = { onStartTrueSplit() },
                                    enabled = rule.isEnabled,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("activate_rule_truesplit_${rule.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isTrueSplitActive) "Exclusive Active" else "Apply True Split")
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = { onLaunchBridgeForRule(rule) },
                                    enabled = rule.isEnabled,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("activate_rule_bridge_${rule.id}"),
                                ) {
                                    Icon(
                                        imageVector = if (isMirrorBridgeActive) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isMirrorBridgeActive) "Mirroring Audio" else "Mirror Copy")
                                }
                            }

                            IconButton(
                                onClick = {
                                    if (shizukuState.canApplyTrueSplit) {
                                        onToggleMultiSoundDirect(rule.packageName, rule.appLabel, !isMultiSoundEnabled)
                                    } else {
                                        multiSoundRuleTarget = rule
                                        showActivationSheet = true
                                    }
                                },
                                modifier = Modifier.testTag("multi_sound_rule_${rule.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = if (shizukuState.canApplyTrueSplit) {
                                        "Toggle Multi-Sound focus for ${rule.appLabel}"
                                    } else {
                                        "Multi-Sound setup for ${rule.appLabel}"
                                    },
                                    tint = if (isMultiSoundEnabled) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                )
                            }

                            IconButton(
                                onClick = { onOpenTargetApp(rule.packageName) },
                                modifier = Modifier.testTag("launch_app_${rule.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "Open ${rule.appLabel}",
                                )
                            }

                            IconButton(
                                onClick = { onDeleteRule(rule) },
                                modifier = Modifier.testTag("delete_rule_${rule.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete ${rule.appLabel} route",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    if (showAddDialog) {
        AddAppRouteDialog(
            installedApps = installedApps,
            connectedBluetoothName = connectedBluetooth?.name,
            onDismiss = { showAddDialog = false },
            onConfirm = { appItem, targetName, targetType, gain ->
                onAddRule(appItem, targetName, targetType, gain)
                showAddDialog = false
            },
        )
    }

    if (showActivationSheet) {
        ShizukuActivationAndMultiSoundSheet(
            shizukuState = shizukuState,
            diagnostics = shizukuDiagnostics,
            focusedRule = multiSoundRuleTarget,
            allRules = rules,
            onDismiss = { showActivationSheet = false },
            onToggleMultiSoundDirect = onToggleMultiSoundDirect,
            onCopyCommand = onCopyCommand,
            onOpenDeveloperOptions = onOpenDeveloperOptions,
            onOpenExternalUrl = onOpenExternalUrl,
            onRefreshDiagnostics = onRefreshShizuku,
        )
    }
}

@Composable
private fun AddAppRouteDialog(
    installedApps: List<InstalledAudioApp>,
    connectedBluetoothName: String?,
    onDismiss: () -> Unit,
    onConfirm: (InstalledAudioApp, String, String, Int) -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedApp by remember { mutableStateOf<InstalledAudioApp?>(installedApps.firstOrNull()) }
    var useConnectedBluetooth by remember { mutableStateOf(true) }
    var targetVolume by remember { mutableFloatStateOf(85f) }

    val filteredApps = remember(installedApps, searchQuery) {
        if (searchQuery.isBlank()) installedApps
        else installedApps.filter {
            it.label.contains(searchQuery, ignoreCase = true) ||
                it.packageName.contains(searchQuery, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add App Route") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search Spotify, TikTok, YouTube...") },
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
                        .heightIn(max = 180.dp),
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

                Text(
                    text = "Route Audio Destination",
                    style = MaterialTheme.typography.labelLarge,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = useConnectedBluetooth,
                        onClick = { useConnectedBluetooth = true },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.BluetoothAudio,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text("Connected BT", maxLines = 1) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("target_chip_connected_bt"),
                    )
                    FilterChip(
                        selected = !useConnectedBluetooth,
                        onClick = { useConnectedBluetooth = false },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Speaker,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text("Speaker", maxLines = 1) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("target_chip_phone_speaker"),
                    )
                }

                Text(
                    text = if (useConnectedBluetooth) {
                        if (connectedBluetoothName != null) {
                            "Dynamically routes to whichever Bluetooth device is connected (now: $connectedBluetoothName)."
                        } else {
                            "Dynamically routes to whichever Bluetooth device is connected when activated."
                        }
                    } else {
                        "Routes app audio directly to your Pixel's built-in speaker."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Mirror Bridge Default Gain", style = MaterialTheme.typography.labelLarge)
                        Text("${targetVolume.roundToInt()}%", style = MaterialTheme.typography.labelMedium)
                    }
                    Slider(
                        value = targetVolume,
                        onValueChange = { targetVolume = it },
                        valueRange = 10f..100f,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val chosen = selectedApp ?: return@Button
                    val targetName = if (useConnectedBluetooth) {
                        SplitSoundsViewModel.TARGET_CONNECTED_BLUETOOTH
                    } else {
                        SplitSoundsViewModel.TARGET_PHONE_SPEAKER
                    }
                    val targetType = if (useConnectedBluetooth) "Bluetooth" else "Phone Speaker"
                    onConfirm(chosen, targetName, targetType, targetVolume.roundToInt())
                },
                enabled = selectedApp != null,
                modifier = Modifier.testTag("confirm_add_route_button"),
            ) {
                Text("Save Route")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
