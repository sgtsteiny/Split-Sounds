package com.example.audio

import android.media.AudioAttributes
import android.media.AudioManager

enum class AudioStreamKind(
    val streamType: Int,
    val title: String,
    val shortTitle: String,
    val description: String,
) {
    MEDIA(
        streamType = AudioManager.STREAM_MUSIC,
        title = "Media & Apps",
        shortTitle = "Media",
        description = "Spotify, YouTube, podcasts, games, and video playback",
    ),
    NOTIFICATION(
        streamType = AudioManager.STREAM_NOTIFICATION,
        title = "Notifications",
        shortTitle = "Notif",
        description = "App alerts, messages, and system chimes",
    ),
    RING(
        streamType = AudioManager.STREAM_RING,
        title = "Ringtone",
        shortTitle = "Ring",
        description = "Incoming phone calls and ring alerts",
    ),
    ALARM(
        streamType = AudioManager.STREAM_ALARM,
        title = "Alarms",
        shortTitle = "Alarm",
        description = "Clock alarms and timers",
    ),
    VOICE_CALL(
        streamType = AudioManager.STREAM_VOICE_CALL,
        title = "Voice Call",
        shortTitle = "Call",
        description = "In-call voice audio and Bluetooth headset calls",
    ),
    ACCESSIBILITY(
        streamType = AudioManager.STREAM_ACCESSIBILITY,
        title = "Accessibility",
        shortTitle = "Assist",
        description = "Screen reader and spoken feedback audio",
    );

    companion object {
        fun fromAudioUsage(usage: Int): AudioStreamKind? = when (usage) {
            AudioAttributes.USAGE_MEDIA,
            AudioAttributes.USAGE_GAME,
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
            AudioAttributes.USAGE_ASSISTANT -> MEDIA
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED -> NOTIFICATION
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE -> RING
            AudioAttributes.USAGE_ALARM -> ALARM
            AudioAttributes.USAGE_VOICE_COMMUNICATION,
            AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING -> VOICE_CALL
            AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY -> ACCESSIBILITY
            else -> null
        }
    }
}

data class AudioStreamState(
    val kind: AudioStreamKind,
    val currentVolume: Int,
    val minVolume: Int,
    val maxVolume: Int,
    val isMuted: Boolean,
    val isActivePlayback: Boolean,
) {
    val percent: Int
        get() {
            val range = (maxVolume - minVolume).coerceAtLeast(1)
            return if (isMuted || currentVolume <= minVolume) {
                0
            } else {
                (((currentVolume - minVolume).toFloat() / range.toFloat()) * 100f)
                    .toInt()
                    .coerceIn(0, 100)
            }
        }

    val fraction: Float
        get() {
            val range = (maxVolume - minVolume).coerceAtLeast(1)
            return if (isMuted) 0f else ((currentVolume - minVolume).toFloat() / range.toFloat()).coerceIn(0f, 1f)
        }
}

enum class AudioOutputType(val label: String) {
    BLUETOOTH_A2DP("Bluetooth Media"),
    BLE_HEADSET("LE Audio"),
    BLUETOOTH_SCO("Bluetooth Calls"),
    BUILTIN_SPEAKER("Phone Speaker"),
    BUILTIN_EARPIECE("Earpiece"),
    WIRED_AUDIO("Wired / USB-C"),
    OTHER("Audio Output"),
}

data class AudioOutputDevice(
    val id: Int,
    val name: String,
    val type: AudioOutputType,
    val isBluetooth: Boolean,
    val isCommunicationCapable: Boolean,
    val isActiveCommunication: Boolean,
    val isBridgeTarget: Boolean,
    val address: String? = null,
)

data class BridgeSessionState(
    val isRunning: Boolean = false,
    val targetDeviceId: Int? = null,
    val targetDeviceName: String = "Phone Speaker",
    val sourceAppLabel: String = "Captured App Audio",
    val sourcePackageName: String? = null,
    val isUidIsolated: Boolean = false,
    val gainPercent: Int = 100,
    val liveAudioLevel: Float = 0f,
    val errorMessage: String? = null,
)

data class InstalledAudioApp(
    val packageName: String,
    val label: String,
    val isMediaCategory: Boolean,
)

data class PermissionInfoItem(
    val id: String,
    val permission: String?,
    val title: String,
    val whyNeeded: String,
    val isRuntime: Boolean,
    val isGranted: Boolean,
    val statusBadge: String,
)
