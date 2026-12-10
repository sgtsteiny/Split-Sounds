package com.example.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.service.quicksettings.TileService
import com.example.BuildConfig
import com.example.tile.SplitSoundsTileService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

enum class ShizukuAvailability {
    NOT_INSTALLED,
    NOT_RUNNING,
    NEEDS_PERMISSION,
    READY,
    ACTIVE,
    ERROR,
}

data class ResolvedSplitRoute(
    val packageName: String,
    val appLabel: String,
    val uid: Int,
    val targetDeviceId: Int,
    val targetDeviceName: String,
)

data class ShizukuEngineState(
    val availability: ShizukuAvailability = ShizukuAvailability.NOT_RUNNING,
    val isShizukuInstalled: Boolean = false,
    val isBinderAlive: Boolean = false,
    val hasPermission: Boolean = false,
    val isServiceBound: Boolean = false,
    val activeBtAppPackage: String? = null,
    val activeBtAppLabel: String? = null,
    val activeRoutePackages: Set<String> = emptySet(),
    val activeRouteSummary: String = "",
    val activeStrategyLabel: String = "",
    val multiSoundIgnoredPackages: Set<String> = emptySet(),
    val lastDiagnosticMessage: String = "Waiting for Shizuku service.",
) {
    val canApplyTrueSplit: Boolean
        get() = availability == ShizukuAvailability.READY || availability == ShizukuAvailability.ACTIVE
}

class ShizukuRoutingManager(private val context: Context) {

    private val _state = MutableStateFlow(ShizukuEngineState())
    val state: StateFlow<ShizukuEngineState> = _state.asStateFlow()

    @Volatile
    private var userService: ISplitRoutingUserService? = null

    @Volatile
    private var bindDeferred: CompletableDeferred<ISplitRoutingUserService?>? = null

    private val userServiceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, SplitRoutingUserService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("split_audio_router")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val stub = if (service != null && service.pingBinder()) {
                ISplitRoutingUserService.Stub.asInterface(service)
            } else {
                null
            }
            userService = stub
            bindDeferred?.complete(stub)
            bindDeferred = null
            _state.update { current ->
                current.copy(
                    isServiceBound = stub != null,
                    lastDiagnosticMessage = if (stub != null) {
                        "Shizuku routing worker connected (ready for Exclusive Split Audio)."
                    } else {
                        "Shizuku binder connected with null interface."
                    },
                )
            }
            refreshStatus()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            userService = null
            bindDeferred?.complete(null)
            bindDeferred = null
            _state.update { current ->
                current.copy(
                    isServiceBound = false,
                    activeBtAppPackage = null,
                    activeBtAppLabel = null,
                    activeRoutePackages = emptySet(),
                    activeRouteSummary = "",
                    activeStrategyLabel = "",
                    availability = if (current.isBinderAlive && current.hasPermission) {
                        ShizukuAvailability.READY
                    } else {
                        computeBaseAvailability(current.isShizukuInstalled, current.isBinderAlive, current.hasPermission)
                    },
                    lastDiagnosticMessage = "Shizuku worker disconnected.",
                )
            }
            notifyQuickTileChanged()
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
        if (hasShizukuPermissionSafe()) {
            ensureUserServiceBindAsync()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        userService = null
        _state.update { current ->
            current.copy(
                isBinderAlive = false,
                isServiceBound = false,
                activeBtAppPackage = null,
                activeBtAppLabel = null,
                activeRoutePackages = emptySet(),
                activeRouteSummary = "",
                activeStrategyLabel = "",
                availability = if (current.isShizukuInstalled) {
                    ShizukuAvailability.NOT_RUNNING
                } else {
                    ShizukuAvailability.NOT_INSTALLED
                },
                lastDiagnosticMessage = "Shizuku stopped.",
            )
        }
        notifyQuickTileChanged()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            refreshStatus()
            if (granted) {
                ensureUserServiceBindAsync()
            } else {
                _state.update {
                    it.copy(lastDiagnosticMessage = "Shizuku authorization was declined.")
                }
            }
        }
    }

    init {
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }
        refreshStatus()
    }

    fun refreshStatus() {
        val installed = isShizukuAppInstalled()
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = if (binderAlive) hasShizukuPermissionSafe() else false
        val current = _state.value

        val nextAvailability = when {
            !binderAlive && !installed -> ShizukuAvailability.NOT_INSTALLED
            !binderAlive -> ShizukuAvailability.NOT_RUNNING
            !granted -> ShizukuAvailability.NEEDS_PERMISSION
            (current.activeBtAppPackage != null || current.activeRoutePackages.isNotEmpty()) && userService != null ->
                ShizukuAvailability.ACTIVE
            else -> ShizukuAvailability.READY
        }

        val diagnostic = when (nextAvailability) {
            ShizukuAvailability.NOT_INSTALLED -> "Shizuku not installed"
            ShizukuAvailability.NOT_RUNNING -> "Shizuku not running"
            ShizukuAvailability.NEEDS_PERMISSION -> "Authorization required"
            ShizukuAvailability.READY -> "Ready"
            ShizukuAvailability.ACTIVE -> current.activeRouteSummary
            ShizukuAvailability.ERROR -> current.lastDiagnosticMessage
        }

        _state.update {
            it.copy(
                availability = nextAvailability,
                isShizukuInstalled = installed,
                isBinderAlive = binderAlive,
                hasPermission = granted,
                isServiceBound = userService != null,
                lastDiagnosticMessage = diagnostic,
            )
        }

        if (binderAlive && granted && userService == null) {
            ensureUserServiceBindAsync()
        }
        notifyQuickTileChanged()
    }

    fun requestPermission(): Boolean {
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!binderAlive) {
            refreshStatus()
            return false
        }
        if (hasShizukuPermissionSafe()) {
            refreshStatus()
            return true
        }
        return runCatching {
            if (!Shizuku.isPreV11()) {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    /**
     * Samsung Separate App Sound model:
     * Routes ONLY the chosen app to the connected Bluetooth device and forces ALL other apps
     * on the phone to play through Phone Speaker as if Bluetooth were not connected.
     */
    suspend fun applyExclusiveBluetoothSplit(
        btAppPackage: String,
        btAppLabel: String,
        btAppUid: Int,
        btDeviceId: Int,
        speakerDeviceId: Int,
        otherMediaPackagesToProtect: List<String>,
        autoApplyMultiSound: Boolean,
    ): Result<String> = withContext(Dispatchers.IO) {
        val service = getOrBindService()
            ?: return@withContext Result.failure(
                IllegalStateException("Shizuku routing worker unavailable. Make sure Shizuku is running and authorized."),
            )

        val clientAppUid = context.applicationInfo.uid
        val rawResponse = runCatching {
            service.applyExclusiveBluetoothSplit(
                btAppUid,
                btAppLabel,
                btDeviceId,
                speakerDeviceId,
                clientAppUid,
            )
        }.getOrElse { e ->
            return@withContext Result.failure(
                IllegalStateException("Shizuku IPC failed: ${e.localizedMessage ?: "disconnected"}"),
            )
        }

        if (rawResponse.startsWith("OK|")) {
            val parts = rawResponse.split("|", limit = 3)
            val strategy = parts.getOrElse(1) { "Exclusive Split" }
            val summary = parts.getOrElse(2) { "$btAppLabel → Connected BT • Others → Speaker" }

            val ignoredNow = _state.value.multiSoundIgnoredPackages.toMutableSet()
            if (autoApplyMultiSound) {
                // Keep the chosen Bluetooth app able to play normally, and stop other media/social apps from pausing it
                otherMediaPackagesToProtect
                    .filter { it != btAppPackage && it != context.packageName }
                    .distinct()
                    .forEach { pkg ->
                        val res = runCatching { service.setMultiSoundIgnore(pkg, true) }.getOrNull()
                        if (res != null && res.startsWith("OK|")) {
                            ignoredNow.add(pkg)
                        }
                    }
            }

            _state.update {
                it.copy(
                    availability = ShizukuAvailability.ACTIVE,
                    activeBtAppPackage = btAppPackage,
                    activeBtAppLabel = btAppLabel,
                    activeRoutePackages = setOf(btAppPackage),
                    activeRouteSummary = summary,
                    activeStrategyLabel = strategy,
                    multiSoundIgnoredPackages = ignoredNow,
                    lastDiagnosticMessage = "$strategy: $summary",
                )
            }
            notifyQuickTileChanged()
            Result.success(summary)
        } else {
            val errDetail = rawResponse.removePrefix("ERR|").ifBlank { "AudioPolicy registration failed." }
            _state.update {
                it.copy(
                    availability = ShizukuAvailability.ERROR,
                    activeBtAppPackage = null,
                    activeBtAppLabel = null,
                    activeRoutePackages = emptySet(),
                    activeRouteSummary = "",
                    activeStrategyLabel = "",
                    lastDiagnosticMessage = errDetail,
                )
            }
            notifyQuickTileChanged()
            Result.failure(IllegalStateException(errDetail))
        }
    }

    suspend fun clearTrueSplit(): Result<String> = withContext(Dispatchers.IO) {
        val service = userService
        if (service != null) {
            runCatching { service.clearSplitRoutes() }
        }
        _state.update { current ->
            current.copy(
                availability = computeBaseAvailability(
                    current.isShizukuInstalled,
                    current.isBinderAlive,
                    current.hasPermission,
                ),
                activeBtAppPackage = null,
                activeBtAppLabel = null,
                activeRoutePackages = emptySet(),
                activeRouteSummary = "",
                activeStrategyLabel = "",
                lastDiagnosticMessage = "Split Audio off",
            )
        }
        notifyQuickTileChanged()
        Result.success("Split Audio off")
    }

    suspend fun setMultiSoundIgnore(packageName: String, ignore: Boolean): Result<String> =
        withContext(Dispatchers.IO) {
            val service = getOrBindService()
                ?: return@withContext Result.failure(
                    IllegalStateException("Start and authorize Shizuku first to toggle Multi-Sound automatically."),
                )
            val response = runCatching {
                service.setMultiSoundIgnore(packageName, ignore)
            }.getOrElse { e ->
                return@withContext Result.failure(e)
            }

            if (response.startsWith("OK|")) {
                _state.update { current ->
                    val updated = current.multiSoundIgnoredPackages.toMutableSet()
                    if (ignore) updated.add(packageName) else updated.remove(packageName)
                    current.copy(
                        multiSoundIgnoredPackages = updated,
                        lastDiagnosticMessage = response.substringAfterLast("|"),
                    )
                }
                Result.success(
                    if (ignore) "Multi-Sound enabled for $packageName (reopen app once if already playing)"
                    else "Default Audio Focus restored for $packageName",
                )
            } else {
                Result.failure(IllegalStateException(response.removePrefix("ERR|")))
            }
        }

    suspend fun restoreAllMultiSoundFocus(packages: List<String>): Result<String> = withContext(Dispatchers.IO) {
        val service = getOrBindService()
            ?: return@withContext Result.failure(
                IllegalStateException("Start and authorize Shizuku first to restore Audio Focus."),
            )
        var restored = 0
        packages.distinct().forEach { pkg ->
            val res = runCatching { service.setMultiSoundIgnore(pkg, false) }.getOrNull()
            if (res != null && res.startsWith("OK|")) restored++
        }
        _state.update {
            it.copy(
                multiSoundIgnoredPackages = emptySet(),
                lastDiagnosticMessage = "Restored default Audio Focus for $restored app(s).",
            )
        }
        Result.success("Restored default Audio Focus for $restored app(s)")
    }

    suspend fun refreshMultiSoundStates(packageNames: List<String>) = withContext(Dispatchers.IO) {
        val service = userService ?: return@withContext
        val ignored = mutableSetOf<String>()
        packageNames.distinct().forEach { pkg ->
            val isIgnored = runCatching { service.isMultiSoundIgnored(pkg) }.getOrDefault(false)
            if (isIgnored) ignored.add(pkg)
        }
        _state.update { it.copy(multiSoundIgnoredPackages = ignored) }
    }

    suspend fun fetchLiveDiagnostics(): String = withContext(Dispatchers.IO) {
        val service = userService
        val localSummary = buildString {
            val s = _state.value
            appendLine("Shizuku Installed: ${s.isShizukuInstalled}")
            appendLine("Shizuku Running (Binder): ${s.isBinderAlive}")
            appendLine("Permission Granted: ${s.hasPermission}")
            appendLine("Worker Bound: ${s.isServiceBound}")
        }
        if (service == null) {
            localSummary + "Status: ${_state.value.lastDiagnosticMessage}"
        } else {
            val remote = runCatching { service.diagnosticSummary }.getOrElse { "Remote check error: ${it.message}" }
            localSummary + remote
        }
    }

    fun release() {
        runCatching { userService?.clearSplitRoutes() }
        runCatching { Shizuku.unbindUserService(userServiceArgs, serviceConnection, true) }
        runCatching { Shizuku.removeBinderReceivedListener(binderReceivedListener) }
        runCatching { Shizuku.removeBinderDeadListener(binderDeadListener) }
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionResultListener) }
        userService = null
    }

    private fun ensureUserServiceBindAsync() {
        if (userService != null || bindDeferred != null) return
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return
        if (!hasShizukuPermissionSafe()) return
        val deferred = CompletableDeferred<ISplitRoutingUserService?>()
        bindDeferred = deferred
        runCatching {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        }.onFailure { e ->
            bindDeferred = null
            deferred.complete(null)
            _state.update {
                it.copy(lastDiagnosticMessage = "Could not bind Shizuku worker: ${e.localizedMessage ?: "unknown"}")
            }
        }
    }

    private suspend fun getOrBindService(): ISplitRoutingUserService? {
        userService?.let { existing ->
            if (existing.asBinder().pingBinder()) return existing
            userService = null
        }
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return null
        if (!hasShizukuPermissionSafe()) return null

        val deferred = bindDeferred ?: CompletableDeferred<ISplitRoutingUserService?>().also { created ->
            bindDeferred = created
            runCatching {
                Shizuku.bindUserService(userServiceArgs, serviceConnection)
            }.onFailure {
                bindDeferred = null
                created.complete(null)
            }
        }
        return withTimeoutOrNull(4_000L) { deferred.await() }
    }

    private fun isShizukuAppInstalled(): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE_NAME, 0)
            true
        }.getOrDefault(false)
    }

    private fun hasShizukuPermissionSafe(): Boolean {
        return runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    private fun computeBaseAvailability(
        installed: Boolean,
        binderAlive: Boolean,
        hasPermission: Boolean,
    ): ShizukuAvailability = when {
        !binderAlive && !installed -> ShizukuAvailability.NOT_INSTALLED
        !binderAlive -> ShizukuAvailability.NOT_RUNNING
        !hasPermission -> ShizukuAvailability.NEEDS_PERMISSION
        else -> ShizukuAvailability.READY
    }

    private fun notifyQuickTileChanged() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                TileService.requestListeningState(
                    context,
                    ComponentName(context, SplitSoundsTileService::class.java),
                )
            }
        }
    }

    companion object {
        const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"
        // Official GitHub Releases (v13.6.0+ works on Android 16; Google Play build is outdated and blocked on Pixel Android 16)
        const val SHIZUKU_GITHUB_URL = "https://github.com/RikkaApps/Shizuku/releases"
        const val SHIZUKU_USB_START_CMD = "adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh"
        private const val SHIZUKU_PERMISSION_REQUEST_CODE = 4201
    }
}
