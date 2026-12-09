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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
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
import kotlin.math.roundToInt

@Composable
fun RoutingRulesScreen(
    rules: List<AppRouteRuleEntity>,
    installedApps: List<InstalledAudioApp>,
    outputDevices: List<AudioOutputDevice>,
    bridgeState: BridgeSessionState,
    onAddRule: (InstalledAudioApp, String, String, Int) -> Unit,
    onToggleRule: (AppRouteRuleEntity, Boolean) -> Unit,
    onDeleteRule: (AppRouteRuleEntity) -> Unit,
    onLaunchBridgeForRule: (AppRouteRuleEntity) -> Unit,
    onOpenTargetApp: (String) -> Unit,
    onRefreshApps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "routing_intro") {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = "How Pixel routing works",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "How Separate App Sound works on Pixel",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            text = "Save your favorite app-to-device pairs below. Tapping Route launches Android's Audio Playback Capture Bridge aimed directly at that Bluetooth device or phone speaker with its own volume slider.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f),
                        )
                    }
                }
            }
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
                            text = "Pair Spotify, YouTube Music, or Podcasts with a Bluetooth speaker or your phone speaker for one-tap capture bridging.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(rules, key = { it.id }) { rule ->
                val isActiveBridge = bridgeState.isRunning &&
                    bridgeState.sourceAppLabel.equals(rule.appLabel, ignoreCase = true)

                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isActiveBridge) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rule.appLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "→ ${rule.targetDeviceName} • Target Gain ${rule.targetVolumePercent}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                    imageVector = if (isActiveBridge) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (isActiveBridge) "Routing Active" else "Route Audio")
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
            outputDevices = outputDevices,
            onDismiss = { showAddDialog = false },
            onConfirm = { appItem, targetName, targetType, gain ->
                onAddRule(appItem, targetName, targetType, gain)
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun AddAppRouteDialog(
    installedApps: List<InstalledAudioApp>,
    outputDevices: List<AudioOutputDevice>,
    onDismiss: () -> Unit,
    onConfirm: (InstalledAudioApp, String, String, Int) -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedApp by remember { mutableStateOf<InstalledAudioApp?>(installedApps.firstOrNull()) }
    var selectedDeviceName by remember {
        mutableStateOf(
            outputDevices.firstOrNull { it.isBluetooth }?.name
                ?: outputDevices.firstOrNull()?.name
                ?: "Bluetooth",
        )
    }
    var selectedDeviceType by remember {
        mutableStateOf(
            outputDevices.firstOrNull { it.isBluetooth }?.type?.label
                ?: outputDevices.firstOrNull()?.type?.label
                ?: "Bluetooth Media",
        )
    }
    var targetVolume by remember { mutableFloatStateOf(85f) }

    val filteredApps = remember(installedApps, searchQuery) {
        if (searchQuery.isBlank()) installedApps
        else installedApps.filter {
            it.label.contains(searchQuery, ignoreCase = true) ||
                it.packageName.contains(searchQuery, ignoreCase = true)
        }
    }

    val deviceOptions = remember(outputDevices) {
        val list = outputDevices.map { it.name to it.type.label }.toMutableList()
        if (list.none { it.first.equals("Phone Speaker", ignoreCase = true) }) {
            list.add("Phone Speaker" to "Phone Speaker")
        }
        if (list.none { it.second.contains("Bluetooth", ignoreCase = true) }) {
            list.add("Any Connected Bluetooth" to "Bluetooth Media")
        }
        list.distinctBy { it.first }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add App Route") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search Spotify, YouTube, Podcasts...") },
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
                    text = "Preferred Output Device",
                    style = MaterialTheme.typography.labelLarge,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    deviceOptions.take(3).forEach { (name, typeLabel) ->
                        FilterChip(
                            selected = selectedDeviceName == name,
                            onClick = {
                                selectedDeviceName = name
                                selectedDeviceType = typeLabel
                            },
                            label = {
                                Text(
                                    text = name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Default Bridge Gain", style = MaterialTheme.typography.labelLarge)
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
                    onConfirm(chosen, selectedDeviceName, selectedDeviceType, targetVolume.roundToInt())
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
