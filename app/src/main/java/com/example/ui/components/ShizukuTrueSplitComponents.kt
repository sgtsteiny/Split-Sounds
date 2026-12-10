package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.shizuku.ShizukuAvailability
import com.example.shizuku.ShizukuEngineState
import com.example.shizuku.ShizukuRoutingManager
import kotlinx.coroutines.delay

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
    onOpenDetails: () -> Unit,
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
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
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
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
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
        ShizukuAvailability.ACTIVE -> "Split Audio On"
        ShizukuAvailability.READY -> "Split Audio Ready"
        ShizukuAvailability.NEEDS_PERMISSION -> "Authorize Shizuku"
        ShizukuAvailability.NOT_RUNNING -> "Shizuku Not Running"
        ShizukuAvailability.NOT_INSTALLED -> "Shizuku Required"
        ShizukuAvailability.ERROR -> "Split Audio Error"
    }

    val subtitle = when (shizukuState.availability) {
        ShizukuAvailability.ACTIVE -> shizukuState.activeRouteSummary
        ShizukuAvailability.READY -> when {
            !hasAppSelected -> "Select a Bluetooth app below"
            connectedBluetoothName == null -> "Waiting for Bluetooth"
            else -> "$selectedBtAppLabel → $connectedBluetoothName"
        }
        ShizukuAvailability.NEEDS_PERMISSION -> "Shizuku running"
        ShizukuAvailability.NOT_RUNNING -> "Open Shizuku to start"
        ShizukuAvailability.NOT_INSTALLED -> "Install Shizuku APK"
        ShizukuAvailability.ERROR -> shizukuState.lastDiagnosticMessage
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(brush)
            .padding(18.dp)
            .testTag("shizuku_engine_hero_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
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
                            contentDescription = title,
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
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefreshShizuku,
                        modifier = Modifier.testTag("refresh_shizuku_status_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh Shizuku",
                        )
                    }
                    IconButton(
                        onClick = onOpenDetails,
                        modifier = Modifier.testTag("open_shizuku_diagnostics_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Shizuku details",
                        )
                    }
                }
            }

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
                    Button(
                        onClick = onStartTrueSplit,
                        enabled = hasAppSelected,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("start_true_split_button"),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (hasAppSelected) "Enable Split Audio" else "Choose Bluetooth App")
                    }
                }

                ShizukuAvailability.NEEDS_PERMISSION -> {
                    Button(
                        onClick = onAuthorizeShizuku,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("authorize_shizuku_button"),
                    ) {
                        Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Authorize Shizuku")
                    }
                }

                ShizukuAvailability.NOT_RUNNING -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onOpenShizukuApp,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("open_shizuku_app_button"),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Shizuku")
                        }
                        OutlinedButton(
                            onClick = onRefreshShizuku,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text("Refresh")
                        }
                    }
                }

                ShizukuAvailability.NOT_INSTALLED -> {
                    Button(
                        onClick = onInstallShizukuGitHub,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("install_shizuku_button"),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Get Shizuku APK")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShizukuDetailsSheet(
    shizukuState: ShizukuEngineState,
    diagnostics: String,
    selectedBtAppPackage: String,
    onDismiss: () -> Unit,
    onToggleMultiSoundDirect: (String, String, Boolean) -> Unit,
    onRestoreAllMultiSound: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onRefreshDiagnostics: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    var copiedDiagnostics by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onRefreshDiagnostics()
    }

    LaunchedEffect(copiedDiagnostics) {
        if (copiedDiagnostics) {
            delay(2_000L)
            copiedDiagnostics = false
        }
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
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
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
                    Text(
                        text = "Shizuku & Multi-Sound",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
            }

            if (shizukuState.canApplyTrueSplit) {
                item(key = "multi_sound_section") {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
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
                                    text = "Multi-Sound Focus",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                TextButton(onClick = onRestoreAllMultiSound) {
                                    Text("Reset All")
                                }
                            }

                            commonSocialApps.forEachIndexed { idx, (label, pkg) ->
                                if (idx > 0) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                }
                                val isIgnored = shizukuState.multiSoundIgnoredPackages.contains(pkg)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(text = label, style = MaterialTheme.typography.bodyMedium)
                                    Switch(
                                        checked = isIgnored,
                                        onCheckedChange = { enable ->
                                            onToggleMultiSoundDirect(pkg, label, enable)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "live_diagnostics") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val statusText = diagnostics.ifBlank { shizukuState.lastDiagnosticMessage }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Status",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        clipboard?.setPrimaryClip(ClipData.newPlainText("Split Sounds Status", statusText))
                                        copiedDiagnostics = true
                                    },
                                    modifier = Modifier.testTag("copy_shizuku_diagnostics_button"),
                                ) {
                                    Icon(
                                        imageVector = if (copiedDiagnostics) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy status",
                                    )
                                }
                                IconButton(
                                    onClick = onRefreshDiagnostics,
                                    modifier = Modifier.testTag("refresh_shizuku_diagnostics_button"),
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh status")
                                }
                            }
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onOpenShizukuApp,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Text("Open Shizuku")
                            }
                            OutlinedButton(
                                onClick = { onOpenExternalUrl(ShizukuRoutingManager.SHIZUKU_GITHUB_URL) },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Text("Shizuku APK")
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}
