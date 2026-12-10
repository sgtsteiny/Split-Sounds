package com.example.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.service.quicksettings.TileService
import com.example.BuildConfig
import com.example.audio.CastVolumeController
import com.example.audio.PcmGainScaler
import com.example.tile.SplitSoundsTileService
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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

    @Volatile
    private var localPipeReadFd: ParcelFileDescriptor? = null

    @Volatile
    private var localPipeAudioTrack: AudioTrack? = null

    @Volatile
    private var localPipeThread: Thread? = null

    private val localPipeRunning = AtomicBoolean(false)
    private val localPipeBytesPlayed = AtomicLong(0L)

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val castVolumeController = CastVolumeController(context)

    @Volatile
    private var currentLoopbackGain: Float = 1.0f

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
            castVolumeController.stop()
            stopLocalPipePlayer()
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
        castVolumeController.stop()
        stopLocalPipePlayer()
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

        castVolumeController.stop()
        stopLocalPipePlayer()
        if (_state.value.availability == ShizukuAvailability.ACTIVE) {
            runCatching { service.clearSplitRoutes() }
        }

        // Snapshot current Bluetooth Media volume before Split Audio switches default strategy to Phone Speaker
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val preSplitVol = runCatching { audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull() ?: -1
        val preSplitMax = runCatching { audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrNull()
            ?.coerceAtLeast(1) ?: CastVolumeController.MAX_STEPS
        val initialBtCastStep = if (preSplitVol >= 0) {
            ((preSplitVol.toFloat() / preSplitMax.toFloat()) * CastVolumeController.MAX_STEPS)
                .roundToInt()
                .coerceIn(0, CastVolumeController.MAX_STEPS)
        } else {
            CastVolumeController.MAX_STEPS
        }
        val initialBtGain = CastVolumeController.stepToGain(initialBtCastStep)
        currentLoopbackGain = initialBtGain
        runCatching { service.setLoopbackVolume(initialBtGain) }

        val clientAppUid = context.applicationInfo.uid
        val pipePair = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull()
        val pipeReadFd = pipePair?.getOrNull(0)
        val pipeWriteFd = pipePair?.getOrNull(1)

        val rawResponse = try {
            runCatching {
                service.applyExclusiveBluetoothSplit(
                    btAppUid,
                    btAppLabel,
                    btDeviceId,
                    speakerDeviceId,
                    clientAppUid,
                    pipeWriteFd,
                )
            }.getOrElse { e ->
                runCatching { pipeReadFd?.close() }
                return@withContext Result.failure(
                    IllegalStateException("Shizuku IPC failed: ${e.localizedMessage ?: "disconnected"}"),
                )
            }
        } finally {
            // Close our client copy of the write end; Shizuku dup()'d its own copy if using pipe mode.
            runCatching { pipeWriteFd?.close() }
        }

        if (rawResponse.startsWith("OK|") || rawResponse.startsWith("OK_PIPE|")) {
            val isPipe = rawResponse.startsWith("OK_PIPE|")
            val strategy: String
            val summary: String

            if (isPipe) {
                val parts = rawResponse.split("|", limit = 4)
                val targetDeviceId = parts.getOrNull(1)?.toIntOrNull() ?: speakerDeviceId
                strategy = parts.getOrElse(2) { "Exclusive Loopback (Pipe)" }
                summary = parts.getOrElse(3) { "$btAppLabel → Connected BT • Others → Speaker" }

                val pipeStart = startLocalPipePlayer(pipeReadFd, targetDeviceId)
                if (!pipeStart.first) {
                    runCatching { pipeReadFd?.close() }
                    runCatching { service.clearSplitRoutes() }
                    val errDetail = "Local AudioTrack pipe failed: ${pipeStart.second}"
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
                    return@withContext Result.failure(IllegalStateException(errDetail))
                }
            } else {
                runCatching { pipeReadFd?.close() }
                val parts = rawResponse.split("|", limit = 3)
                strategy = parts.getOrElse(1) { "Exclusive Split" }
                summary = parts.getOrElse(2) { "$btAppLabel → Connected BT • Others → Speaker" }
            }

            val ignoredNow = _state.value.multiSoundIgnoredPackages.toMutableSet()
            if (autoApplyMultiSound) {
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

            val isBtLoopback = strategy.contains("BT", ignoreCase = true)
            val castSliderTitle = if (isBtLoopback) {
                "$btAppLabel (Bluetooth)"
            } else {
                "Phone Speaker"
            }
            val startCastStep = if (isBtLoopback) initialBtCastStep else CastVolumeController.MAX_STEPS
            castVolumeController.start(
                title = castSliderTitle,
                subtitle = "Split Sounds",
                initialStep = startCastStep,
            ) { gain ->
                applyLiveLoopbackGain(gain)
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
            runCatching { pipeReadFd?.close() }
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
        castVolumeController.stop()
        stopLocalPipePlayer()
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
            if (localPipeRunning.get()) {
                val routed = runCatching { localPipeAudioTrack?.routedDevice }.getOrNull()
                val routedLabel = routed?.let {
                    val name = it.productName?.toString()?.takeIf { n -> n.isNotBlank() } ?: "Device"
                    "$name (type=${it.type}, id=${it.id})"
                } ?: "unknown"
                appendLine("Local Pipe Playback: active (${localPipeThread?.isAlive == true})")
                appendLine("Local Routed Output: $routedLabel")
                appendLine("Local PCM Played: ${localPipeBytesPlayed.get() / 1024L} KB")
            }
            if (castVolumeController.isActive) {
                val gainPct = (castVolumeController.currentGain * 100f).roundToInt()
                appendLine(
                    "Cast Slider Volume: ${castVolumeController.currentStep}/${CastVolumeController.MAX_STEPS} " +
                        "(gain=$gainPct%, events=${castVolumeController.receivedCallbacks})",
                )
            }
        }
        if (service == null) {
            localSummary + "Status: ${_state.value.lastDiagnosticMessage}"
        } else {
            val remote = runCatching { service.diagnosticSummary }.getOrElse { "Remote check error: ${it.message}" }
            localSummary + remote
        }
    }

    fun release() {
        castVolumeController.stop()
        stopLocalPipePlayer()
        runCatching { userService?.clearSplitRoutes() }
        runCatching { Shizuku.unbindUserService(userServiceArgs, serviceConnection, true) }
        runCatching { Shizuku.removeBinderReceivedListener(binderReceivedListener) }
        runCatching { Shizuku.removeBinderDeadListener(binderDeadListener) }
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionResultListener) }
        userService = null
    }

    private fun applyLiveLoopbackGain(gain: Float) {
        val clamped = gain.coerceIn(0f, 1f)
        currentLoopbackGain = clamped
        val remoteService = userService
        if (remoteService != null) {
            ioScope.launch {
                runCatching { remoteService.setLoopbackVolume(clamped) }
            }
        }
    }

    private fun startLocalPipePlayer(
        readFd: ParcelFileDescriptor?,
        targetDeviceId: Int,
    ): Pair<Boolean, String> {
        if (readFd == null) return false to "Pipe read FD unavailable"
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return false to "AudioManager unavailable"
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val targetDevice = outputs.firstOrNull { it.id == targetDeviceId }
            ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?: return false to "Target output device not found"

        val trackAttrsBuilder = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            trackAttrsBuilder.setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
        }
        val trackAttrs = trackAttrsBuilder.build()

        val trackFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(LOCAL_SAMPLE_RATE_HZ)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()

        val minBuf = AudioTrack.getMinBufferSize(
            LOCAL_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(3840)

        val isBluetoothTarget = isBluetoothMediaDevice(targetDevice)
        val trackModes = if (isBluetoothTarget) {
            // Never request LOW_LATENCY for Bluetooth A2DP / LE Audio so AudioFlinger routes to BT, not Speaker.
            listOf(false to (minBuf * 2))
        } else {
            listOf(true to minBuf, false to (minBuf * 2))
        }

        var builtTrack: AudioTrack? = null
        var lastErr = ""
        for ((lowLatency, bufSize) in trackModes) {
            val candidate = runCatching {
                val builder = AudioTrack.Builder()
                    .setAudioAttributes(trackAttrs)
                    .setAudioFormat(trackFormat)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufSize)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder.setPerformanceMode(
                        if (lowLatency) AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
                        else AudioTrack.PERFORMANCE_MODE_NONE,
                    )
                }
                builder.build()
            }.getOrElse { e ->
                lastErr = e.message ?: e.javaClass.simpleName
                null
            }
            if (candidate != null && candidate.state == AudioTrack.STATE_INITIALIZED) {
                builtTrack = candidate
                break
            }
            runCatching { candidate?.release() }
        }

        val audioTrack = builtTrack ?: return false to lastErr.ifBlank { "Cannot create local AudioTrack" }
        if (!audioTrack.setPreferredDevice(targetDevice)) {
            runCatching { audioTrack.release() }
            return false to "setPreferredDevice failed"
        }

        runCatching { audioTrack.setVolume(1.0f) }
        runCatching { audioTrack.play() }.onFailure { e ->
            runCatching { audioTrack.release() }
            return false to (e.message ?: e.javaClass.simpleName)
        }

        localPipeReadFd = readFd
        localPipeAudioTrack = audioTrack
        localPipeBytesPlayed.set(0L)
        localPipeRunning.set(true)

        val worker = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val buffer = ByteArray(LOCAL_PCM_CHUNK_BYTES)
            var carryBytes = 0
            var smoothedGain = currentLoopbackGain
            runCatching {
                FileInputStream(readFd.fileDescriptor).use { input ->
                    while (localPipeRunning.get() && !Thread.currentThread().isInterrupted) {
                        val read = input.read(buffer, carryBytes, buffer.size - carryBytes)
                        if (read > 0) {
                            val totalBytes = carryBytes + read
                            val alignedBytes = totalBytes and 3.inv()
                            val nextCarry = totalBytes - alignedBytes
                            if (alignedBytes > 0) {
                                smoothedGain = PcmGainScaler.applyStereoPcm16GainRamp(
                                    buffer = buffer,
                                    byteCount = alignedBytes,
                                    startGain = smoothedGain,
                                    endGain = currentLoopbackGain,
                                )
                                val written = runCatching {
                                    audioTrack.write(buffer, 0, alignedBytes, AudioTrack.WRITE_BLOCKING)
                                }.getOrDefault(-1)
                                if (written < 0) break
                                if (written > 0) localPipeBytesPlayed.addAndGet(written.toLong())
                            }
                            if (nextCarry > 0) {
                                System.arraycopy(buffer, alignedBytes, buffer, 0, nextCarry)
                            }
                            carryBytes = nextCarry
                        } else if (read < 0) {
                            break
                        }
                    }
                }
            }
        }, "SplitSoundsLocalPipeOut")
        worker.isDaemon = true
        localPipeThread = worker
        worker.start()

        return true to "Active"
    }

    private fun stopLocalPipePlayer() {
        localPipeRunning.set(false)
        val fd = localPipeReadFd
        val track = localPipeAudioTrack
        val worker = localPipeThread

        runCatching { fd?.close() }
        runCatching {
            track?.pause()
            track?.flush()
            track?.stop()
        }
        runCatching { worker?.interrupt() }
        runCatching { worker?.join(300L) }
        runCatching { track?.release() }

        localPipeReadFd = null
        localPipeAudioTrack = null
        localPipeThread = null
        localPipeBytesPlayed.set(0L)
    }

    private fun isBluetoothMediaDevice(device: AudioDeviceInfo): Boolean {
        val type = device.type
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_HEARING_AID) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        ) return true
        return false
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
        // Official GitHub Releases (v13.6.0+ works on Android 16/17; Google Play build is outdated)
        const val SHIZUKU_GITHUB_URL = "https://github.com/RikkaApps/Shizuku/releases"
        const val SHIZUKU_USB_START_CMD = "adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh"
        private const val SHIZUKU_PERMISSION_REQUEST_CODE = 4201
        private const val LOCAL_SAMPLE_RATE_HZ = 48_000
        private const val LOCAL_PCM_CHUNK_BYTES = 3840
    }
}
