package com.example.audio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class SystemAudioController(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _streams = MutableStateFlow<List<AudioStreamState>>(emptyList())
    val streams: StateFlow<List<AudioStreamState>> = _streams.asStateFlow()

    private val _outputDevices = MutableStateFlow<List<AudioOutputDevice>>(emptyList())
    val outputDevices: StateFlow<List<AudioOutputDevice>> = _outputDevices.asStateFlow()

    private val _activeStreamKinds = MutableStateFlow<Set<AudioStreamKind>>(emptySet())
    val activeStreamKinds: StateFlow<Set<AudioStreamKind>> = _activeStreamKinds.asStateFlow()

    private val savedVolumesBeforeMute = mutableMapOf<AudioStreamKind, Int>()
    private var selectedBridgeDeviceId: Int? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshOutputDevices()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshOutputDevices()
        }
    }

    private val playbackCallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                updateActivePlaybackStreams(configs.orEmpty())
            }
        }
    } else {
        null
    }

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            refreshStreams()
        }
    }

    init {
        registerCallbacks()
        refreshAll()
    }

    private fun registerCallbacks() {
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && playbackCallback != null) {
            audioManager.registerAudioPlaybackCallback(playbackCallback, mainHandler)
            updateActivePlaybackStreams(audioManager.activePlaybackConfigurations)
        }
        val filter = IntentFilter().apply {
            addAction("android.media.VOLUME_CHANGED_ACTION")
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(
            context,
            volumeReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    fun refreshAll() {
        refreshOutputDevices()
        refreshStreams()
    }

    private fun updateActivePlaybackStreams(configs: List<AudioPlaybackConfiguration>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val activeKinds = configs.mapNotNull { cfg ->
            AudioStreamKind.fromAudioUsage(cfg.audioAttributes.usage)
        }.toSet()
        _activeStreamKinds.value = activeKinds
        refreshStreams()
    }

    fun refreshStreams() {
        val activeSet = _activeStreamKinds.value
        val list = AudioStreamKind.entries.map { kind ->
            val maxVol = audioManager.getStreamMaxVolume(kind.streamType).coerceAtLeast(1)
            val minVol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                audioManager.getStreamMinVolume(kind.streamType).coerceAtLeast(0)
            } else {
                0
            }
            val currentVol = audioManager.getStreamVolume(kind.streamType).coerceIn(minVol, maxVol)
            val isMuted = audioManager.isStreamMute(kind.streamType) || currentVol <= minVol
            AudioStreamState(
                kind = kind,
                currentVolume = currentVol,
                minVolume = minVol,
                maxVolume = maxVol,
                isMuted = isMuted,
                isActivePlayback = activeSet.contains(kind),
            )
        }
        _streams.value = list
    }

    @SuppressLint("MissingPermission")
    fun refreshOutputDevices() {
        val rawOutputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val activeCommId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.communicationDevice?.id
        } else {
            null
        }
        val pairedBtNames = readPairedBluetoothNameMap()

        val mapped = rawOutputs
            .filter { isRelevantOutputType(it.type) }
            .map { info ->
                val mappedType = mapOutputType(info.type)
                val isBt = mappedType == AudioOutputType.BLUETOOTH_A2DP ||
                    mappedType == AudioOutputType.BLE_HEADSET ||
                    mappedType == AudioOutputType.BLUETOOTH_SCO
                val rawName = info.productName?.toString()?.trim().orEmpty()
                val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.address.takeIf { it.isNotBlank() && it != "0" }
                } else {
                    null
                }
                val friendlyName = when {
                    mappedType == AudioOutputType.BUILTIN_SPEAKER -> "Phone Speaker"
                    mappedType == AudioOutputType.BUILTIN_EARPIECE -> "Phone Earpiece"
                    address != null && pairedBtNames[address] != null -> pairedBtNames[address]!!
                    rawName.isNotBlank() && !rawName.equals(Build.MODEL, ignoreCase = true) -> rawName
                    else -> mappedType.label
                }
                AudioOutputDevice(
                    id = info.id,
                    name = friendlyName,
                    type = mappedType,
                    isBluetooth = isBt,
                    isCommunicationCapable = isCommunicationDeviceType(info.type),
                    isActiveCommunication = activeCommId != null && activeCommId == info.id,
                    isBridgeTarget = false,
                    address = address,
                )
            }
            // Deduplicate identical speaker entries while preserving Bluetooth A2DP/LE/SCO distinctions
            .distinctBy { "${it.type.name}_${it.name}_${it.address.orEmpty()}" }
            .sortedWith(
                compareByDescending<AudioOutputDevice> { it.isBluetooth }
                    .thenBy { it.type != AudioOutputType.BUILTIN_SPEAKER }
                    .thenBy { it.name },
            )

        // Ensure we have a sensible default bridge target (prefer Bluetooth A2DP/LE if connected, else Speaker)
        val currentTargetId = AudioBridgeStateHolder.state.value.targetDeviceId ?: selectedBridgeDeviceId
        val validTarget = mapped.firstOrNull { it.id == currentTargetId }
            ?: mapped.firstOrNull { it.isBluetooth }
            ?: mapped.firstOrNull { it.type == AudioOutputType.BUILTIN_SPEAKER }
            ?: mapped.firstOrNull()

        if (validTarget != null) {
            selectedBridgeDeviceId = validTarget.id
            if (!AudioBridgeStateHolder.state.value.isRunning) {
                AudioBridgeStateHolder.setTargetSelection(validTarget.id, validTarget.name)
            }
        }

        _outputDevices.value = mapped.map { device ->
            device.copy(isBridgeTarget = validTarget != null && device.id == validTarget.id)
        }
    }

    fun selectBridgeTargetDevice(deviceId: Int): AudioOutputDevice? {
        selectedBridgeDeviceId = deviceId
        val chosen = _outputDevices.value.firstOrNull { it.id == deviceId }
        if (chosen != null) {
            AudioBridgeStateHolder.setTargetSelection(chosen.id, chosen.name)
            _outputDevices.value = _outputDevices.value.map {
                it.copy(isBridgeTarget = it.id == chosen.id)
            }
        }
        return chosen
    }

    fun setStreamVolume(kind: AudioStreamKind, newVolume: Int): String? {
        return try {
            val maxVol = audioManager.getStreamMaxVolume(kind.streamType)
            val minVol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                audioManager.getStreamMinVolume(kind.streamType)
            } else {
                0
            }
            val clamped = newVolume.coerceIn(minVol, maxVol)
            if (clamped > minVol) {
                savedVolumesBeforeMute[kind] = clamped
            }
            audioManager.setStreamVolume(kind.streamType, clamped, 0)
            refreshStreams()
            null
        } catch (_: SecurityException) {
            "Do Not Disturb is locking ${kind.shortTitle} volume."
        } catch (e: Exception) {
            e.localizedMessage ?: "Unable to adjust ${kind.shortTitle} volume."
        }
    }

    fun setStreamVolumePercent(kind: AudioStreamKind, percent: Int): String? {
        val maxVol = audioManager.getStreamMaxVolume(kind.streamType).coerceAtLeast(1)
        val minVol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            audioManager.getStreamMinVolume(kind.streamType).coerceAtLeast(0)
        } else {
            0
        }
        val target = minVol + ((maxVol - minVol) * (percent.coerceIn(0, 100) / 100f)).toInt()
        return setStreamVolume(kind, target)
    }

    fun toggleMute(kind: AudioStreamKind): String? {
        val currentState = _streams.value.firstOrNull { it.kind == kind } ?: return null
        return try {
            if (currentState.isMuted) {
                val restored = savedVolumesBeforeMute[kind]
                    ?: ((currentState.maxVolume * 0.5f).toInt().coerceAtLeast(currentState.minVolume + 1))
                audioManager.adjustStreamVolume(kind.streamType, AudioManager.ADJUST_UNMUTE, 0)
                audioManager.setStreamVolume(kind.streamType, restored.coerceIn(currentState.minVolume, currentState.maxVolume), 0)
            } else {
                if (currentState.currentVolume > currentState.minVolume) {
                    savedVolumesBeforeMute[kind] = currentState.currentVolume
                }
                audioManager.setStreamVolume(kind.streamType, currentState.minVolume, 0)
            }
            refreshStreams()
            null
        } catch (_: SecurityException) {
            "Do Not Disturb prevents muting ${kind.shortTitle}."
        }
    }

    fun applyVolumeProfile(
        mediaPercent: Int,
        ringPercent: Int,
        notificationPercent: Int,
        alarmPercent: Int,
    ): String? {
        val errors = listOfNotNull(
            setStreamVolumePercent(AudioStreamKind.MEDIA, mediaPercent),
            setStreamVolumePercent(AudioStreamKind.RING, ringPercent),
            setStreamVolumePercent(AudioStreamKind.NOTIFICATION, notificationPercent),
            setStreamVolumePercent(AudioStreamKind.ALARM, alarmPercent),
        )
        return errors.firstOrNull()
    }

    fun setCommunicationOutput(deviceId: Int): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return "Communication output routing requires Android 12 or newer."
        }
        val available = audioManager.availableCommunicationDevices
        val match = available.firstOrNull { it.id == deviceId }
        return if (match != null) {
            val ok = audioManager.setCommunicationDevice(match)
            refreshOutputDevices()
            if (ok) "Call audio routed to ${match.productName ?: "selected device"}."
            else "System declined communication route switch."
        } else {
            audioManager.clearCommunicationDevice()
            refreshOutputDevices()
            "Selected device is media-only; set as Capture Bridge target instead."
        }
    }

    /**
     * Synthesizes a clean Material You harmonic chime and explicitly routes it to the chosen
     * AudioDeviceInfo via AudioTrack.setPreferredDevice so the user can verify physical hardware output.
     */
    fun playTestChimeOnDevice(deviceId: Int, onResult: (String) -> Unit) {
        scope.launch {
            val targetInfo = findAudioDeviceInfo(deviceId)
            if (targetInfo == null) {
                onResult("Audio device is no longer connected.")
                return@launch
            }
            try {
                val sampleRate = 48_000
                val durationMs = 420
                val numSamples = (sampleRate * durationMs) / 1000
                val pcm = ShortArray(numSamples)
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / sampleRate.toDouble()
                    val env = exp(-5.2 * t) * (1.0 - exp(-90.0 * t))
                    // Pleasant Pixel-style two-note interval (C5 + G5 chime)
                    val tone = 0.55 * sin(2.0 * PI * 523.25 * t) +
                        0.32 * sin(2.0 * PI * 783.99 * t) +
                        0.13 * sin(2.0 * PI * 1046.50 * t)
                    pcm[i] = (tone * env * Short.MAX_VALUE * 0.45).toInt().toShort()
                }
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(numSamples * 2)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.preferredDevice = targetInfo
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(durationMs.toLong() + 80L)
                track.stop()
                track.release()

                val friendlyName = _outputDevices.value.firstOrNull { it.id == deviceId }?.name
                    ?: targetInfo.productName?.toString()
                    ?: "selected output"
                onResult("Played test chime on $friendlyName.")
            } catch (e: Exception) {
                onResult("Could not route test chime: ${e.localizedMessage ?: "unknown error"}")
            }
        }
    }

    fun findAudioDeviceInfo(deviceId: Int?): AudioDeviceInfo? {
        if (deviceId == null) return null
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.id == deviceId }
    }

    fun queryInstalledAudioApps(): List<InstalledAudioApp> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        val mediaHints = listOf(
            "spotify", "music", "youtube", "podcast", "audible", "pandora",
            "tidal", "soundcloud", "deezer", "apple", "plex", "vlc", "netflix",
            "twitch", "sirius", "iheart", "pocket", "cast", "radio", "audio",
        )
        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                if (label.isBlank()) return@mapNotNull null
                val appInfo = info.activityInfo.applicationInfo
                val isMediaCat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appInfo.category == ApplicationInfo.CATEGORY_AUDIO ||
                        appInfo.category == ApplicationInfo.CATEGORY_VIDEO
                } else {
                    false
                } || mediaHints.any { hint ->
                    pkg.contains(hint, ignoreCase = true) || label.contains(hint, ignoreCase = true)
                }
                InstalledAudioApp(
                    packageName = pkg,
                    label = label,
                    isMediaCategory = isMediaCat,
                )
            }
            .distinctBy { it.packageName }
            .sortedWith(
                compareByDescending<InstalledAudioApp> { it.isMediaCategory }
                    .thenBy { it.label.lowercase() },
            )
    }

    fun hasBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun buildPermissionDescriptions(): List<PermissionInfoItem> {
        val btGranted = hasBluetoothPermission()
        val audioGranted = hasRecordAudioPermission()
        val notifGranted = hasNotificationPermission()
        return listOf(
            PermissionInfoItem(
                id = "bluetooth",
                permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Manifest.permission.BLUETOOTH_CONNECT
                } else {
                    null
                },
                title = "Nearby Bluetooth Devices",
                whyNeeded = "Lets Split Sounds read the friendly names (like Pixel Buds Pro or Car Audio) of your paired and connected Bluetooth audio outputs.",
                isRuntime = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                isGranted = btGranted,
                statusBadge = if (btGranted) "Granted" else "Optional",
            ),
            PermissionInfoItem(
                id = "record_audio",
                permission = Manifest.permission.RECORD_AUDIO,
                title = "Internal Audio Playback Capture",
                whyNeeded = "Required by Android's AudioPlaybackCapture API only while you run the Capture Bridge to route another app's playback to a chosen Bluetooth device or speaker. Split Sounds never records your microphone.",
                isRuntime = true,
                isGranted = audioGranted,
                statusBadge = if (audioGranted) "Granted" else "Bridge Only",
            ),
            PermissionInfoItem(
                id = "notifications",
                permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Manifest.permission.POST_NOTIFICATIONS
                } else {
                    null
                },
                title = "Active Bridge Status Indicator",
                whyNeeded = "Android requires a visible system indicator only while an Audio Capture Bridge session is actively running. No persistent notifications are shown during normal Quick Settings tile use.",
                isRuntime = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                isGranted = notifGranted,
                statusBadge = if (notifGranted) "Granted" else "Bridge Only",
            ),
            PermissionInfoItem(
                id = "audio_settings",
                permission = null,
                title = "Audio Stream & Route Control",
                whyNeeded = "Adjusts live system stream volumes (Media, Ring, Notifications, Alarms, Calls) and switches communication output routes.",
                isRuntime = false,
                isGranted = true,
                statusBadge = "Automatic",
            ),
            PermissionInfoItem(
                id = "internet",
                permission = null,
                title = "Network Access (Update Checks)",
                whyNeeded = "Used strictly to check GitHub Releases on your configured repository (sgtsteiny/Split-Sounds) for newer app versions. No analytics or telemetry are sent.",
                isRuntime = false,
                isGranted = true,
                statusBadge = "Automatic",
            ),
        )
    }

    @SuppressLint("MissingPermission")
    private fun readPairedBluetoothNameMap(): Map<String, String> {
        if (!hasBluetoothPermission()) return emptyMap()
        return try {
            val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val bonded = btManager?.adapter?.bondedDevices.orEmpty()
            bonded.associate { it.address to (it.name ?: "Bluetooth Device") }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun isRelevantOutputType(type: Int): Boolean = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET -> true
        else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
    }

    private fun isCommunicationDeviceType(type: Int): Boolean = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_HEADSET -> true
        else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }

    private fun mapOutputType(type: Int): AudioOutputType = when {
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> AudioOutputType.BLUETOOTH_A2DP
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> AudioOutputType.BLUETOOTH_SCO
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER) ->
            AudioOutputType.BLE_HEADSET
        type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioOutputType.BUILTIN_SPEAKER
        type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioOutputType.BUILTIN_EARPIECE
        type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET -> AudioOutputType.WIRED_AUDIO
        else -> AudioOutputType.OTHER
    }
}
