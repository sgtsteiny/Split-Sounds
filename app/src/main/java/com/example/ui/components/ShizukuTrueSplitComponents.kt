package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.AppRouteRuleEntity
import com.example.shizuku.ShizukuAvailability
import com.example.shizuku.ShizukuEngineState
import com.example.shizuku.ShizukuRoutingManager

@Composable
fun ShizukuEngineHeroCard(
    shizukuState: ShizukuEngineState,
    enabledRulesCount: Int,
    onAuthorizeShizuku: () -> Unit,
    onStartTrueSplit: () -> Unit,
    onStopTrueSplit: () -> Unit,
    onRefreshShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onInstallShizuku: () -> Unit,
    onOpenActivationGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val brush = when (shizukuState.availability) {
        ShizukuAvailability.ACTIVE -> Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.tertiaryContainer,
                MaterialTheme.colorScheme.primaryContainer,
            ),
        )
        ShizukuAvailability.READY, ShizukuAvailability.NEEDS_PERMISSION -> Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        )
        ShizukuAvailability.ERROR -> Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        )
        ShizukuAvailability.NOT_INSTALLED, ShizukuAvailability.NOT_RUNNING -> Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        )
    }

    val badgeColor = when (shizukuState.availability) {
        ShizukuAvailability.ACTIVE -> MaterialTheme.colorScheme.tertiary
        ShizukuAvailability.READY, ShizukuAvailability.NEEDS_PERMISSION -> MaterialTheme.colorScheme.primary
        ShizukuAvailability.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
    }

    val badgeOnColor = when (shizukuState.availability) {
        ShizukuAvailability.ACTIVE -> MaterialTheme.colorScheme.onTertiary
        ShizukuAvailability.READY, ShizukuAvailability.NEEDS_PERMISSION -> MaterialTheme.colorScheme.onPrimary
        ShizukuAvailability.ERROR -> MaterialTheme.colorScheme.onError
        else -> MaterialTheme.colorScheme.onSecondary
    }

    val title = when (shizukuState.availability) {
        ShizukuAvailability.ACTIVE -> "True Split Active"
        ShizukuAvailability.READY -> "True Split Engine Ready"
        ShizukuAvailability.NEEDS_PERMISSION -> "Authorize Shizuku"
        ShizukuAvailability.NOT_RUNNING -> "Waiting for Shizuku"
        ShizukuAvailability.NOT_INSTALLED -> "True Split Engine (Shizuku)"
        ShizukuAvailability.ERROR -> "True Split Engine Issue"
    }

    val subtitle = when (shizukuState.availability) {
        ShizukuAvailability.ACTIVE ->
            "Exclusive routing (${shizukuState.activeStrategyLabel}): ${shizukuState.activeRouteSummary}"
        ShizukuAvailability.READY ->
            "Shizuku connected. Tap Start True Split to isolate $enabledRulesCount enabled app route${if (enabledRulesCount == 1) "" else "s"} exclusively with zero cross-bleed."
        ShizukuAvailability.NEEDS_PERMISSION ->
            "Shizuku is running! Grant permission once so Split Sounds can separate app audio exclusively without root."
        ShizukuAvailability.NOT_RUNNING ->
            "Cellular-only standby: standard Capture Bridge only copies audio to both outputs. Start Shizuku next time you're on any Wi-Fi or via USB cable to unlock exclusive separation."
        ShizukuAvailability.NOT_INSTALLED ->
            "Install Shizuku to unlock exclusive Separate App Sound on your Pixel (Spotify only on Bluetooth, TikTok only on Phone Speaker) with no root."
        ShizukuAvailability.ERROR ->
            shizukuState.lastDiagnosticMessage
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(brush)
            .padding(18.dp)
            .testTag("shizuku_engine_hero_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(badgeColor),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = when (shizukuState.availability) {
                                ShizukuAvailability.ACTIVE -> Icons.Rounded.CheckCircle
                                ShizukuAvailability.ERROR -> Icons.Rounded.ErrorOutline
                                ShizukuAvailability.NEEDS_PERMISSION -> Icons.Rounded.Security
                                else -> Icons.Rounded.Bolt
                            },
                            contentDescription = "True Split Engine status",
                            tint = badgeOnColor,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Surface(
                            color = badgeColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = when (shizukuState.availability) {
                                    ShizukuAvailability.ACTIVE -> "EXCLUSIVE • ZERO BLEED"
                                    ShizukuAvailability.READY -> "SHIZUKU CONNECTED"
                                    ShizukuAvailability.NEEDS_PERMISSION -> "PERMISSION NEEDED"
                                    ShizukuAvailability.NOT_RUNNING -> "STANDBY • NO WIFI/USB YET"
                                    ShizukuAvailability.NOT_INSTALLED -> "SHIZUKU NOT INSTALLED"
                                    ShizukuAvailability.ERROR -> "CHECK DIAGNOSTICS"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onRefreshShizuku,
                    modifier = Modifier.testTag("refresh_shizuku_status_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh Shizuku status",
                    )
                }
            }

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            AnimatedVisibility(visible = true) {
                when (shizukuState.availability) {
                    ShizukuAvailability.ACTIVE -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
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
                                    .testTag("stop_true_split_button"),
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Stop True Split")
                            }
                            FilledTonalButton(
                                onClick = onStartTrueSplit,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("reapply_true_split_button"),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Re-Sync")
                            }
                        }
                    }

                    ShizukuAvailability.READY, ShizukuAvailability.ERROR -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onStartTrueSplit,
                                enabled = enabledRulesCount > 0,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("start_true_split_button"),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (enabledRulesCount > 0) "Start True Split" else "Add a Route First",
                                )
                            }
                            FilledTonalButton(
                                onClick = onOpenActivationGuide,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("open_shizuku_diagnostics_button"),
                            ) {
                                Icon(Icons.Rounded.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Focus & Info")
                            }
                        }
                    }

                    ShizukuAvailability.NEEDS_PERMISSION -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onAuthorizeShizuku,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("authorize_shizuku_button"),
                            ) {
                                Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Authorize Split Sounds")
                            }
                            FilledTonalButton(
                                onClick = onOpenActivationGuide,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.height(48.dp),
                            ) {
                                Text("Guide")
                            }
                        }
                    }

                    ShizukuAvailability.NOT_RUNNING -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onOpenActivationGuide,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("open_activation_guide_button"),
                            ) {
                                Icon(Icons.Rounded.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Activate (Wi-Fi / USB)")
                            }
                            OutlinedButton(
                                onClick = onOpenShizukuApp,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("open_shizuku_app_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Shizuku")
                            }
                        }
                    }

                    ShizukuAvailability.NOT_INSTALLED -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onInstallShizuku,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("install_shizuku_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Get Shizuku")
                            }
                            FilledTonalButton(
                                onClick = onOpenActivationGuide,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("open_activation_guide_button"),
                            ) {
                                Text("How It Works")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShizukuActivationAndMultiSoundSheet(
    shizukuState: ShizukuEngineState,
    diagnostics: String,
    focusedRule: AppRouteRuleEntity?,
    allRules: List<AppRouteRuleEntity>,
    onDismiss: () -> Unit,
    onToggleMultiSoundDirect: (String, String, Boolean) -> Unit,
    onCopyCommand: (String, String) -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onRefreshDiagnostics: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(Unit) {
        onRefreshDiagnostics()
    }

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
            item(key = "sheet_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "True Split & Multi-Sound Setup",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "Shizuku Activation (Wi-Fi or USB) & Audio Focus",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
            }

            // Direct Multi-Sound toggles when Shizuku is running, or copyable ADB commands when offline
            item(key = "multi_sound_section") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = if (shizukuState.canApplyTrueSplit) {
                                "One-Tap Multi-Sound (Stop Auto-Pause)"
                            } else {
                                "Multi-Sound Focus (Stop TikTok Pausing Spotify)"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = if (shizukuState.canApplyTrueSplit) {
                                "Toggle below to let apps play together without pausing Spotify. Force-stop & reopen an app once after toggling."
                            } else {
                                "Once Shizuku is running, Split Sounds applies this automatically with one tap. You can also run these commands once via USB ADB—they stay permanent even after rebooting."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        targetApps.forEachIndexed { idx, (label, pkg) ->
                            if (idx > 0) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            }
                            if (shizukuState.canApplyTrueSplit) {
                                val isIgnored = shizukuState.multiSoundIgnoredPackages.contains(pkg)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(text = label, style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            text = if (isIgnored) "Simultaneous playback enabled" else "Default Android focus (pauses other apps)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = isIgnored,
                                        onCheckedChange = { enable ->
                                            onToggleMultiSoundDirect(pkg, label, enable)
                                        },
                                        modifier = Modifier.testTag("direct_multisound_switch_$pkg"),
                                    )
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(text = "$label ($pkg)", style = MaterialTheme.typography.labelLarge)
                                    Surface(
                                        color = MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "adb shell cmd appops set $pkg TAKE_AUDIO_FOCUS ignore",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(10.dp),
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = {
                                                onCopyCommand(
                                                    "adb shell cmd appops set $pkg TAKE_AUDIO_FOCUS ignore",
                                                    "Copied USB ADB Multi-Sound command for $label",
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
                                                    "adb shell cmd appops set $pkg TAKE_AUDIO_FOCUS allow",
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
                        }
                    }
                }
            }

            // Path A: Next time near any Wi-Fi
            item(key = "path_wifi") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "Path A: Next Time Near Any Wi-Fi (Phone Only)",
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                        Text(
                            text = "Android's Wireless Debugging requires any Wi-Fi connection (even without internet—like a friend's hotspot or café Wi-Fi):\n" +
                                "1. Install & open Shizuku from Play Store or GitHub.\n" +
                                "2. Connect briefly to any Wi-Fi, open Developer Options below, and turn on Wireless debugging.\n" +
                                "3. Tap Pairing in Shizuku, enter the 6-digit code, and tap Start. You can leave Wi-Fi afterward—Shizuku stays running on cellular until reboot!",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Path B: No Wi-Fi needed via USB cable
            item(key = "path_usb") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Text(
                                text = "Path B: Zero Wi-Fi via USB Cable (PC or 2nd Phone)",
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                        Text(
                            text = "1. Turn on USB debugging in Developer Options below.\n" +
                                "2. Plug into any computer (no software install needed—open app.webadb.com in Chrome) or another Android phone via USB-C.\n" +
                                "3. Run this single command to start Shizuku immediately:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = ShizukuRoutingManager.SHIZUKU_USB_START_CMD,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    onCopyCommand(
                                        ShizukuRoutingManager.SHIZUKU_USB_START_CMD,
                                        "Copied Shizuku USB start command",
                                    )
                                },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy USB Command")
                            }
                            OutlinedButton(
                                onClick = { onOpenExternalUrl(ShizukuRoutingManager.SHIZUKU_PLAY_STORE_URL) },
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text("Shizuku App")
                            }
                        }
                    }
                }
            }

            // Live Diagnostics + Developer Options button
            item(key = "live_diagnostics") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Live Shizuku Diagnostics",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            IconButton(onClick = onRefreshDiagnostics) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh diagnostics")
                            }
                        }
                        Text(
                            text = diagnostics.ifBlank { shizukuState.lastDiagnosticMessage },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(2.dp))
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
