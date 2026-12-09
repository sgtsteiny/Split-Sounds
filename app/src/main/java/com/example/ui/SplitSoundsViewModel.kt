package com.example.ui

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.SplitSoundsApp
import com.example.audio.AudioBridgeService
import com.example.audio.AudioBridgeStateHolder
import com.example.audio.AudioOutputDevice
import com.example.audio.AudioStreamKind
import com.example.audio.AudioStreamState
import com.example.audio.BridgeSessionState
import com.example.audio.InstalledAudioApp
import com.example.audio.PermissionInfoItem
import com.example.data.local.AppRouteRuleEntity
import com.example.data.local.SoundProfileEntity
import com.example.data.preferences.UserPreferences
import com.example.data.update.UpdateCheckState
import com.example.shizuku.ResolvedSplitRoute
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
    val bridgeState: StateFlow<BridgeSessionState> = AudioBridgeStateHolder.state
    val shizukuState: StateFlow<ShizukuEngineState> = shizukuManager.state

    val rules: StateFlow<List<AppRouteRuleEntity>> = localRepo.rules
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    // Pending bridge launch metadata while waiting for MediaProjection system consent
    private val _pendingBridgeSourceLabel = MutableStateFlow("Captured App Audio")
    val pendingBridgeSourceLabel: StateFlow<String> = _pendingBridgeSourceLabel.asStateFlow()

    private val _pendingBridgeSourcePackage = MutableStateFlow<String?>(null)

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
        // Automatically re-sync active Shizuku True Split routes whenever Bluetooth connects/switches
        viewModelScope.launch {
            outputDevices
                .map { list -> list.firstOrNull { it.isBluetooth }?.id }
                .distinctUntilChanged()
                .collect {
                    if (shizukuState.value.availability == ShizukuAvailability.ACTIVE) {
                        applyTrueSplitInternal(autoApplyMultiSound = false, silent = true)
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
                        val packages = rules.value.map { it.packageName }
                        if (packages.isNotEmpty()) {
                            shizukuManager.refreshMultiSoundStates(packages)
                        }
                        refreshShizukuDiagnostics()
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
            postMessage("Shizuku isn't running yet. Start Shizuku via Wi-Fi or USB first.")
        }
    }

    fun startTrueSplitRouting(autoApplyMultiSound: Boolean = true) {
        viewModelScope.launch {
            applyTrueSplitInternal(autoApplyMultiSound = autoApplyMultiSound, silent = false)
        }
    }

    fun stopTrueSplitRouting() {
        viewModelScope.launch {
            shizukuManager.clearTrueSplit()
            refreshShizukuDiagnostics()
            postMessage("True Split stopped—apps returned to normal Pixel routing.")
        }
    }

    fun toggleMultiSoundForApp(packageName: String, appLabel: String, enable: Boolean) {
        viewModelScope.launch {
            val result = shizukuManager.setMultiSoundIgnore(packageName, enable)
            result.onSuccess { msg ->
                postMessage(msg)
            }.onFailure { err ->
                postMessage(err.localizedMessage ?: "Failed to update Multi-Sound for $appLabel.")
            }
            refreshShizukuDiagnostics()
        }
    }

    private suspend fun applyTrueSplitInternal(autoApplyMultiSound: Boolean, silent: Boolean) {
        audioController.refreshOutputDevices()
        val enabledRules = rules.value.filter { it.isEnabled }
        if (enabledRules.isEmpty()) {
            if (!silent) postMessage("Add and enable at least one app route before starting True Split.")
            return
        }

        val currentOutputs = outputDevices.value
        val connectedBt = currentOutputs.firstOrNull { it.isBluetooth }
        val builtInSpeaker = currentOutputs.firstOrNull {
            it.type == com.example.audio.AudioOutputType.BUILTIN_SPEAKER
        }

        val resolved = mutableListOf<ResolvedSplitRoute>()
        var skippedBtRules = 0

        for (rule in enabledRules) {
            val uid = runCatching {
                app.packageManager.getApplicationInfo(rule.packageName, 0).uid
            }.getOrNull() ?: continue

            val wantsBt = rule.targetDeviceName.equals(TARGET_CONNECTED_BLUETOOTH, ignoreCase = true) ||
                rule.targetDeviceType.contains("Bluetooth", ignoreCase = true)

            val sink = if (wantsBt) connectedBt else builtInSpeaker
            if (sink == null) {
                if (wantsBt) skippedBtRules++
                continue
            }

            resolved.add(
                ResolvedSplitRoute(
                    packageName = rule.packageName,
                    appLabel = rule.appLabel,
                    uid = uid,
                    targetDeviceId = sink.id,
                    targetDeviceName = sink.name,
                ),
            )
        }

        if (resolved.isEmpty()) {
            if (skippedBtRules > 0 && connectedBt == null) {
                if (!silent) {
                    postMessage("Connect a Bluetooth device first to apply Connected Bluetooth routes.")
                } else {
                    shizukuManager.clearTrueSplit()
                }
            } else if (!silent) {
                postMessage("No resolvable audio outputs found for your enabled routes.")
            }
            return
        }

        // Stop standard mirror Capture Bridge if running so audio isn't duplicated
        if (bridgeState.value.isRunning) {
            app.startService(AudioBridgeService.createStopIntent(app))
        }

        val result = shizukuManager.applyTrueSplit(resolved, autoApplyMultiSound)
        refreshShizukuDiagnostics()
        if (!silent) {
            result.onSuccess { summary ->
                val btNote = if (skippedBtRules > 0) " (connect Bluetooth to activate BT routes)" else ""
                postMessage("$summary$btNote")
            }.onFailure { err ->
                postMessage(err.localizedMessage ?: "True Split failed to register AudioPolicy.")
            }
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
        if (error != null) {
            postMessage(error)
        }
    }

    fun toggleStreamMute(kind: AudioStreamKind) {
        val error = audioController.toggleMute(kind)
        if (error != null) {
            postMessage(error)
        }
    }

    fun setBridgeGain(percent: Int) {
        AudioBridgeStateHolder.setGainPercent(percent)
    }

    fun selectBridgeTargetDevice(device: AudioOutputDevice) {
        audioController.selectBridgeTargetDevice(device.id)
        if (bridgeState.value.isRunning) {
            val intent = AudioBridgeService.createUpdateTargetIntent(app, device.id, device.name)
            app.startService(intent)
            postMessage("Bridge output switched to ${device.name}")
        } else {
            postMessage("Bridge target set to ${device.name}")
        }
    }

    fun setCommunicationOutput(device: AudioOutputDevice) {
        val result = audioController.setCommunicationOutput(device.id)
        postMessage(result)
    }

    fun playTestChime(device: AudioOutputDevice) {
        audioController.playTestChimeOnDevice(device.id) { msg ->
            postMessage(msg)
        }
    }

    /**
     * Prepares target sink and source app metadata before requesting MediaProjection consent.
     * Returns false if the user requested Connected Bluetooth when no Bluetooth audio output is connected.
     */
    fun prepareBridgeStart(
        sourceAppLabel: String,
        sourcePackageName: String? = null,
        preferredDeviceName: String? = null,
    ): Boolean {
        audioController.refreshOutputDevices()
        _pendingBridgeSourceLabel.value = sourceAppLabel
        _pendingBridgeSourcePackage.value = sourcePackageName

        if (!preferredDeviceName.isNullOrBlank()) {
            val wantsConnectedBluetooth = preferredDeviceName.equals(TARGET_CONNECTED_BLUETOOTH, ignoreCase = true) ||
                preferredDeviceName.equals("Bluetooth", ignoreCase = true) ||
                preferredDeviceName.equals("Any Connected Bluetooth", ignoreCase = true)

            val wantsPhoneSpeaker = preferredDeviceName.equals(TARGET_PHONE_SPEAKER, ignoreCase = true)

            val match = when {
                wantsConnectedBluetooth -> outputDevices.value.firstOrNull { it.isBluetooth }
                wantsPhoneSpeaker -> outputDevices.value.firstOrNull {
                    it.type == com.example.audio.AudioOutputType.BUILTIN_SPEAKER
                }
                else -> outputDevices.value.firstOrNull {
                    it.name.equals(preferredDeviceName, ignoreCase = true)
                }
            }

            if (wantsConnectedBluetooth && match == null) {
                postMessage("Connect a Bluetooth audio device first to route $sourceAppLabel to Connected Bluetooth.")
                return false
            }
            if (match != null) {
                audioController.selectBridgeTargetDevice(match.id)
            }
        }
        return true
    }

    fun startBridgeWithProjection(resultCode: Int, projectionData: Intent) {
        val currentTargetId = bridgeState.value.targetDeviceId
            ?: outputDevices.value.firstOrNull { it.isBridgeTarget }?.id
            ?: outputDevices.value.firstOrNull()?.id
        val currentTargetName = bridgeState.value.targetDeviceName.ifBlank {
            outputDevices.value.firstOrNull { it.id == currentTargetId }?.name ?: TARGET_PHONE_SPEAKER
        }
        val startIntent = AudioBridgeService.createStartIntent(
            context = app,
            resultCode = resultCode,
            projectionData = projectionData,
            targetDeviceId = currentTargetId,
            targetDeviceName = currentTargetName,
            sourceAppLabel = _pendingBridgeSourceLabel.value,
            sourcePackageName = _pendingBridgeSourcePackage.value,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            app.startForegroundService(startIntent)
        } else {
            app.startService(startIntent)
        }
        val suffix = if (_pendingBridgeSourcePackage.value != null) " (UID isolated)" else ""
        postMessage("Audio Bridge routing to $currentTargetName$suffix")
    }

    fun stopBridge() {
        app.startService(AudioBridgeService.createStopIntent(app))
        postMessage("Audio Capture Bridge stopped")
    }

    fun saveAppRouteRule(
        appItem: InstalledAudioApp,
        targetDeviceName: String,
        targetDeviceType: String,
        volumePercent: Int,
    ) {
        viewModelScope.launch {
            localRepo.saveRule(
                AppRouteRuleEntity(
                    packageName = appItem.packageName,
                    appLabel = appItem.label,
                    targetDeviceName = targetDeviceName,
                    targetDeviceType = targetDeviceType,
                    targetVolumePercent = volumePercent.coerceIn(0, 100),
                    isEnabled = true,
                ),
            )
            postMessage("Saved route: ${appItem.label} → $targetDeviceName")
        }
    }

    fun toggleRuleEnabled(rule: AppRouteRuleEntity, enabled: Boolean) {
        viewModelScope.launch {
            localRepo.toggleRule(rule, enabled)
        }
    }

    fun deleteRule(rule: AppRouteRuleEntity) {
        viewModelScope.launch {
            localRepo.deleteRule(rule.id)
            postMessage("Removed ${rule.appLabel} route")
        }
    }

    fun applyProfile(profile: SoundProfileEntity) {
        val error = audioController.applyVolumeProfile(
            mediaPercent = profile.mediaVolume,
            ringPercent = profile.ringVolume,
            notificationPercent = profile.notificationVolume,
            alarmPercent = profile.alarmVolume,
        )
        val deviceMatch = outputDevices.value.firstOrNull {
            it.name.equals(profile.preferredDeviceName, ignoreCase = true) ||
                (profile.preferredDeviceName.equals("Bluetooth", ignoreCase = true) && it.isBluetooth)
        }
        if (deviceMatch != null) {
            audioController.selectBridgeTargetDevice(deviceMatch.id)
        }
        postMessage(error ?: "Applied profile: ${profile.name}")
    }

    fun saveCurrentAsProfile(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val currentStreams = streams.value
        val media = currentStreams.firstOrNull { it.kind == AudioStreamKind.MEDIA }?.percent ?: 70
        val ring = currentStreams.firstOrNull { it.kind == AudioStreamKind.RING }?.percent ?: 50
        val notif = currentStreams.firstOrNull { it.kind == AudioStreamKind.NOTIFICATION }?.percent ?: 50
        val alarm = currentStreams.firstOrNull { it.kind == AudioStreamKind.ALARM }?.percent ?: 80
        val targetName = outputDevices.value.firstOrNull { it.isBridgeTarget }?.name ?: "Phone Speaker"
        viewModelScope.launch {
            localRepo.saveProfile(
                SoundProfileEntity(
                    name = trimmed,
                    subtitle = "Media $media% • Notif $notif% • $targetName",
                    iconKey = "tune",
                    mediaVolume = media,
                    ringVolume = ring,
                    notificationVolume = notif,
                    alarmVolume = alarm,
                    preferredDeviceName = targetName,
                ),
            )
            postMessage("Saved profile \"$trimmed\"")
        }
    }

    fun deleteProfile(profile: SoundProfileEntity) {
        viewModelScope.launch {
            localRepo.deleteProfile(profile.id)
            postMessage("Deleted profile \"${profile.name}\"")
        }
    }

    fun updateGithubRepoSlug(rawSlug: String) {
        viewModelScope.launch {
            prefsRepo.setGithubRepoSlug(rawSlug)
            postMessage("GitHub repository updated")
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoCheckUpdates(enabled) }
    }

    fun setShowInactiveInTile(show: Boolean) {
        viewModelScope.launch { prefsRepo.setShowInactiveInTile(show) }
    }

    fun setSliderHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setSliderHapticsEnabled(enabled) }
    }

    fun dismissSetupBanner() {
        viewModelScope.launch { prefsRepo.setSetupBannerDismissed(true) }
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
                    is UpdateCheckState.UpdateAvailable ->
                        postMessage("Update ${result.latestTag} available on GitHub!")
                    is UpdateCheckState.UpToDate ->
                        postMessage("Split Sounds is up to date (${result.latestTag}).")
                    is UpdateCheckState.NoReleasesYet ->
                        postMessage("No releases published yet on ${result.repoSlug}.")
                    is UpdateCheckState.Error ->
                        postMessage(result.message)
                    else -> Unit
                }
            }
        }
    }

    fun hasRecordAudioPermission(): Boolean = audioController.hasRecordAudioPermission()
    fun hasBluetoothPermission(): Boolean = audioController.hasBluetoothPermission()
    fun hasNotificationPermission(): Boolean = audioController.hasNotificationPermission()

    fun postMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    companion object {
        const val TARGET_CONNECTED_BLUETOOTH = "Connected Bluetooth"
        const val TARGET_PHONE_SPEAKER = "Phone Speaker"
    }
}
