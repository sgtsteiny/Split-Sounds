package com.example

import android.app.Application
import com.example.audio.AudioOutputType
import com.example.audio.SystemAudioController
import com.example.data.local.SplitSoundsDatabase
import com.example.data.local.SplitSoundsLocalRepository
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.update.GitHubUpdateRepository
import com.example.shizuku.ShizukuAvailability
import com.example.shizuku.ShizukuRoutingManager
import kotlinx.coroutines.flow.first

class SplitSoundsApp : Application() {

    lateinit var audioController: SystemAudioController
        private set

    lateinit var shizukuRoutingManager: ShizukuRoutingManager
        private set

    lateinit var localRepository: SplitSoundsLocalRepository
        private set

    lateinit var preferencesRepository: UserPreferencesRepository
        private set

    lateinit var updateRepository: GitHubUpdateRepository
        private set

    override fun onCreate() {
        super.onCreate()
        audioController = SystemAudioController(this)
        shizukuRoutingManager = ShizukuRoutingManager(this)
        val db = SplitSoundsDatabase.getInstance(this)
        localRepository = SplitSoundsLocalRepository(
            ruleDao = db.appRouteRuleDao(),
            profileDao = db.soundProfileDao(),
        )
        preferencesRepository = UserPreferencesRepository(this)
        updateRepository = GitHubUpdateRepository()
    }

    suspend fun enableExclusiveSplit(): Result<String> {
        audioController.refreshOutputDevices()
        shizukuRoutingManager.refreshStatus()

        val shizuku = shizukuRoutingManager.state.value
        if (!shizuku.canApplyTrueSplit && shizuku.availability != ShizukuAvailability.ERROR) {
            return when (shizuku.availability) {
                ShizukuAvailability.NOT_INSTALLED -> Result.failure(IllegalStateException("Install Shizuku first."))
                ShizukuAvailability.NOT_RUNNING -> Result.failure(IllegalStateException("Start Shizuku first."))
                ShizukuAvailability.NEEDS_PERMISSION -> Result.failure(IllegalStateException("Authorize Shizuku first."))
                else -> Result.failure(IllegalStateException("Shizuku unavailable."))
            }
        }

        val prefs = preferencesRepository.preferences.first()
        val btAppPkg = prefs.bluetoothAppPackage
        val btAppLabel = prefs.bluetoothAppLabel
        if (btAppPkg.isBlank() || btAppLabel.isBlank()) {
            return Result.failure(IllegalStateException("Choose a Bluetooth app first."))
        }

        val btAppUid = runCatching {
            packageManager.getApplicationInfo(btAppPkg, 0).uid
        }.getOrNull()
        if (btAppUid == null || btAppUid <= 0) {
            return Result.failure(IllegalStateException("$btAppLabel is not installed."))
        }

        val outputs = audioController.outputDevices.value
        val connectedBt = outputs.firstOrNull { it.type == AudioOutputType.BLUETOOTH_A2DP }
            ?: outputs.firstOrNull { it.type == AudioOutputType.BLE_HEADSET }
            ?: return Result.failure(IllegalStateException("Connect a Bluetooth media device first."))
        val builtInSpeaker = outputs.firstOrNull { it.type == AudioOutputType.BUILTIN_SPEAKER }
            ?: return Result.failure(IllegalStateException("Phone speaker unavailable."))

        val packagesToProtect = buildProtectedMediaPackages(btAppPkg)
        return shizukuRoutingManager.applyExclusiveBluetoothSplit(
            btAppPackage = btAppPkg,
            btAppLabel = btAppLabel,
            btAppUid = btAppUid,
            btDeviceId = connectedBt.id,
            speakerDeviceId = builtInSpeaker.id,
            otherMediaPackagesToProtect = packagesToProtect,
            autoApplyMultiSound = prefs.autoMultiSoundProtection,
        )
    }

    suspend fun disableExclusiveSplit(): Result<String> {
        return shizukuRoutingManager.clearTrueSplit()
    }

    fun buildProtectedMediaPackages(excludedBtPackage: String): List<String> {
        val installed = audioController.queryInstalledAudioApps()
        val installedSet = installed.map { it.packageName }.toSet()
        val installedMedia = installed.filter { it.isMediaCategory }.map { it.packageName }
        val knownSocialAndVideo = listOf(
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.google.android.youtube",
            "com.instagram.android",
            "com.facebook.katana",
            "com.reddit.frontpage",
            "com.twitter.android",
            "com.snapchat.android",
            "tv.twitch.android.app",
            "com.android.chrome",
        ).filter { pkg ->
            pkg in installedSet || runCatching { packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)
        }
        return (installedMedia + knownSocialAndVideo)
            .distinct()
            .filter { it.isNotBlank() && it != excludedBtPackage && it != packageName }
    }
}
