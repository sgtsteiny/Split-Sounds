package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.SplitSoundsApp
import com.example.audio.AudioOutputDevice
import com.example.audio.AudioStreamKind
import com.example.audio.AudioStreamState
import com.example.audio.InstalledAudioApp
import com.example.audio.PermissionInfoItem
import com.example.data.local.SoundProfileEntity
import com.example.data.preferences.UserPreferences
import com.example.data.update.UpdateCheckState
import com.example.shizuku.ShizukuAvailability
import com.example.shizuku.ShizukuEngineState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SplitSoundsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SplitSoundsApp
    private val audioController = app.audioController
    private val shizukuManager = app.shizukuRoutingManager
    private val localRepo = app.localRepository
    private val prefsRepo = app.preferencesRepository
    private val updateRepo = app.updateRepository

    val streams: StateFlow<List<AudioStreamState>> = audioController.streams
    val outputDevices: StateFlow<List<AudioOutputDevice>> = audioController.outputDevices
    val shizukuState: StateFlow<ShizukuEngineState> = shizukuManager.state

    val profiles: StateFlow<List<SoundProfileEntity>> = localRepo.profiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    private val _installedApps = MutableStateFlow<List<InstalledAudioApp>>(emptyList())
    val installedApps: StateFlow<List<InstalledAudioApp>> = _installedApps.asStateFlow()

    private val _permissions = MutableStateFlow<List<PermissionInfoItem>>(emptyList())
    val permissions: StateFlow<List<PermissionInfoItem>> = _permissions.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val updateState: StateFlow<UpdateCheckState> = _updateState.asStateFlow()

    private val _updateBannerDismissed = MutableStateFlow(false)
    val updateBannerDismissed: StateFlow<Boolean> = _updateBannerDismissed.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _shizukuDiagnostics = MutableStateFlow("")
    val shizukuDiagnostics: StateFlow<String> = _shizukuDiagnostics.asStateFlow()

    init {
        refreshPermissions()
        shizukuManager.refreshStatus()
        viewModelScope.launch(Dispatchers.IO) {
            localRepo.ensureDefaultProfiles()
            _installedApps.value = audioController.queryInstalledAudioApps()
        }
        viewModelScope.launch {
            val prefs = prefsRepo.preferences.first()
            if (prefs.autoCheckUpdates) {
                checkForUpdates(silent = true)
            }
        }
        // Automatically re-sync active Exclusive Split whenever Bluetooth connects/switches/disconnects
        viewModelScope.launch {
            outputDevices
                .map { list -> list.firstOrNull { it.isBluetoothMedia }?.id }
                .distinctUntilChanged()
                .collect { btId ->
                    if (shizukuState.value.availability == ShizukuAvailability.ACTIVE) {
                        if (btId == null) {
                            app.disableExclusiveSplit()
                        } else {
                            app.enableExclusiveSplit()
                        }
                        refreshShizukuDiagnostics()
                    }
                }
        }
        // Refresh appops Multi-Sound status whenever Shizuku worker connects
        viewModelScope.launch {
            shizukuState
                .map { it.isServiceBound }
                .distinctUntilChanged()
                .collect { bound ->
                    if (bound) {
                        val packagesToCheck = app.buildProtectedMediaPackages(preferences.value.bluetoothAppPackage)
                        if (packagesToCheck.isNotEmpty()) {
                            shizukuManager.refreshMultiSoundStates(packagesToCheck)
                        }
                        refreshShizukuDiagnostics()
                    }
                }
        }
        // One-time migration from legacy Room Bluetooth rule if user hasn't picked a Bluetooth app yet
        viewModelScope.launch {
            val prefs = prefsRepo.preferences.first()
            if (!prefs.hasBluetoothAppSelected) {
                val existingBtRule = localRepo.rules.first().firstOrNull {
                    it.targetDeviceName.equals(TARGET_CONNECTED_BLUETOOTH, ignoreCase = true) ||
                        it.targetDeviceType.contains("Bluetooth", ignoreCase = true)
                }
                if (existingBtRule != null) {
                    prefsRepo.setBluetoothExclusiveApp(existingBtRule.packageName, existingBtRule.appLabel)
                }
            }
        }
    }

    fun refreshAll() {
        audioController.refreshAll()
        refreshPermissions()
        shizukuManager.refreshStatus()
    }

    fun refreshShizukuStatus() {
        shizukuManager.refreshStatus()
        refreshShizukuDiagnostics()
    }

    fun refreshShizukuDiagnostics() {
        viewModelScope.launch {
            _shizukuDiagnostics.value = shizukuManager.fetchLiveDiagnostics()
        }
    }

    fun requestShizukuPermission() {
        val triggered = shizukuManager.requestPermission()
        if (!triggered) {
            postMessage("Start Shizuku first.")
        }
    }

    fun selectBluetoothExclusiveApp(appItem: InstalledAudioApp) {
        viewModelScope.launch {
            prefsRepo.setBluetoothExclusiveApp(appItem.packageName, appItem.label)
            if (shizukuState.value.availability == ShizukuAvailability.ACTIVE) {
                val result = app.enableExclusiveSplit()
                refreshShizukuDiagnostics()
                result.onSuccess { postMessage("${appItem.label} → Bluetooth") }
                    .onFailure { postMessage(it.localizedMessage ?: "Failed to update Split Audio.") }
            } else {
                postMessage("Bluetooth app: ${appItem.label}")
            }
        }
    }

    fun setAutoMultiSoundProtection(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAutoMultiSoundProtection(enabled)
        }
    }

    fun startTrueSplitRouting() {
        viewModelScope.launch {
            val result = app.enableExclusiveSplit()
            refreshShizukuDiagnostics()
            result.onSuccess { summary ->
                postMessage(summary)
            }.onFailure { err ->
                postMessage(err.localizedMessage ?: "Failed to enable Split Audio.")
            }
        }
    }

    fun stopTrueSplitRouting() {
        viewModelScope.launch {
            app.disableExclusiveSplit()
            refreshShizukuDiagnostics()
            postMessage("Split Audio off")
        }
    }

    fun toggleMultiSoundForApp(packageName: String, appLabel: String, enable: Boolean) {
        viewModelScope.launch {
            val result = shizukuManager.setMultiSoundIgnore(packageName, enable)
            result.onSuccess { postMessage(if (enable) "Multi-Sound on: $appLabel" else "Default focus: $appLabel") }
                .onFailure { err -> postMessage(err.localizedMessage ?: "Failed to update $appLabel.") }
            refreshShizukuDiagnostics()
        }
    }

    fun restoreAllMultiSoundFocus() {
        viewModelScope.launch {
            val allToRestore = (
                shizukuState.value.multiSoundIgnoredPackages +
                    app.buildProtectedMediaPackages(preferences.value.bluetoothAppPackage)
                ).toList()
            val result = shizukuManager.restoreAllMultiSoundFocus(allToRestore)
            result.onSuccess { msg -> postMessage(msg) }
                .onFailure { err -> postMessage(err.localizedMessage ?: "Could not restore Audio Focus.") }
            refreshShizukuDiagnostics()
        }
    }

    fun refreshPermissions() {
        _permissions.value = audioController.buildPermissionDescriptions()
    }

    fun refreshInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            _installedApps.value = audioController.queryInstalledAudioApps()
        }
    }

    fun setStreamVolume(kind: AudioStreamKind, volume: Int) {
        val error = audioController.setStreamVolume(kind, volume)
        if (error != null) postMessage(error)
    }

    fun toggleStreamMute(kind: AudioStreamKind) {
        val error = audioController.toggleMute(kind)
        if (error != null) postMessage(error)
    }

    fun setCommunicationOutput(device: AudioOutputDevice) {
        postMessage(audioController.setCommunicationOutput(device.id))
    }

    fun playTestChime(device: AudioOutputDevice) {
        audioController.playTestChimeOnDevice(device.id) { msg ->
            postMessage(msg)
        }
    }

    fun applyProfile(profile: SoundProfileEntity) {
        val error = audioController.applyVolumeProfile(
            mediaPercent = profile.mediaVolume,
            ringPercent = profile.ringVolume,
            notificationPercent = profile.notificationVolume,
            alarmPercent = profile.alarmVolume,
        )
        postMessage(error ?: "Applied ${profile.name}")
    }

    fun saveCurrentAsProfile(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val currentStreams = streams.value
        val media = currentStreams.firstOrNull { it.kind == AudioStreamKind.MEDIA }?.percent ?: 70
        val ring = currentStreams.firstOrNull { it.kind == AudioStreamKind.RING }?.percent ?: 50
        val notif = currentStreams.firstOrNull { it.kind == AudioStreamKind.NOTIFICATION }?.percent ?: 50
        val alarm = currentStreams.firstOrNull { it.kind == AudioStreamKind.ALARM }?.percent ?: 80
        viewModelScope.launch {
            localRepo.saveProfile(
                SoundProfileEntity(
                    name = trimmed,
                    subtitle = "Media $media% • Notif $notif% • Ring $ring%",
                    iconKey = "tune",
                    mediaVolume = media,
                    ringVolume = ring,
                    notificationVolume = notif,
                    alarmVolume = alarm,
                    preferredDeviceName = TARGET_CONNECTED_BLUETOOTH,
                ),
            )
            postMessage("Saved \"$trimmed\"")
        }
    }

    fun deleteProfile(profile: SoundProfileEntity) {
        viewModelScope.launch {
            localRepo.deleteProfile(profile.id)
            postMessage("Deleted \"${profile.name}\"")
        }
    }

    fun updateGithubRepoSlug(rawSlug: String) {
        viewModelScope.launch {
            prefsRepo.setGithubRepoSlug(rawSlug)
            postMessage("Repository updated")
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoCheckUpdates(enabled) }
    }

    fun setSliderHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setSliderHapticsEnabled(enabled) }
    }

    fun dismissUpdateBanner() {
        _updateBannerDismissed.value = true
    }

    fun checkForUpdates(silent: Boolean = false) {
        viewModelScope.launch {
            _updateState.value = UpdateCheckState.Checking
            val slug = prefsRepo.preferences.first().githubRepoSlug
            val result = updateRepo.checkLatestRelease(slug)
            _updateState.value = result
            if (result is UpdateCheckState.UpdateAvailable) {
                _updateBannerDismissed.value = false
            }
            if (!silent) {
                when (result) {
                    is UpdateCheckState.UpdateAvailable -> postMessage("Update ${result.latestTag} available")
                    is UpdateCheckState.UpToDate -> postMessage("Up to date (${result.latestTag})")
                    is UpdateCheckState.NoReleasesYet -> postMessage("No releases yet")
                    is UpdateCheckState.Error -> postMessage(result.message)
                    else -> Unit
                }
            }
        }
    }

    fun postMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    companion object {
        const val TARGET_CONNECTED_BLUETOOTH = "Connected Bluetooth"
    }
}
