package com.example.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.example.BuildConfig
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
                        "Shizuku routing worker connected (ready for True Split)."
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
                    activeRoutePackages = emptySet(),
                    activeRouteSummary = "",
                    activeStrategyLabel = "",
                    availability = if (current.isBinderAlive && current.hasPermission) {
                        ShizukuAvailability.READY
                    } else {
                        computeBaseAvailability(current.isShizukuInstalled, current.isBinderAlive, current.hasPermission)
                    },
                    lastDiagnosticMessage = "Shizuku routing worker disconnected.",
                )
            }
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
                activeRoutePackages = emptySet(),
                activeRouteSummary = "",
                activeStrategyLabel = "",
                availability = if (current.isShizukuInstalled) {
                    ShizukuAvailability.NOT_RUNNING
                } else {
                    ShizukuAvailability.NOT_INSTALLED
                },
                lastDiagnosticMessage = "Shizuku service stopped.",
            )
        }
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
            current.activeRoutePackages.isNotEmpty() && userService != null -> ShizukuAvailability.ACTIVE
            else -> ShizukuAvailability.READY
        }

        val diagnostic = when (nextAvailability) {
            ShizukuAvailability.NOT_INSTALLED ->
                "Shizuku app not detected. Install Shizuku to unlock exclusive True Split routing."
            ShizukuAvailability.NOT_RUNNING ->
                "Shizuku is installed but not running. Start Shizuku next time you have brief Wi-Fi or a USB cable."
            ShizukuAvailability.NEEDS_PERMISSION ->
                "Shizuku is running! Tap Authorize to grant Split Sounds True Split audio routing."
            ShizukuAvailability.READY ->
                if (userService != null) "Shizuku ready • Exclusive AudioPolicy worker connected."
                else "Shizuku ready • Tap Start True Split to activate exclusive routing."
            ShizukuAvailability.ACTIVE ->
                "True Split active (${current.activeStrategyLabel}): ${current.activeRouteSummary}"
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

    suspend fun applyTrueSplit(
        routes: List<ResolvedSplitRoute>,
        autoApplyMultiSound: Boolean,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (routes.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Add and enable at least one app route first."))
        }
        val service = getOrBindService()
            ?: return@withContext Result.failure(
                IllegalStateException("Shizuku routing worker is unavailable. Make sure Shizuku is running and authorized."),
            )

        val uids = routes.map { it.uid }.toIntArray()
        val deviceIds = routes.map { it.targetDeviceId }.toIntArray()
        val labels = routes.map { it.appLabel }.toTypedArray()

        val rawResponse = runCatching {
            service.applySplitRoutes(uids, deviceIds, labels)
        }.getOrElse { e ->
            return@withContext Result.failure(
                IllegalStateException("Shizuku IPC failed: ${e.localizedMessage ?: "disconnected"}"),
            )
        }

        if (rawResponse.startsWith("OK|")) {
            val parts = rawResponse.split("|", limit = 3)
            val strategy = parts.getOrElse(1) { "AudioPolicy" }
            val summary = parts.getOrElse(2) { "${routes.size} app(s) split" }

            val ignoredNow = _state.value.multiSoundIgnoredPackages.toMutableSet()
            if (autoApplyMultiSound) {
                routes.forEach { route ->
                    val focusRes = runCatching { service.setMultiSoundIgnore(route.packageName, true) }.getOrNull()
                    if (focusRes != null && focusRes.startsWith("OK|")) {
                        ignoredNow.add(route.packageName)
                    }
                }
            }

            _state.update {
                it.copy(
                    availability = ShizukuAvailability.ACTIVE,
                    activeRoutePackages = routes.map { r -> r.packageName }.toSet(),
                    activeRouteSummary = summary,
                    activeStrategyLabel = strategy,
                    multiSoundIgnoredPackages = ignoredNow,
                    lastDiagnosticMessage = "True Split active ($strategy): $summary",
                )
            }
            Result.success("True Split active ($strategy): $summary")
        } else {
            val errDetail = rawResponse.removePrefix("ERR|").ifBlank { "Android rejected AudioPolicy registration." }
            _state.update {
                it.copy(
                    availability = ShizukuAvailability.ERROR,
                    activeRoutePackages = emptySet(),
                    activeRouteSummary = "",
                    activeStrategyLabel = "",
                    lastDiagnosticMessage = errDetail,
                )
            }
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
                activeRoutePackages = emptySet(),
                activeRouteSummary = "",
                activeStrategyLabel = "",
                lastDiagnosticMessage = "True Split stopped. All apps returned to default Pixel routing.",
            )
        }
        Result.success("True Split stopped")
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
                    if (ignore) "Multi-Sound enabled for $packageName (force-stop & reopen app once)"
                    else "Default Audio Focus restored for $packageName",
                )
            } else {
                Result.failure(IllegalStateException(response.removePrefix("ERR|")))
            }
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

    companion object {
        const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"
        const val SHIZUKU_PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api"
        const val SHIZUKU_GITHUB_URL = "https://github.com/RikkaApps/Shizuku/releases"
        const val SHIZUKU_USB_START_CMD = "adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh"
        private const val SHIZUKU_PERMISSION_REQUEST_CODE = 4201
    }
}
