package com.example

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.audio.AudioOutputDevice
import com.example.audio.AudioStreamKind
import com.example.audio.AudioStreamState
import com.example.audio.BridgeSessionState
import com.example.ui.SplitSoundsViewModel
import com.example.ui.components.BridgeGainPillSlider
import com.example.ui.components.OutputDeviceChip
import com.example.ui.components.PixelVolumePillSlider
import com.example.ui.theme.SplitSoundsTheme

/**
 * Translucent, Pixel-native floating audio sheet launched by tapping the Quick Settings Tile.
 * Provides live draggable volume sliders for active audio streams and quick Bluetooth target switching
 * right over whatever app the user is currently using.
 */
class QuickMixerSheetActivity : ComponentActivity() {

    private val viewModel: SplitSoundsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            SplitSoundsTheme {
                val streams by viewModel.streams.collectAsStateWithLifecycle()
                val outputs by viewModel.outputDevices.collectAsStateWithLifecycle()
                val bridgeState by viewModel.bridgeState.collectAsStateWithLifecycle()
                val prefs by viewModel.preferences.collectAsStateWithLifecycle()

                QuickMixerFloatingSheet(
                    streams = streams,
                    outputs = outputs,
                    bridgeState = bridgeState,
                    defaultShowAllStreams = prefs.showInactiveInTile,
                    hapticsEnabled = prefs.sliderHapticsEnabled,
                    onVolumeChange = viewModel::setStreamVolume,
                    onToggleMute = viewModel::toggleStreamMute,
                    onBridgeGainChange = viewModel::setBridgeGain,
                    onSelectOutput = viewModel::selectBridgeTargetDevice,
                    onStopBridge = viewModel::stopBridge,
                    onOpenBluetoothSettings = {
                        runCatching {
                            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        finish()
                    },
                    onOpenFullApp = {
                        startActivity(
                            Intent(this, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        )
                        finish()
                    },
                    onDismiss = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshAll()
    }
}

@Composable
private fun QuickMixerFloatingSheet(
    streams: List<AudioStreamState>,
    outputs: List<AudioOutputDevice>,
    bridgeState: BridgeSessionState,
    defaultShowAllStreams: Boolean,
    hapticsEnabled: Boolean,
    onVolumeChange: (AudioStreamKind, Int) -> Unit,
    onToggleMute: (AudioStreamKind) -> Unit,
    onBridgeGainChange: (Int) -> Unit,
    onSelectOutput: (AudioOutputDevice) -> Unit,
    onStopBridge: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenFullApp: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showAllStreams by remember(defaultShowAllStreams) { mutableStateOf(defaultShowAllStreams) }

    val activeStreams = streams.filter { it.isActivePlayback }
    val displayedStreams = remember(streams, showAllStreams) {
        val sorted = streams.sortedWith(
            compareByDescending<AudioStreamState> { it.isActivePlayback }
                .thenBy { it.kind.ordinal },
        )
        if (showAllStreams) {
            sorted
        } else {
            val activePlusCore = sorted.filter {
                it.isActivePlayback ||
                    it.kind == AudioStreamKind.MEDIA ||
                    it.kind == AudioStreamKind.NOTIFICATION ||
                    it.kind == AudioStreamKind.RING
            }
            activePlusCore.ifEmpty { sorted.take(3) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {},
                )
                .navigationBarsPadding()
                .testTag("quick_mixer_floating_sheet"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                // Pixel-style top drag handle
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )

                Spacer(Modifier.height(12.dp))

                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Split Sounds",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = if (bridgeState.isRunning) {
                                "Bridge live → ${bridgeState.targetDeviceName}"
                            } else if (activeStreams.isNotEmpty()) {
                                "${activeStreams.size} active audio stream${if (activeStreams.size == 1) "" else "s"}"
                            } else {
                                "Quick Audio Mixer • ${bridgeState.targetDeviceName}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (bridgeState.isRunning) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onOpenFullApp,
                            modifier = Modifier.testTag("sheet_open_full_app"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Open full Split Sounds app",
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("sheet_close_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close quick mixer",
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Output Device Quick Switcher Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(outputs, key = { it.id }) { device ->
                            OutputDeviceChip(
                                device = device,
                                onClick = { onSelectOutput(device) },
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = onOpenBluetoothSettings,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.testTag("sheet_bluetooth_button"),
                    ) {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = "Bluetooth settings", modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Live Sliders List
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (bridgeState.isRunning) {
                        item(key = "sheet_bridge_gain") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                BridgeGainPillSlider(
                                    gainPercent = bridgeState.gainPercent,
                                    liveAudioLevel = bridgeState.liveAudioLevel,
                                    targetDeviceName = bridgeState.targetDeviceName,
                                    hapticsEnabled = hapticsEnabled,
                                    onGainChange = onBridgeGainChange,
                                )
                                FilledTonalButton(
                                    onClick = onStopBridge,
                                    shape = RoundedCornerShape(999.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("sheet_stop_bridge"),
                                ) {
                                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Stop Audio Bridge")
                                }
                            }
                        }
                    }

                    items(displayedStreams, key = { it.kind.name }) { stream ->
                        PixelVolumePillSlider(
                            stream = stream,
                            hapticsEnabled = hapticsEnabled,
                            onVolumeChange = { vol -> onVolumeChange(stream.kind, vol) },
                            onToggleMute = { onToggleMute(stream.kind) },
                            compact = true,
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { showAllStreams = !showAllStreams },
                        modifier = Modifier.testTag("sheet_toggle_all_streams"),
                    ) {
                        Icon(
                            imageVector = if (showAllStreams) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (showAllStreams) "Compact View" else "All Streams (${streams.size})")
                    }

                    TextButton(
                        onClick = onOpenFullApp,
                        modifier = Modifier.testTag("sheet_routing_rules_button"),
                    ) {
                        Text("App Routing")
                    }
                }
            }
        }
    }
}
