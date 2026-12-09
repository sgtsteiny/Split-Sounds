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
import androidx.compose.material.icons.rounded.Download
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
import com.example.shizuku.ShizukuAvailability
import com.example.shizuku.ShizukuEngineState
import com.example.shizuku.ShizukuRoutingManager

@Composable
fun ShizukuEngineHeroCard(
    shizukuState: ShizukuEngineState,
    selectedBtAppLabel: String,
    connectedBluetoothName: String?,
    onAuthorizeShizuku: () -> Unit,
    onStartTrueSplit: () -> Unit,
    onStopTrueSplit: () -> Unit,
    onRefreshShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onInstallShizukuGitHub: () -> Unit,
    onOpenActivationGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasAppSelected = selectedBtAppLabel.isNotBlank()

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
        ShizukuAvailability.ACTIVE -> "Exclusive Split Active"
        ShizukuAvailability.READY -> "Exclusive Split Ready"
        ShizukuAvailability.NEEDS_PERMISSION -> "Authorize Shizuku"
        ShizukuAvailability.NOT_RUNNING -> "Waiting for Shizuku"
        ShizukuAvailability.NOT_INSTALLED -> "Install Shizuku (Android 16)"
        ShizukuAvailability.ERROR -> "Split Audio Engine Issue"
    }

    val subtitle = when (shizukuState.availability) {
        ShizukuAvailability.ACTIVE ->
            "${shizukuState.activeStrategyLabel}: ${shizukuState.activeRouteSummary}"
        ShizukuAvailability.READY -> {
            if (!hasAppSelected) {
                "Shizuku is connected! Choose your Bluetooth app below, then tap Enable Split Audio."
            } else if (connectedBluetoothName == null) {
                "Shizuku is connected! Connect a Bluetooth speaker/headphones to route $selectedBtAppLabel exclusively to Bluetooth."
            } else {
                "Ready to route ONLY $selectedBtAppLabel to $connectedBluetoothName and keep all other audio on your Pixel speakers."
            }
        }
        ShizukuAvailability.NEEDS_PERMISSION ->
            "Shizuku is running! Grant permission once so Split Sounds can move all other apps off Bluetooth without root."
        ShizukuAvailability.NOT_RUNNING ->
            "Stock Android 16 requires Shizuku to detach other apps off Bluetooth. Start Shizuku next time you're on any Wi-Fi or via USB cable."
        ShizukuAvailability.NOT_INSTALLED ->
            "Skip Google Play on Android 16 (Play's build is outdated). Install the latest Shizuku APK (v13.6.0+) directly from official GitHub Releases."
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
                            contentDescription = "Split Audio Engine status",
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
                                    ShizukuAvailability.ACTIVE -> "1 BT APP • OTHERS ON SPEAKER"
                                    ShizukuAvailability.READY -> "SHIZUKU CONNECTED"
                                    ShizukuAvailability.NEEDS_PERMISSION -> "PERMISSION NEEDED"
                                    ShizukuAvailability.NOT_RUNNING -> "STANDBY • NEEDS WIFI OR USB"
                                    ShizukuAvailability.NOT_INSTALLED -> "USE GITHUB APK FOR ANDROID 16"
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
                                Text("Stop Split Audio")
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
                                enabled = hasAppSelected,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("start_true_split_button"),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (hasAppSelected) "Enable Split Audio" else "Pick BT App Below",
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
                                Text("Info")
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
                                onClick = onInstallShizukuGitHub,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("install_shizuku_button"),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Shizuku GitHub APK")
                            }
                            FilledTonalButton(
                                onClick = onOpenActivationGuide,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("open_activation_guide_button"),
                            ) {
                                Text("Guide")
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
    selectedBtAppPackage: String,
    selectedBtAppLabel: String,
    onDismiss: () -> Unit,
    onToggleMultiSoundDirect: (String, String, Boolean) -> Unit,
    onRestoreAllMultiSound: () -> Unit,
    onCopyCommand: (String, String) -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onRefreshDiagnostics: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(Unit) {
        onRefreshDiagnostics()
    }

    val commonSocialApps = remember(selectedBtAppPackage) {
        listOf(
            "TikTok" to "com.zhiliaoapp.musically",
            "YouTube" to "com.google.android.youtube",
            "Instagram" to "com.instagram.android",
            "Reddit" to "com.reddit.frontpage",
            "Chrome" to "com.android.chrome",
        ).filter { it.second != selectedBtAppPackage }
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
                            text = "Android 16 Shizuku & Focus Guide",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "Exclusive Bluetooth Split Setup (No Root)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
            }

            // Android 16 Play Store Compatibility Warning + GitHub APK Download
            item(key = "android16_shizuku_fix") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Pixel Android 16 Fix: Use Shizuku GitHub APK",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Google Play's version of Shizuku is outdated and shows \"made for an older version of Android\" on Pixel Android 16. Uninstall any Play Store copy and install the latest v13.6.0+ APK directly from Shizuku's official GitHub Releases page instead.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Button(
                            onClick = { onOpenExternalUrl(ShizukuRoutingManager.SHIZUKU_GITHUB_URL) },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("download_shizuku_github_sheet_button"),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Open Official Shizuku GitHub Releases")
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
                            text = "Wireless Debugging works on any Wi-Fi network (even a hotspot without internet):\n" +
                                "1. Install the GitHub Shizuku APK above and open Shizuku.\n" +
                                "2. Connect briefly to any Wi-Fi, open Developer Options below, and turn on Wireless debugging.\n" +
                                "3. Pair Shizuku with the 6-digit code and tap Start. Once started, Shizuku stays running on cellular until your Pixel reboots!",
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
                                "2. Plug into any computer (open app.webadb.com in Chrome—no install needed) or another Android phone via USB-C.\n" +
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
                        FilledTonalButton(
                            onClick = {
                                onCopyCommand(
                                    ShizukuRoutingManager.SHIZUKU_USB_START_CMD,
                                    "Copied Shizuku USB start command",
                                )
                            },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy USB Start Command")
                        }
                    }
                }
            }

            // Multi-Sound Focus section (direct toggles if Shizuku is running, or copyable ADB commands)
            item(key = "multi_sound_section") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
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
                            Text(
                                text = "Multi-Sound Focus (${selectedBtAppLabel.ifBlank { "BT App" }} Never Pauses)",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            if (shizukuState.canApplyTrueSplit) {
                                TextButton(onClick = onRestoreAllMultiSound) {
                                    Text("Reset All")
                                }
                            }
                        }

                        commonSocialApps.forEachIndexed { idx, (label, pkg) ->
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
                                            text = if (isIgnored) "Won't pause ${selectedBtAppLabel.ifBlank { "Bluetooth audio" }}" else "Pauses other apps normally",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = isIgnored,
                                        onCheckedChange = { enable ->
                                            onToggleMultiSoundDirect(pkg, label, enable)
                                        },
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(text = label, style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            text = "cmd appops set $pkg TAKE_AUDIO_FOCUS ignore",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            onCopyCommand(
                                                "adb shell cmd appops set $pkg TAKE_AUDIO_FOCUS ignore",
                                                "Copied Multi-Sound command for $label",
                                            )
                                        },
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy command for $label")
                                    }
                                }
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
