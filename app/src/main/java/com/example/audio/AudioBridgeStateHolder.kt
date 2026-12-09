package com.example.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Process-wide holder for the live Audio Playback Capture Bridge state so MainActivity,
 * QuickMixerSheetActivity, SplitSoundsTileService, and AudioBridgeService stay instantaneously in sync.
 */
object AudioBridgeStateHolder {
    private val _state = MutableStateFlow(BridgeSessionState())
    val state: StateFlow<BridgeSessionState> = _state.asStateFlow()

    @Volatile
    var gainMultiplier: Float = 1.0f
        private set

    fun setRunning(
        targetDeviceId: Int?,
        targetDeviceName: String,
        sourceAppLabel: String,
        sourcePackageName: String? = null,
        isUidIsolated: Boolean = false,
    ) {
        _state.update {
            it.copy(
                isRunning = true,
                targetDeviceId = targetDeviceId,
                targetDeviceName = targetDeviceName,
                sourceAppLabel = sourceAppLabel,
                sourcePackageName = sourcePackageName,
                isUidIsolated = isUidIsolated,
                errorMessage = null,
            )
        }
    }

    fun setStopped(errorMessage: String? = null) {
        _state.update {
            it.copy(
                isRunning = false,
                isUidIsolated = false,
                liveAudioLevel = 0f,
                errorMessage = errorMessage,
            )
        }
    }

    fun setTargetSelection(deviceId: Int?, deviceName: String) {
        _state.update {
            it.copy(
                targetDeviceId = deviceId,
                targetDeviceName = deviceName,
            )
        }
    }

    fun setGainPercent(percent: Int) {
        val clamped = percent.coerceIn(0, 150)
        gainMultiplier = clamped / 100f
        _state.update { it.copy(gainPercent = clamped) }
    }

    fun updateLiveAudioLevel(level: Float) {
        _state.update { it.copy(liveAudioLevel = level.coerceIn(0f, 1f)) }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }
}
