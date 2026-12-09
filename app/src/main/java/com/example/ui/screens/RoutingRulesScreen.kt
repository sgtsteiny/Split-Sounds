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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.ui.SplitSoundsViewModel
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
    onCopyCommand: (String, String) -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var multiSoundRuleTarget by remember { mutableStateOf<AppRouteRuleEntity?>(null) }
    var showMultiSoundSheet by remember { mutableStateOf(false) }

    val connectedBluetooth = remember(outputDevices) {
        outputDevices.firstOrNull { it.isBluetooth }
    }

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
                            text = "Single-App UID Capture & Pixel Routing",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            text = "Choose Connected Bluetooth or Phone Speaker per app. Split Sounds isolates capture strictly to that app's UID with zero self-echo. Note: on unrooted Pixels, Android copies the stream to the secondary output without detaching its primary Bluetooth stream.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f),
                        )
                    }
                }
            }
        }

        // Multi-Sound Focus Setup Card (No-Root Wireless Debugging / Shizuku Helper)
        item(key = "multi_sound_card") {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("multi_sound_setup_card"),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = "Multi-Sound simultaneous playback",
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Multi-Sound: Stop Apps Pausing Spotify",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Text(
                                text = "Allow TikTok & Spotify to play simultaneously using no-root Pixel Wireless Debugging (Shizuku/ADB).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f),
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            multiSoundRuleTarget = null
                            showMultiSoundSheet = true
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("open_multi_sound_setup_button"),
                    ) {
                        Icon(Icons.Rounded.DeveloperMode, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Multi-Sound Setup & Commands")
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
                            text = "Assign Spotify, TikTok, YouTube, or Podcasts to Connected Bluetooth or Phone Speaker for isolated single-app capture.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(rules, key = { it.id }) { rule ->
                val isActiveBridge = bridgeState.isRunning &&
                    (bridgeState.sourcePackageName == rule.packageName ||
                        bridgeState.sourceAppLabel.equals(rule.appLabel, ignoreCase = true))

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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = rule.appLabel,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isActiveBridge && bridgeState.isUidIsolated) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiary,
                                            shape = RoundedCornerShape(999.dp),
                                        ) {
                                            Text(
                                                text = "UID ISOLATED",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onTertiary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "→ $resolvedTargetLabel • Gain ${rule.targetVolumePercent}%",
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
                                onClick = {
                                    multiSoundRuleTarget = rule
                                    showMultiSoundSheet = true
                                },
                                modifier = Modifier.testTag("multi_sound_rule_${rule.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = "Multi-Sound command for ${rule.appLabel}",
                                    tint = MaterialTheme.colorScheme.primary,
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

    if (showMultiSoundSheet) {
        MultiSoundSetupSheet(
            focusedRule = multiSoundRuleTarget,
            allRules = rules,
            onDismiss = { showMultiSoundSheet = false },
            onCopyCommand = onCopyCommand,
            onOpenDeveloperOptions = onOpenDeveloperOptions,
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
                            "Uses whichever Bluetooth device is connected (now: $connectedBluetoothName)."
                        } else {
                            "Dynamically routes to whichever Bluetooth device is connected when activated."
                        }
                    } else {
                        "Routes captured app playback directly to your Pixel's built-in speaker."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MultiSoundSetupSheet(
    focusedRule: AppRouteRuleEntity?,
    allRules: List<AppRouteRuleEntity>,
    onDismiss: () -> Unit,
    onCopyCommand: (String, String) -> Unit,
    onOpenDeveloperOptions: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val targetApps: List<Pair<String, String>> = remember(focusedRule, allRules) {
        when {
            focusedRule != null -> listOf(focusedRule.appLabel to focusedRule.packageName)
            allRules.isNotEmpty() -> allRules.map { it.appLabel to it.packageName }.distinctBy { it.second }
            else -> listOf(
                "TikTok" to "com.zhiliaoapp.musically",
                "Spotify" to "com.spotify.music",
                "YouTube" to "com.google.android.youtube",
            )
        }
    }

    val batchIgnoreCmd = remember(targetApps) {
        targetApps.joinToString("\n") { (_, pkg) -> "cmd appops set $pkg TAKE_AUDIO_FOCUS ignore" }
    }
    val batchRestoreCmd = remember(targetApps) {
        targetApps.joinToString("\n") { (_, pkg) -> "cmd appops set $pkg TAKE_AUDIO_FOCUS allow" }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "ms_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Multi-Sound Focus Setup",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "No-root Pixel Wireless Debugging / Shizuku",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
            }

            item(key = "ms_why") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Why does TikTok pause Spotify?",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "When TikTok plays a video, it requests Android Audio Focus, telling Spotify to pause. Setting TAKE_AUDIO_FOCUS to ignore for TikTok (or Spotify) lets both play simultaneously—and survives app restarts with no root required.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "ms_commands") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = if (focusedRule != null) {
                                "Commands for ${focusedRule.appLabel}"
                            } else if (allRules.isNotEmpty()) {
                                "Commands for Your Saved App Routes"
                            } else {
                                "Example Commands (TikTok / Spotify / YouTube)"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )

                        targetApps.forEachIndexed { idx, (label, pkg) ->
                            if (idx > 0) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "$label ($pkg)",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "cmd appops set $pkg TAKE_AUDIO_FOCUS ignore",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(
                                        onClick = {
                                            onCopyCommand(
                                                "cmd appops set $pkg TAKE_AUDIO_FOCUS ignore",
                                                "Copied Multi-Sound command for $label",
                                            )
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Copy Enable")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onCopyCommand(
                                                "cmd appops set $pkg TAKE_AUDIO_FOCUS allow",
                                                "Copied restore command for $label",
                                            )
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text("Copy Reset")
                                    }
                                }
                            }
                        }

                        if (targetApps.size > 1) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = {
                                        onCopyCommand(batchIgnoreCmd, "Copied all Multi-Sound commands")
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("copy_all_multisound_button"),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Copy All Enable")
                                }
                                OutlinedButton(
                                    onClick = {
                                        onCopyCommand(batchRestoreCmd, "Copied all reset commands")
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Text("Reset All")
                                }
                            }
                        }
                    }
                }
            }

            item(key = "ms_steps") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "How to Run Directly on Your Pixel (No PC)",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "1. Open Developer Options below and enable Wireless debugging.\n" +
                                "2. Pair once with Shizuku (Play Store) or aSh / Termux Wireless ADB right on your Pixel.\n" +
                                "3. Open a shell (e.g. aShell or Termux via Shizuku) and paste the copied command.\n" +
                                "4. Force-stop & reopen TikTok/Spotify once—both will now play at the same time!",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        FilledTonalButton(
                            onClick = onOpenDeveloperOptions,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("open_developer_options_button"),
                        ) {
                            Icon(Icons.Rounded.DeveloperMode, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Open Developer Options")
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}
