package com.example.shizuku

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import com.example.audio.PcmGainScaler
import java.io.BufferedReader
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.system.exitProcess

/**
 * Privileged Shizuku UserService running under com.android.shell (UID 2000) without root.
 * Implements 3-tier Samsung-style "One Bluetooth App + Phone Speaker Default" separation:
 *  - Tier 1 (Primary): Speaker Default Strategy (setPreferredDeviceForStrategy -> Phone Speaker)
 *    + Single-UID BT Loopback (48kHz stereo -> Connected Bluetooth).
 *    All other apps play 100% natively on Phone Speaker so Android's Media slider controls Phone
 *    Speaker volume, while the chosen BT app streams through our Bluetooth loopback AudioTrack
 *    whose gain is controlled live by the Pixel system Cast slider.
 *  - Tier 2 (Fallback): Exclusive Pure-Loopback Detach (ROUTE_FLAG_LOOP_BACK -> Phone Speaker)
 *  - Tier 3 (Legacy Fallback): Dual Render Mix AudioPolicy (ROUTE_FLAG_RENDER)
 */
@Keep
class SplitRoutingUserService : ISplitRoutingUserService.Stub {

    private data class PumpStartResult(
        val success: Boolean,
        val usedPipe: Boolean,
        val targetDeviceId: Int,
        val detail: String,
    )

    private val rawContext: Context?

    @Volatile
    private var policyHandlerThread: HandlerThread? = null

    @Volatile
    private var activePolicy: Any? = null

    @Volatile
    private var activeAudioRecord: AudioRecord? = null

    @Volatile
    private var activeAudioTrack: AudioTrack? = null

    @Volatile
    private var activePipeWriteFd: ParcelFileDescriptor? = null

    @Volatile
    private var pumpThread: Thread? = null

    private val pumpRunning = AtomicBoolean(false)

    private val capturedPcmBytes = AtomicLong(0L)

    @Volatile
    private var overriddenStrategies: List<Any> = emptyList()

    @Volatile
    private var activeStrategy: String = "Idle"

    @Volatile
    private var activeSummary: String = "No active Split Audio policy"

    @Volatile
    private var activeAffinityUids: List<Int> = emptyList()

    @Volatile
    private var lastAttemptTrace: String = ""

    @Volatile
    private var currentLoopbackGain: Float = 1.0f

    @Volatile
    private var savedPreSplitBtVolume: Int = -1

    @Volatile
    private var btHardwareCeilingRaised: Boolean = false

    @Keep
    constructor() {
        this.rawContext = obtainSystemContext()
    }

    @Keep
    constructor(context: Context) {
        this.rawContext = context
    }

    override fun destroy() {
        clearSplitRoutesInternal()
        quitPolicyLooper()
        exitProcess(0)
    }

    override fun exit() {
        clearSplitRoutesInternal()
        quitPolicyLooper()
        exitProcess(0)
    }

    @Synchronized
    override fun applyExclusiveBluetoothSplit(
        btAppUid: Int,
        btAppLabel: String?,
        btDeviceId: Int,
        speakerDeviceId: Int,
        clientAppUid: Int,
        pcmPipeWriteFd: ParcelFileDescriptor?,
    ): String {
        try {
            val ctx = resolvePrivilegedContext()
                ?: return "ERR|Unable to obtain Android shell context inside Shizuku process."
            val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return "ERR|AudioManager service unavailable inside Shizuku process."

            clearSplitRoutesInternal(audioManager)

            if (btAppUid <= 0) {
                return "ERR|Selected Bluetooth app UID is invalid."
            }

            val allOutputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val btDevice = findPreferredBluetoothMediaDevice(allOutputs, btDeviceId)
                ?: return "ERR|No connected Bluetooth media audio device found."

            val speakerDevice = allOutputs.firstOrNull { it.id == speakerDeviceId }
                ?: allOutputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                ?: return "ERR|Built-in phone speaker device unavailable."

            val appName = btAppLabel?.takeIf { it.isNotBlank() } ?: "Selected App"
            val btName = friendlyDeviceName(btDevice)
            val looper = ensurePolicyLooper()
            val traceLines = mutableListOf<String>()

            val excludedUids = buildList {
                add(btAppUid)
                add(Process.myUid())
                if (clientAppUid > 0) add(clientAppUid)
            }.distinct()

            // Tier 1 (Primary): Speaker Default Strategy + Single-UID Exclusive BT Loopback (48kHz stereo)
            // Makes Android's native Media slider control Phone Speaker, while the Cast slider controls BT gain.
            val tier1StrategyBt = tryStartSpeakerStrategyWithBtLoopback(
                context = ctx,
                audioManager = audioManager,
                looper = looper,
                btAppUid = btAppUid,
                btDevice = btDevice,
                speakerDevice = speakerDevice,
                pcmPipeWriteFd = pcmPipeWriteFd,
            )
            if (tier1StrategyBt.success) {
                activeStrategy = if (tier1StrategyBt.usedPipe) "Speaker Default + BT Pipe" else "Speaker Default + BT Loopback"
                activeSummary = "$appName → $btName • All other audio → Phone Speaker"
                lastAttemptTrace = "T1-StrategyBT: ${tier1StrategyBt.detail}"
                return if (tier1StrategyBt.usedPipe) {
                    "OK_PIPE|${tier1StrategyBt.targetDeviceId}|$activeStrategy|$activeSummary"
                } else {
                    "OK|$activeStrategy|$activeSummary"
                }
            }
            traceLines.add("T1-StrategyBT: ${tier1StrategyBt.detail}")

            // Tier 2a (Fallback): Exclusive Pure-Loopback Detach (Full usages, 48kHz stereo) -> Phone Speaker
            val tier2Full = tryStartExclusiveSpeakerLoopback(
                context = ctx,
                audioManager = audioManager,
                looper = looper,
                excludedUids = excludedUids,
                speakerDevice = speakerDevice,
                usages = FULL_SPEAKER_USAGES,
                pcmPipeWriteFd = pcmPipeWriteFd,
            )
            if (tier2Full.success) {
                activeStrategy = if (tier2Full.usedPipe) "Exclusive Loopback (Pipe)" else "Exclusive Loopback"
                activeSummary = "$appName → $btName • All other audio → Phone Speaker"
                lastAttemptTrace = (traceLines + "T2-Full: ${tier2Full.detail}").joinToString(" | ")
                return if (tier2Full.usedPipe) {
                    "OK_PIPE|${tier2Full.targetDeviceId}|$activeStrategy|$activeSummary"
                } else {
                    "OK|$activeStrategy|$activeSummary"
                }
            }
            traceLines.add("T2-Full: ${tier2Full.detail}")

            // Tier 2b (Fallback): Core Media/Game/Unknown Loopback (48kHz stereo) -> Phone Speaker
            val tier2Core = tryStartExclusiveSpeakerLoopback(
                context = ctx,
                audioManager = audioManager,
                looper = looper,
                excludedUids = excludedUids,
                speakerDevice = speakerDevice,
                usages = CORE_MEDIA_USAGES,
                pcmPipeWriteFd = pcmPipeWriteFd,
            )
            if (tier2Core.success) {
                activeStrategy = if (tier2Core.usedPipe) "Exclusive Media Loopback (Pipe)" else "Exclusive Media Loopback"
                activeSummary = "$appName → $btName • Other media → Phone Speaker"
                lastAttemptTrace = (traceLines + "T2-Core: ${tier2Core.detail}").joinToString(" | ")
                return if (tier2Core.usedPipe) {
                    "OK_PIPE|${tier2Core.targetDeviceId}|$activeStrategy|$activeSummary"
                } else {
                    "OK|$activeStrategy|$activeSummary"
                }
            }
            traceLines.add("T2-Core: ${tier2Core.detail}")

            // Tier 3 (Legacy Fallback): Dual Render Mix AudioPolicy
            val tier3 = tryRegisterExclusiveDualMixPolicy(
                context = ctx,
                audioManager = audioManager,
                looper = looper,
                btAppUid = btAppUid,
                btDevice = btDevice,
                speakerDevice = speakerDevice,
            )
            if (tier3.first) {
                activeStrategy = "Dual Render Mix"
                activeSummary = "$appName → $btName • All other audio → Phone Speaker"
                lastAttemptTrace = (traceLines + "T3: ${tier3.second}").joinToString(" | ")
                return "OK|$activeStrategy|$activeSummary"
            }
            traceLines.add("T3-Render: ${tier3.second}")

            val audioServiceHint = readRecentAudioPolicyLogcat()
            val combinedTrace = traceLines.joinToString(" | ") +
                if (audioServiceHint.isNotBlank()) " | Log: $audioServiceHint" else ""

            activeStrategy = "Failed"
            activeSummary = combinedTrace
            lastAttemptTrace = combinedTrace
            return "ERR|$combinedTrace"
        } finally {
            // Always close incoming Binder FD; Path B duplicates its own FD if kept active.
            runCatching { pcmPipeWriteFd?.close() }
        }
    }

    @Synchronized
    override fun applySplitRoutes(
        uids: IntArray?,
        targetDeviceIds: IntArray?,
        labels: Array<out String>?,
    ): String {
        val ctx = resolvePrivilegedContext()
            ?: return "ERR|Unable to obtain Android shell context inside Shizuku process."
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return "ERR|AudioManager service unavailable inside Shizuku process."

        clearSplitRoutesInternal(audioManager)

        if (uids == null || targetDeviceIds == null || uids.isEmpty() || uids.size != targetDeviceIds.size) {
            return "ERR|No valid app routes supplied."
        }

        val allOutputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val resolvedPairs = mutableListOf<Triple<Int, AudioDeviceInfo, String>>()
        for (i in uids.indices) {
            val uid = uids[i]
            val devId = targetDeviceIds[i]
            val label = labels?.getOrNull(i) ?: "UID $uid"
            val device = allOutputs.firstOrNull { it.id == devId }
            if (uid > 0 && device != null) {
                resolvedPairs.add(Triple(uid, device, label))
            }
        }

        if (resolvedPairs.isEmpty()) {
            return "ERR|Target output hardware device is no longer connected."
        }

        val looper = ensurePolicyLooper()
        val tier1Result = tryRegisterRenderMixPolicy(ctx, audioManager, looper, resolvedPairs)
        if (tier1Result.first) {
            activeStrategy = "AudioPolicy Render Mix"
            activeSummary = resolvedPairs.joinToString(", ") { (_, dev, label) ->
                "$label → ${friendlyDeviceName(dev)}"
            }
            return "OK|$activeStrategy|$activeSummary"
        }

        activeStrategy = "Failed"
        activeSummary = "RenderMix: ${tier1Result.second}"
        lastAttemptTrace = activeSummary
        return "ERR|$activeSummary"
    }

    @Synchronized
    override fun clearSplitRoutes(): String {
        val ctx = resolvePrivilegedContext()
        val audioManager = ctx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        clearSplitRoutesInternal(audioManager)
        return "OK|Cleared|Split Audio policy unregistered and default Pixel routing restored."
    }

    override fun setLoopbackVolume(gain: Float) {
        currentLoopbackGain = gain.coerceIn(0f, 1f)
    }

    override fun setMultiSoundIgnore(packageName: String?, ignore: Boolean): String {
        val pkg = packageName?.trim().orEmpty()
        if (!PACKAGE_REGEX.matches(pkg)) {
            return "ERR|Invalid package name."
        }
        val mode = if (ignore) "ignore" else "allow"
        return runCatching {
            val process = ProcessBuilder("cmd", "appops", "set", pkg, "TAKE_AUDIO_FOCUS", mode)
                .redirectErrorStream(true)
                .start()
            val output = readProcessOutput(process)
            val exitCode = process.waitFor()
            if (exitCode == 0) {
                "OK|$mode|TAKE_AUDIO_FOCUS set to $mode for $pkg"
            } else {
                "ERR|appops exited $exitCode: ${output.ifBlank { "no output" }}"
            }
        }.getOrElse { e ->
            "ERR|${e.javaClass.simpleName}: ${e.localizedMessage ?: "failed"}"
        }
    }

    override fun isMultiSoundIgnored(packageName: String?): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (!PACKAGE_REGEX.matches(pkg)) return false
        return runCatching {
            val process = ProcessBuilder("cmd", "appops", "get", pkg, "TAKE_AUDIO_FOCUS")
                .redirectErrorStream(true)
                .start()
            val output = readProcessOutput(process)
            process.waitFor()
            output.contains("ignore", ignoreCase = true)
        }.getOrDefault(false)
    }

    override fun getDiagnosticSummary(): String {
        val uid = Process.myUid()
        val ctx = resolvePrivilegedContext()
        val opPkg = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ctx?.opPackageName else ctx?.packageName
        }.getOrNull() ?: ctx?.packageName ?: "null"
        val attrPkg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { ctx?.attributionSource?.packageName }.getOrNull() ?: "null"
        } else {
            opPkg
        }
        val hasModifyRouting = hasPermissionSafe(ctx, "android.permission.MODIFY_AUDIO_ROUTING")
        val hasCaptureOutput = hasPermissionSafe(ctx, "android.permission.CAPTURE_AUDIO_OUTPUT")
        val hasCaptureMedia = hasPermissionSafe(ctx, "android.permission.CAPTURE_MEDIA_OUTPUT")
        val policyActive = activePolicy != null || overriddenStrategies.isNotEmpty()
        val pumpAlive = pumpRunning.get() && (pumpThread?.isAlive == true)
        val shellRoutedDevice = runCatching { activeAudioTrack?.routedDevice }.getOrNull()
        val shellRoutedLabel = shellRoutedDevice?.let { "${friendlyDeviceName(it)} (type=${it.type}, id=${it.id})" }
            ?: if (activePipeWriteFd != null) "Kernel Pipe (app process)" else "none"
        val capturedKb = capturedPcmBytes.get() / 1024L

        return buildString {
            appendLine("Shizuku UID: $uid (${if (uid == 0) "root" else if (uid == 2000) "shell" else "other"})")
            appendLine("Context Package: $opPkg (attr=$attrPkg)")
            appendLine("Perms: MODIFY_ROUTING=$hasModifyRouting, CAPTURE_OUT=$hasCaptureOutput, CAPTURE_MEDIA=$hasCaptureMedia")
            appendLine("Android SDK: ${Build.VERSION.SDK_INT} (Android ${Build.VERSION.RELEASE})")
            appendLine("Split Active: $policyActive ($activeStrategy, pump=$pumpAlive)")
            appendLine("Routed Output: $shellRoutedLabel")
            appendLine("Captured PCM: $capturedKb KB")
            appendLine("Routes: $activeSummary")
            if (lastAttemptTrace.isNotBlank()) {
                append("Trace: $lastAttemptTrace")
            }
        }.trimEnd()
    }

    /**
     * Tier 1 (Primary):
     * Registers a pure ROUTE_FLAG_LOOP_BACK (0x2, NOT LOOP_BACK_RENDER) AudioPolicy at 48kHz stereo
     * matching all specified usages while excluding the chosen BT app UID + shell UID + Split Sounds UID.
     */
    private fun tryStartExclusiveSpeakerLoopback(
        context: Context,
        audioManager: AudioManager,
        looper: Looper,
        excludedUids: List<Int>,
        speakerDevice: AudioDeviceInfo,
        usages: List<Int>,
        pcmPipeWriteFd: ParcelFileDescriptor?,
    ): PumpStartResult {
        var registeredPolicy: Any? = null
        return runCatching {
            val mixingRuleClass = Class.forName("android.media.audiopolicy.AudioMixingRule")
            val mixingRuleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
            val audioMixClass = Class.forName("android.media.audiopolicy.AudioMix")
            val audioMixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
            val audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
            val audioPolicyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")

            val ruleMatchUsage = readStaticIntField(mixingRuleClass, "RULE_MATCH_ATTRIBUTE_USAGE", 0x1)
            val ruleMatchUid = readStaticIntField(mixingRuleClass, "RULE_MATCH_UID", 0x4)
            val mixRolePlayers = readStaticIntField(mixingRuleClass, "MIX_ROLE_PLAYERS", 0)
            val routeFlagLoopBack = readStaticIntField(audioMixClass, "ROUTE_FLAG_LOOP_BACK", 0x2)

            val ruleBuilder = mixingRuleBuilderClass.getConstructor().newInstance()
            runCatching {
                mixingRuleBuilderClass.getMethod("setTargetMixRole", Int::class.javaPrimitiveType)
                    .invoke(ruleBuilder, mixRolePlayers)
            }

            val addUsageRule = mixingRuleBuilderClass.getMethod(
                "addRule",
                AudioAttributes::class.java,
                Int::class.javaPrimitiveType,
            )
            usages.forEach { usage ->
                val attr = AudioAttributes.Builder().setUsage(usage).build()
                addUsageRule.invoke(ruleBuilder, attr, ruleMatchUsage)
            }

            val excludeMixRule = mixingRuleBuilderClass.getMethod(
                "excludeMixRule",
                Int::class.javaPrimitiveType,
                Any::class.java,
            )
            excludedUids.forEach { uid ->
                excludeMixRule.invoke(ruleBuilder, ruleMatchUid, Integer.valueOf(uid))
            }

            val mixingRule = mixingRuleBuilderClass.getMethod("build").invoke(ruleBuilder)

            val loopbackFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()

            val mixBuilder = audioMixBuilderClass.getConstructor(mixingRuleClass).newInstance(mixingRule)
            audioMixBuilderClass.getMethod("setFormat", AudioFormat::class.java)
                .invoke(mixBuilder, loopbackFormat)
            audioMixBuilderClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType)
                .invoke(mixBuilder, routeFlagLoopBack)
            val mix = audioMixBuilderClass.getMethod("build").invoke(mixBuilder)

            val policyBuilder = createPolicyBuilderWithLooper(audioPolicyBuilderClass, context, looper)
            audioPolicyBuilderClass.getMethod("addMix", audioMixClass).invoke(policyBuilder, mix)
            val policy = audioPolicyBuilderClass.getMethod("build").invoke(policyBuilder)

            val status = AudioManager::class.java.getMethod("registerAudioPolicy", audioPolicyClass)
                .invoke(audioManager, policy) as? Int ?: -1
            if (status != AUDIO_MANAGER_SUCCESS) {
                return PumpStartResult(false, false, speakerDevice.id, "registerAudioPolicy returned $status")
            }
            registeredPolicy = policy

            val sinkResult = obtainLoopbackAudioRecordSink(
                context = context,
                policy = policy,
                audioPolicyClass = audioPolicyClass,
                audioMixClass = audioMixClass,
                originalMix = mix,
                loopbackFormat = loopbackFormat,
            )
            val sinkRecord = sinkResult.first
            if (sinkRecord == null) {
                unregisterPolicySafe(audioManager, policy)
                return PumpStartResult(false, false, speakerDevice.id, sinkResult.second)
            }

            val pumpResult = startLoopbackOutput(
                context = context,
                policy = policy,
                audioRecord = sinkRecord,
                targetDevice = speakerDevice,
                pcmPipeWriteFd = pcmPipeWriteFd,
            )
            if (!pumpResult.success) {
                runCatching { sinkRecord.release() }
                unregisterPolicySafe(audioManager, policy)
                return pumpResult
            }

            pumpResult.copy(
                detail = "Pure loopback detach -> Phone Speaker (${usages.size} usages, ${sinkResult.second}, ${pumpResult.detail})",
            )
        }.getOrElse { e ->
            registeredPolicy?.let { unregisterPolicySafe(audioManager, it) }
            val cause = e.cause ?: e
            PumpStartResult(false, false, speakerDevice.id, "${cause.javaClass.simpleName}: ${cause.message ?: "error"}")
        }
    }

    /**
     * Tier 1 (Primary):
     * 1) Snapshots Bluetooth's current STREAM_MUSIC volume before switching strategies.
     * 2) Registers a single-UID ROUTE_FLAG_LOOP_BACK AudioPolicy at 48kHz stereo matching btAppUid
     *    + media usages and outputs its PCM stream to Connected Bluetooth (already scaled to currentLoopbackGain).
     * 3) Raises Bluetooth's hardware STREAM_MUSIC ceiling to max (zero blip since loopback is already attenuated)
     *    so the Pixel Cast slider gets full 0%-100% range.
     * 4) Pins default MEDIA/GAME/NOTIFICATION AudioProductStrategy to Phone Speaker so Android's
     *    native Media slider controls Phone Speaker independently.
     */
    private fun tryStartSpeakerStrategyWithBtLoopback(
        context: Context,
        audioManager: AudioManager,
        looper: Looper,
        btAppUid: Int,
        btDevice: AudioDeviceInfo,
        speakerDevice: AudioDeviceInfo,
        pcmPipeWriteFd: ParcelFileDescriptor?,
    ): PumpStartResult {
        var registeredPolicy: Any? = null
        var raisedBtCeiling = false
        var previousBtVol = -1
        return runCatching {
            previousBtVol = runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(-1)
            val maxBtVol = runCatching { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(-1)

            val mixingRuleClass = Class.forName("android.media.audiopolicy.AudioMixingRule")
            val mixingRuleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
            val audioMixClass = Class.forName("android.media.audiopolicy.AudioMix")
            val audioMixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
            val audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
            val audioPolicyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")

            val ruleMatchUsage = readStaticIntField(mixingRuleClass, "RULE_MATCH_ATTRIBUTE_USAGE", 0x1)
            val ruleMatchUid = readStaticIntField(mixingRuleClass, "RULE_MATCH_UID", 0x4)
            val mixRolePlayers = readStaticIntField(mixingRuleClass, "MIX_ROLE_PLAYERS", 0)
            val routeFlagLoopBack = readStaticIntField(audioMixClass, "ROUTE_FLAG_LOOP_BACK", 0x2)

            val ruleBuilder = mixingRuleBuilderClass.getConstructor().newInstance()
            runCatching {
                mixingRuleBuilderClass.getMethod("setTargetMixRole", Int::class.javaPrimitiveType)
                    .invoke(ruleBuilder, mixRolePlayers)
            }
            val addUsageRule = mixingRuleBuilderClass.getMethod(
                "addRule",
                AudioAttributes::class.java,
                Int::class.javaPrimitiveType,
            )
            BT_APP_MEDIA_USAGES.forEach { usage ->
                val attr = AudioAttributes.Builder().setUsage(usage).build()
                addUsageRule.invoke(ruleBuilder, attr, ruleMatchUsage)
            }
            mixingRuleBuilderClass.getMethod(
                "addMixRule",
                Int::class.javaPrimitiveType,
                Any::class.java,
            ).invoke(ruleBuilder, ruleMatchUid, Integer.valueOf(btAppUid))
            val mixingRule = mixingRuleBuilderClass.getMethod("build").invoke(ruleBuilder)

            val loopbackFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()

            val mixBuilder = audioMixBuilderClass.getConstructor(mixingRuleClass).newInstance(mixingRule)
            audioMixBuilderClass.getMethod("setFormat", AudioFormat::class.java)
                .invoke(mixBuilder, loopbackFormat)
            audioMixBuilderClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType)
                .invoke(mixBuilder, routeFlagLoopBack)
            val btMix = audioMixBuilderClass.getMethod("build").invoke(mixBuilder)

            val policyBuilder = createPolicyBuilderWithLooper(audioPolicyBuilderClass, context, looper)
            audioPolicyBuilderClass.getMethod("addMix", audioMixClass).invoke(policyBuilder, btMix)
            val policy = audioPolicyBuilderClass.getMethod("build").invoke(policyBuilder)

            val status = AudioManager::class.java.getMethod("registerAudioPolicy", audioPolicyClass)
                .invoke(audioManager, policy) as? Int ?: -1
            if (status != AUDIO_MANAGER_SUCCESS) {
                return PumpStartResult(false, false, btDevice.id, "BT loopback registerAudioPolicy returned $status")
            }
            registeredPolicy = policy

            val sinkResult = obtainLoopbackAudioRecordSink(
                context = context,
                policy = policy,
                audioPolicyClass = audioPolicyClass,
                audioMixClass = audioMixClass,
                originalMix = btMix,
                loopbackFormat = loopbackFormat,
            )
            val sinkRecord = sinkResult.first
            if (sinkRecord == null) {
                unregisterPolicySafe(audioManager, policy)
                return PumpStartResult(false, false, btDevice.id, "BT sink: ${sinkResult.second}")
            }

            val pumpResult = startLoopbackOutput(
                context = context,
                policy = policy,
                audioRecord = sinkRecord,
                targetDevice = btDevice,
                pcmPipeWriteFd = pcmPipeWriteFd,
            )
            if (!pumpResult.success) {
                runCatching { sinkRecord.release() }
                unregisterPolicySafe(audioManager, policy)
                return pumpResult
            }

            // Raise Bluetooth's hardware STREAM_MUSIC volume to 100% while STREAM_MUSIC is still BT
            // and the loopback is already scaled to currentLoopbackGain (zero loud blip).
            if (previousBtVol >= 0 && maxBtVol > 0 && previousBtVol < maxBtVol) {
                val raised = runCatching {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxBtVol, 0)
                    true
                }.getOrDefault(false)
                if (raised) {
                    raisedBtCeiling = true
                    savedPreSplitBtVolume = previousBtVol
                    btHardwareCeilingRaised = true
                }
            }

            val strategyApplied = applySpeakerProductStrategy(audioManager, speakerDevice)
            if (!strategyApplied.first) {
                stopLoopbackPumpInternal()
                if (raisedBtCeiling && previousBtVol >= 0) {
                    runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, previousBtVol, 0) }
                    savedPreSplitBtVolume = -1
                    btHardwareCeilingRaised = false
                }
                unregisterPolicySafe(audioManager, policy)
                activePolicy = null
                return PumpStartResult(false, false, btDevice.id, strategyApplied.second)
            }

            pumpResult.copy(
                detail = "Speaker strategy + BT UID loopback (${sinkResult.second}, ${pumpResult.detail})",
            )
        }.getOrElse { e ->
            stopLoopbackPumpInternal()
            clearStrategyOverrideInternal(audioManager)
            if (raisedBtCeiling && previousBtVol >= 0) {
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, previousBtVol, 0) }
                savedPreSplitBtVolume = -1
                btHardwareCeilingRaised = false
            }
            registeredPolicy?.let { unregisterPolicySafe(audioManager, it) }
            activePolicy = null
            val cause = e.cause ?: e
            PumpStartResult(false, false, btDevice.id, "${cause.javaClass.simpleName}: ${cause.message ?: "error"}")
        }
    }

    /**
     * Acquires the loopback AudioRecord sink from a registered AudioPolicy.
     * 1) Tries official AudioPolicy.createAudioRecordSink(registeredMix) with ShellAttributionContext.
     * 2) Falls back to constructing a direct REMOTE_SUBMIX AudioRecord bound to addr=<mixRegistrationId>.
     */
    private fun obtainLoopbackAudioRecordSink(
        context: Context,
        policy: Any,
        audioPolicyClass: Class<*>,
        audioMixClass: Class<*>,
        originalMix: Any,
        loopbackFormat: AudioFormat,
    ): Pair<AudioRecord?, String> {
        val registeredMix = runCatching {
            val cfg = audioPolicyClass.getMethod("getConfig").invoke(policy)
            val mixes = cfg?.javaClass?.getMethod("getMixes")?.invoke(cfg) as? List<*>
            mixes?.firstOrNull()
        }.getOrNull() ?: originalMix

        val policyStatus = runCatching {
            audioPolicyClass.getMethod("getStatus").invoke(policy)
        }.getOrNull()
        val mixReg = runCatching {
            audioMixClass.getMethod("getRegistration").invoke(registeredMix) as? String
        }.getOrNull().orEmpty()

        var sinkError = ""
        val officialRecord = runCatching {
            audioPolicyClass.getMethod("createAudioRecordSink", audioMixClass)
                .invoke(policy, registeredMix) as? AudioRecord
        }.getOrElse { e ->
            val cause = e.cause ?: e
            sinkError = "${cause.javaClass.simpleName}:${cause.message}"
            null
        }
        if (officialRecord != null && officialRecord.state == AudioRecord.STATE_INITIALIZED) {
            return officialRecord to "createAudioRecordSink"
        }
        if (officialRecord != null) {
            sinkError = "uninitialized(state=${officialRecord.state})"
            runCatching { officialRecord.release() }
        } else if (sinkError.isBlank()) {
            sinkError = "null(status=$policyStatus, reg='$mixReg')"
        }

        if (mixReg.isBlank()) {
            return null to "createAudioRecordSink=$sinkError; mixRegistration blank"
        }

        val directResult = runCatching {
            val attrBuilder = AudioAttributes.Builder()
            AudioAttributes.Builder::class.java
                .getMethod("setInternalCapturePreset", Int::class.javaPrimitiveType)
                .invoke(attrBuilder, MediaRecorder.AudioSource.REMOTE_SUBMIX)
            val addTagMethod = AudioAttributes.Builder::class.java
                .getMethod("addTag", String::class.java)
            addTagMethod.invoke(attrBuilder, "addr=$mixReg")
            addTagMethod.invoke(attrBuilder, "fixedVolume")
            val submixAttrs = attrBuilder.build()

            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(3840)

            val recordBuilder = AudioRecord.Builder()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                recordBuilder.setContext(context)
            }
            AudioRecord.Builder::class.java
                .getMethod("setAudioAttributes", AudioAttributes::class.java)
                .invoke(recordBuilder, submixAttrs)
            recordBuilder
                .setAudioFormat(loopbackFormat)
                .setBufferSizeInBytes(minBuf * 2)

            val built = recordBuilder.build()
            if (built.state == AudioRecord.STATE_INITIALIZED) {
                built to "directSubmix(addr=$mixReg)"
            } else {
                val st = built.state
                runCatching { built.release() }
                null to "directSubmix uninitialized(state=$st)"
            }
        }.getOrElse { e ->
            val cause = e.cause ?: e
            null to "directSubmix ${cause.javaClass.simpleName}: ${cause.message ?: "error"}"
        }

        return if (directResult.first != null) {
            directResult
        } else {
            null to "sink=$sinkError; ${directResult.second}"
        }
    }

    /**
     * Output Path A (Primary): Build AudioTrack directly inside Shizuku using ShellAttributionContext
     * (API 34+ setContext) with automatic Low-Latency -> Standard performance-mode fallback.
     * Output Path B (Safety Net): If shell-process AudioTrack is restricted on Android 17, stream
     * raw 48kHz stereo PCM over the kernel ParcelFileDescriptor pipe to Split Sounds' native AudioTrack.
     */
    private fun startLoopbackOutput(
        context: Context,
        policy: Any,
        audioRecord: AudioRecord,
        targetDevice: AudioDeviceInfo,
        pcmPipeWriteFd: ParcelFileDescriptor?,
    ): PumpStartResult {
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            return PumpStartResult(
                false,
                false,
                targetDevice.id,
                "AudioRecord sink uninitialized (state=${audioRecord.state})",
            )
        }

        // Output Path A: Direct AudioTrack with ShellAttributionContext
        val shellTrackResult = tryBuildShellAudioTrack(context, targetDevice)
        val shellTrack = shellTrackResult.first
        if (shellTrack != null) {
            val started = runCatching {
                audioRecord.startRecording()
                shellTrack.play()
            }
            if (started.isSuccess) {
                activePolicy = policy
                activeAudioRecord = audioRecord
                activeAudioTrack = shellTrack
                activePipeWriteFd = null
                activeAffinityUids = emptyList()
                capturedPcmBytes.set(0L)
                pumpRunning.set(true)

                val worker = Thread({
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                    val buffer = ByteArray(PCM_CHUNK_BYTES)
                    var smoothedGain = currentLoopbackGain
                    while (pumpRunning.get() && !Thread.currentThread().isInterrupted) {
                        val read = runCatching { audioRecord.read(buffer, 0, buffer.size) }.getOrDefault(-1)
                        if (read > 0) {
                            capturedPcmBytes.addAndGet(read.toLong())
                            smoothedGain = PcmGainScaler.applyStereoPcm16GainRamp(
                                buffer = buffer,
                                byteCount = read,
                                startGain = smoothedGain,
                                endGain = currentLoopbackGain,
                            )
                            val written = runCatching {
                                shellTrack.write(buffer, 0, read, AudioTrack.WRITE_BLOCKING)
                            }.getOrDefault(-1)
                            if (written < 0) break
                        } else if (read < 0) {
                            break
                        }
                    }
                }, "SplitSoundsPcmPump")
                worker.isDaemon = true
                pumpThread = worker
                worker.start()

                return PumpStartResult(true, false, targetDevice.id, shellTrackResult.second)
            } else {
                runCatching { shellTrack.release() }
            }
        }

        // Output Path B: Kernel pipe fallback to Split Sounds' native app-process AudioTrack
        if (pcmPipeWriteFd == null) {
            return PumpStartResult(
                false,
                false,
                targetDevice.id,
                "PathA(${shellTrackResult.second}); no pipe FD supplied",
            )
        }

        val dupPipeFd = runCatching {
            ParcelFileDescriptor.dup(pcmPipeWriteFd.fileDescriptor)
        }.getOrElse { e ->
            return PumpStartResult(
                false,
                false,
                targetDevice.id,
                "PathA(${shellTrackResult.second}); pipe dup failed: ${e.message ?: e.javaClass.simpleName}",
            )
        }

        val recordStarted = runCatching { audioRecord.startRecording() }
        if (recordStarted.isFailure) {
            runCatching { dupPipeFd.close() }
            val err = recordStarted.exceptionOrNull()
            return PumpStartResult(
                false,
                false,
                targetDevice.id,
                "PathA(${shellTrackResult.second}); pipe startRecording failed: ${err?.message}",
            )
        }

        activePolicy = policy
        activeAudioRecord = audioRecord
        activeAudioTrack = null
        activePipeWriteFd = dupPipeFd
        activeAffinityUids = emptyList()
        capturedPcmBytes.set(0L)
        pumpRunning.set(true)

        val worker = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val buffer = ByteArray(PCM_CHUNK_BYTES)
            runCatching {
                FileOutputStream(dupPipeFd.fileDescriptor).use { outStream ->
                    while (pumpRunning.get() && !Thread.currentThread().isInterrupted) {
                        val read = runCatching { audioRecord.read(buffer, 0, buffer.size) }.getOrDefault(-1)
                        if (read > 0) {
                            capturedPcmBytes.addAndGet(read.toLong())
                            outStream.write(buffer, 0, read)
                        } else if (read < 0) {
                            break
                        }
                    }
                }
            }
        }, "SplitSoundsPipePump")
        worker.isDaemon = true
        pumpThread = worker
        worker.start()

        return PumpStartResult(
            true,
            true,
            targetDevice.id,
            "kernelPipe(PathA=${shellTrackResult.second})",
        )
    }

    private fun tryBuildShellAudioTrack(
        context: Context,
        targetDevice: AudioDeviceInfo,
    ): Pair<AudioTrack?, String> {
        val trackAttrsBuilder = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            trackAttrsBuilder.setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
        }
        val trackAttrs = trackAttrsBuilder.build()

        val trackFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE_HZ)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()

        val minTrackBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(3840)

        val isBluetoothTarget = isBluetoothOutput(targetDevice)
        val modes = if (isBluetoothTarget) {
            // Never request PERFORMANCE_MODE_LOW_LATENCY for Bluetooth A2DP / LE Audio:
            // AudioFlinger has no hardware fast-mixer on BT and can silently fall back to Phone Speaker.
            listOf(Triple("btStandard", false, minTrackBytes * 2))
        } else {
            listOf(
                Triple("lowLatency", true, minTrackBytes),
                Triple("standard", false, minTrackBytes * 2),
            )
        }
        val errors = mutableListOf<String>()

        for ((label, lowLatency, bufBytes) in modes) {
            val built = runCatching {
                val builder = AudioTrack.Builder()
                    .setAudioAttributes(trackAttrs)
                    .setAudioFormat(trackFormat)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufBytes)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    builder.setContext(context)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder.setPerformanceMode(
                        if (lowLatency) AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
                        else AudioTrack.PERFORMANCE_MODE_NONE,
                    )
                }
                builder.build()
            }.getOrElse { e ->
                val cause = e.cause ?: e
                errors.add("$label:${cause.javaClass.simpleName}:${cause.message}")
                null
            }

            if (built != null) {
                if (built.state == AudioTrack.STATE_INITIALIZED) {
                    val preferredSet = built.setPreferredDevice(targetDevice)
                    if (preferredSet) {
                        runCatching { built.setVolume(1.0f) }
                        return built to "shellAudioTrack($label)"
                    } else {
                        errors.add("$label:setPreferredDevice(${friendlyDeviceName(targetDevice)})=false")
                        runCatching { built.release() }
                    }
                } else {
                    errors.add("$label:state=${built.state}")
                    runCatching { built.release() }
                }
            }
        }

        return null to errors.joinToString("; ")
    }

    private fun applySpeakerProductStrategy(
        audioManager: AudioManager,
        speakerDevice: AudioDeviceInfo,
    ): Pair<Boolean, String> {
        return runCatching {
            val strategyClass = Class.forName("android.media.audiopolicy.AudioProductStrategy")
            val deviceAttrClass = Class.forName("android.media.AudioDeviceAttributes")

            val getStrategiesMethod = AudioManager::class.java.getMethod("getAudioProductStrategies")
            val strategies = getStrategiesMethod.invoke(null) as? List<*> ?: emptyList<Any>()
            val targetAttrs = listOf(
                AudioAttributes.USAGE_MEDIA,
                AudioAttributes.USAGE_GAME,
                AudioAttributes.USAGE_NOTIFICATION,
                AudioAttributes.USAGE_ASSISTANCE_SONIFICATION,
            ).map { AudioAttributes.Builder().setUsage(it).build() }

            val supportsMethod = strategyClass.getMethod("supportsAudioAttributes", AudioAttributes::class.java)
            val matchedStrategies = strategies.filterNotNull().filter { strat ->
                targetAttrs.any { attr -> supportsMethod.invoke(strat, attr) as? Boolean == true }
            }.distinct()

            if (matchedStrategies.isEmpty()) {
                return false to "Could not locate MEDIA AudioProductStrategy"
            }

            val roleOutput = readStaticIntField(deviceAttrClass, "ROLE_OUTPUT", 2)
            val speakerAttr = runCatching {
                deviceAttrClass.getConstructor(AudioDeviceInfo::class.java).newInstance(speakerDevice)
            }.getOrElse {
                deviceAttrClass.getConstructor(
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    String::class.java,
                ).newInstance(roleOutput, speakerDevice.type, speakerDevice.address ?: "")
            }

            val setPreferredMethod = AudioManager::class.java.getMethod(
                "setPreferredDeviceForStrategy",
                strategyClass,
                deviceAttrClass,
            )
            val appliedStrategies = mutableListOf<Any>()
            matchedStrategies.forEach { strat ->
                val ok = runCatching {
                    setPreferredMethod.invoke(audioManager, strat, speakerAttr) as? Boolean ?: false
                }.getOrDefault(false)
                if (ok) appliedStrategies.add(strat)
            }
            if (appliedStrategies.isEmpty()) {
                false to "setPreferredDeviceForStrategy(SPEAKER) returned false"
            } else {
                overriddenStrategies = appliedStrategies
                true to "Speaker strategy applied (${appliedStrategies.size})"
            }
        }.getOrElse { e ->
            val cause = e.cause ?: e
            false to "${cause.javaClass.simpleName}: ${cause.message ?: "error"}"
        }
    }

    /**
     * Tier 3 (Legacy Fallback):
     * Registers two ROUTE_FLAG_RENDER mixes in one AudioPolicy for devices/ROMs supporting
     * dynamic physical render buses.
     */
    private fun tryRegisterExclusiveDualMixPolicy(
        context: Context,
        audioManager: AudioManager,
        looper: Looper,
        btAppUid: Int,
        btDevice: AudioDeviceInfo,
        speakerDevice: AudioDeviceInfo,
    ): Pair<Boolean, String> {
        return runCatching {
            val mixingRuleClass = Class.forName("android.media.audiopolicy.AudioMixingRule")
            val mixingRuleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
            val audioMixClass = Class.forName("android.media.audiopolicy.AudioMix")
            val audioMixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
            val audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
            val audioPolicyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")

            val ruleMatchUsage = readStaticIntField(mixingRuleClass, "RULE_MATCH_ATTRIBUTE_USAGE", 0x1)
            val ruleMatchUid = readStaticIntField(mixingRuleClass, "RULE_MATCH_UID", 0x4)
            val mixRolePlayers = readStaticIntField(mixingRuleClass, "MIX_ROLE_PLAYERS", 0)
            val routeFlagRender = readStaticIntField(audioMixClass, "ROUTE_FLAG_RENDER", 0x1)

            val stereoFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()

            val addMixRule = mixingRuleBuilderClass.getMethod(
                "addMixRule",
                Int::class.javaPrimitiveType,
                Any::class.java,
            )
            val excludeMixRule = mixingRuleBuilderClass.getMethod(
                "excludeMixRule",
                Int::class.javaPrimitiveType,
                Any::class.java,
            )
            val addUsageRule = mixingRuleBuilderClass.getMethod(
                "addRule",
                AudioAttributes::class.java,
                Int::class.javaPrimitiveType,
            )

            // Mix A: Selected Bluetooth app -> Connected Bluetooth
            val btRuleBuilder = mixingRuleBuilderClass.getConstructor().newInstance()
            runCatching {
                mixingRuleBuilderClass.getMethod("setTargetMixRole", Int::class.javaPrimitiveType)
                    .invoke(btRuleBuilder, mixRolePlayers)
            }
            addMixRule.invoke(btRuleBuilder, ruleMatchUid, Integer.valueOf(btAppUid))
            val btMixingRule = mixingRuleBuilderClass.getMethod("build").invoke(btRuleBuilder)

            val btMixBuilder = audioMixBuilderClass.getConstructor(mixingRuleClass).newInstance(btMixingRule)
            audioMixBuilderClass.getMethod("setFormat", AudioFormat::class.java).invoke(btMixBuilder, stereoFormat)
            audioMixBuilderClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType).invoke(btMixBuilder, routeFlagRender)
            audioMixBuilderClass.getMethod("setDevice", AudioDeviceInfo::class.java).invoke(btMixBuilder, btDevice)
            val btMix = audioMixBuilderClass.getMethod("build").invoke(btMixBuilder)

            // Mix B: All other audio (excluding btAppUid) -> Phone Speaker
            val speakerRuleBuilder = mixingRuleBuilderClass.getConstructor().newInstance()
            runCatching {
                mixingRuleBuilderClass.getMethod("setTargetMixRole", Int::class.javaPrimitiveType)
                    .invoke(speakerRuleBuilder, mixRolePlayers)
            }
            FULL_SPEAKER_USAGES.forEach { usage ->
                val attr = AudioAttributes.Builder().setUsage(usage).build()
                addUsageRule.invoke(speakerRuleBuilder, attr, ruleMatchUsage)
            }
            excludeMixRule.invoke(speakerRuleBuilder, ruleMatchUid, Integer.valueOf(btAppUid))
            val speakerMixingRule = mixingRuleBuilderClass.getMethod("build").invoke(speakerRuleBuilder)

            val speakerMixBuilder = audioMixBuilderClass.getConstructor(mixingRuleClass).newInstance(speakerMixingRule)
            audioMixBuilderClass.getMethod("setFormat", AudioFormat::class.java).invoke(speakerMixBuilder, stereoFormat)
            audioMixBuilderClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType).invoke(speakerMixBuilder, routeFlagRender)
            audioMixBuilderClass.getMethod("setDevice", AudioDeviceInfo::class.java).invoke(speakerMixBuilder, speakerDevice)
            val speakerMix = audioMixBuilderClass.getMethod("build").invoke(speakerMixBuilder)

            val policyBuilder = createPolicyBuilderWithLooper(audioPolicyBuilderClass, context, looper)
            val addMixMethod = audioPolicyBuilderClass.getMethod("addMix", audioMixClass)
            addMixMethod.invoke(policyBuilder, btMix)
            addMixMethod.invoke(policyBuilder, speakerMix)

            val policy = audioPolicyBuilderClass.getMethod("build").invoke(policyBuilder)
            val status = AudioManager::class.java.getMethod("registerAudioPolicy", audioPolicyClass)
                .invoke(audioManager, policy) as? Int ?: -1

            if (status == AUDIO_MANAGER_SUCCESS) {
                activePolicy = policy
                activeAffinityUids = emptyList()
                true to "Dual Render Mix registered"
            } else {
                false to "registerAudioPolicy returned $status"
            }
        }.getOrElse { e ->
            val cause = e.cause ?: e
            false to "${cause.javaClass.simpleName}: ${cause.message ?: "error"}"
        }
    }

    private fun tryRegisterRenderMixPolicy(
        context: Context,
        audioManager: AudioManager,
        looper: Looper,
        routes: List<Triple<Int, AudioDeviceInfo, String>>,
    ): Pair<Boolean, String> {
        return runCatching {
            val mixingRuleClass = Class.forName("android.media.audiopolicy.AudioMixingRule")
            val mixingRuleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
            val audioMixClass = Class.forName("android.media.audiopolicy.AudioMix")
            val audioMixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
            val audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
            val audioPolicyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")

            val ruleMatchUid = readStaticIntField(mixingRuleClass, "RULE_MATCH_UID", 0x4)
            val mixRolePlayers = readStaticIntField(mixingRuleClass, "MIX_ROLE_PLAYERS", 0)
            val routeFlagRender = readStaticIntField(audioMixClass, "ROUTE_FLAG_RENDER", 0x1)

            val policyBuilder = createPolicyBuilderWithLooper(audioPolicyBuilderClass, context, looper)
            val addMixMethod = audioPolicyBuilderClass.getMethod("addMix", audioMixClass)

            val stereoFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()

            for ((uid, device, _) in routes) {
                val ruleBuilder = mixingRuleBuilderClass.getConstructor().newInstance()
                runCatching {
                    mixingRuleBuilderClass.getMethod("setTargetMixRole", Int::class.javaPrimitiveType)
                        .invoke(ruleBuilder, mixRolePlayers)
                }
                mixingRuleBuilderClass.getMethod(
                    "addMixRule",
                    Int::class.javaPrimitiveType,
                    Any::class.java,
                ).invoke(ruleBuilder, ruleMatchUid, Integer.valueOf(uid))
                val mixingRule = mixingRuleBuilderClass.getMethod("build").invoke(ruleBuilder)

                val mixBuilder = audioMixBuilderClass.getConstructor(mixingRuleClass).newInstance(mixingRule)
                audioMixBuilderClass.getMethod("setFormat", AudioFormat::class.java)
                    .invoke(mixBuilder, stereoFormat)
                audioMixBuilderClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType)
                    .invoke(mixBuilder, routeFlagRender)
                audioMixBuilderClass.getMethod("setDevice", AudioDeviceInfo::class.java)
                    .invoke(mixBuilder, device)

                val audioMix = audioMixBuilderClass.getMethod("build").invoke(mixBuilder)
                addMixMethod.invoke(policyBuilder, audioMix)
            }

            val policy = audioPolicyBuilderClass.getMethod("build").invoke(policyBuilder)
            val registerMethod = AudioManager::class.java.getMethod("registerAudioPolicy", audioPolicyClass)
            val status = registerMethod.invoke(audioManager, policy) as? Int ?: -1

            if (status == AUDIO_MANAGER_SUCCESS) {
                activePolicy = policy
                activeAffinityUids = emptyList()
                true to "Registered"
            } else {
                false to "registerAudioPolicy returned $status"
            }
        }.getOrElse { e ->
            val cause = e.cause ?: e
            false to "${cause.javaClass.simpleName}: ${cause.message ?: "error"}"
        }
    }

    private fun createPolicyBuilderWithLooper(
        audioPolicyBuilderClass: Class<*>,
        context: Context,
        looper: Looper,
    ): Any {
        val builder = audioPolicyBuilderClass.getConstructor(Context::class.java).newInstance(context)
        runCatching {
            audioPolicyBuilderClass.getMethod("setLooper", Looper::class.java).invoke(builder, looper)
        }
        return builder
    }

    private fun ensurePolicyLooper(): Looper {
        val existing = policyHandlerThread
        if (existing != null && existing.isAlive) {
            return existing.looper
        }
        val created = HandlerThread("SplitSoundsAudioPolicy").apply { start() }
        policyHandlerThread = created
        return created.looper
    }

    private fun quitPolicyLooper() {
        runCatching { policyHandlerThread?.quitSafely() }
        policyHandlerThread = null
    }

    private fun stopLoopbackPumpInternal() {
        pumpRunning.set(false)
        val record = activeAudioRecord
        val track = activeAudioTrack
        val pipeFd = activePipeWriteFd
        val worker = pumpThread

        runCatching { record?.stop() }
        runCatching {
            track?.pause()
            track?.flush()
            track?.stop()
        }
        runCatching { pipeFd?.close() }
        runCatching { worker?.interrupt() }
        runCatching { worker?.join(300L) }
        runCatching { record?.release() }
        runCatching { track?.release() }

        activeAudioRecord = null
        activeAudioTrack = null
        activePipeWriteFd = null
        pumpThread = null
        capturedPcmBytes.set(0L)
    }

    private fun clearStrategyOverrideInternal(audioManager: AudioManager?) {
        val strategies = overriddenStrategies
        if (strategies.isEmpty()) return
        if (audioManager != null) {
            runCatching {
                val strategyClass = Class.forName("android.media.audiopolicy.AudioProductStrategy")
                val removeMethod = AudioManager::class.java.getMethod("removePreferredDeviceForStrategy", strategyClass)
                strategies.forEach { strat ->
                    runCatching { removeMethod.invoke(audioManager, strat) }
                }
            }
        }
        overriddenStrategies = emptyList()
    }

    private fun unregisterPolicySafe(audioManager: AudioManager?, policy: Any) {
        if (audioManager == null) return
        runCatching {
            val audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
            val unregister = runCatching {
                AudioManager::class.java.getMethod("unregisterAudioPolicy", audioPolicyClass)
            }.getOrNull() ?: runCatching {
                AudioManager::class.java.getMethod("unregisterAudioPolicyAsync", audioPolicyClass)
            }.getOrNull()
            unregister?.invoke(audioManager, policy)
        }
    }

    private fun restorePreSplitBluetoothVolumeInternal(audioManager: AudioManager?) {
        val shouldRestore = btHardwareCeilingRaised
        val targetVol = savedPreSplitBtVolume
        btHardwareCeilingRaised = false
        savedPreSplitBtVolume = -1
        if (!shouldRestore || targetVol < 0 || audioManager == null) return

        // Wait briefly for AudioService to switch STREAM_MUSIC back to Bluetooth after strategy removal.
        runCatching { Thread.sleep(40L) }
        val btConnected = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isBluetoothOutput(it) }
        }.getOrDefault(false)
        if (btConnected) {
            runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0) }
        }
    }

    private fun clearSplitRoutesInternal(audioManager: AudioManager? = null) {
        stopLoopbackPumpInternal()

        val resolvedAudioManager = audioManager
            ?: resolvePrivilegedContext()?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        clearStrategyOverrideInternal(resolvedAudioManager)
        restorePreSplitBluetoothVolumeInternal(resolvedAudioManager)

        val policy = activePolicy
        if (policy != null) {
            runCatching {
                val audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
                if (activeAffinityUids.isNotEmpty()) {
                    val removeAffinity = runCatching {
                        audioPolicyClass.getMethod("removeUidDeviceAffinity", Int::class.javaPrimitiveType)
                    }.getOrNull()
                    activeAffinityUids.forEach { uid ->
                        runCatching { removeAffinity?.invoke(policy, uid) }
                    }
                }
                unregisterPolicySafe(resolvedAudioManager, policy)
            }
        }
        activePolicy = null
        activeAffinityUids = emptyList()
        activeStrategy = "Idle"
        activeSummary = "No active Split Audio policy"
    }

    private fun resolvePrivilegedContext(): Context? {
        val sysCtx = obtainSystemContext()
        val base = sysCtx ?: rawContext ?: return null
        val uid = Process.myUid()
        if (uid == SHELL_UID) {
            val shellPkgCtx = runCatching {
                base.createPackageContext(SHELL_PACKAGE_NAME, Context.CONTEXT_IGNORE_SECURITY)
            }.getOrNull() ?: base
            return ShellAttributionContext(shellPkgCtx, SHELL_PACKAGE_NAME)
        }
        return base
    }

    private fun hasPermissionSafe(context: Context?, permission: String): Boolean {
        if (context == null) return false
        return runCatching {
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    private fun readRecentAudioPolicyLogcat(): String {
        return runCatching {
            val process = ProcessBuilder(
                "logcat",
                "-d",
                "-t",
                "30",
                "-s",
                "AudioService:W",
                "AudioPolicy:W",
                "AudioRecord:E",
                "AudioTrack:E",
                "APM_AudioPolicyManager:W",
            ).redirectErrorStream(true).start()
            val output = readProcessOutput(process)
            process.waitFor()
            output.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("-----") }
                .toList()
                .takeLast(3)
                .joinToString(" ; ")
                .take(280)
        }.getOrDefault("")
    }

    private fun findPreferredBluetoothMediaDevice(
        outputs: Array<AudioDeviceInfo>,
        requestedId: Int,
    ): AudioDeviceInfo? {
        outputs.firstOrNull { it.id == requestedId && isBluetoothOutput(it) }?.let { return it }
        outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }?.let { return it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }?.let { return it }
            outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER }?.let { return it }
        }
        return outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_HEARING_AID }
    }

    private fun isBluetoothOutput(device: AudioDeviceInfo): Boolean {
        val type = device.type
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_HEARING_AID) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        ) return true
        return false
    }

    private fun readStaticIntField(clazz: Class<*>, fieldName: String, fallback: Int): Int {
        return runCatching {
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            field.getInt(null)
        }.getOrDefault(fallback)
    }

    private fun friendlyDeviceName(device: AudioDeviceInfo): String {
        return when (device.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone Speaker"
            else -> device.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth"
        }
    }

    private fun readProcessOutput(process: java.lang.Process): String {
        val sb = StringBuilder()
        BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
            var line = reader.readLine()
            while (line != null) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(line)
                line = reader.readLine()
            }
        }
        return sb.toString().trim()
    }

    private fun obtainSystemContext(): Context? {
        return runCatching {
            val activityThreadClass = Class.forName("android.app.ActivityThread")
            val currentThread = activityThreadClass.getMethod("currentActivityThread").invoke(null)
                ?: activityThreadClass.getMethod("systemMain").invoke(null)
            activityThreadClass.getMethod("getSystemContext").invoke(currentThread) as? Context
        }.getOrNull()
    }

    private class ShellAttributionContext(
        base: Context,
        private val shellPackage: String,
    ) : ContextWrapper(base) {

        override fun getPackageName(): String = shellPackage

        override fun getOpPackageName(): String = shellPackage

        override fun getApplicationContext(): Context = this

        @RequiresApi(Build.VERSION_CODES.R)
        override fun createAttributionContext(attributionTag: String?): Context = this

        @RequiresApi(Build.VERSION_CODES.S)
        override fun getAttributionSource(): AttributionSource {
            return AttributionSource.Builder(Process.myUid())
                .setPackageName(shellPackage)
                .build()
        }
    }

    companion object {
        private const val AUDIO_MANAGER_SUCCESS = 0
        private const val SHELL_UID = 2000
        private const val SHELL_PACKAGE_NAME = "com.android.shell"
        private const val SAMPLE_RATE_HZ = 48_000
        private const val PCM_CHUNK_BYTES = 3840
        private val PACKAGE_REGEX = Regex("^[a-zA-Z0-9._]+$")

        private val FULL_SPEAKER_USAGES = listOf(
            AudioAttributes.USAGE_MEDIA,
            AudioAttributes.USAGE_GAME,
            AudioAttributes.USAGE_UNKNOWN,
            AudioAttributes.USAGE_ASSISTANCE_SONIFICATION,
            AudioAttributes.USAGE_ASSISTANT,
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
        )

        private val CORE_MEDIA_USAGES = listOf(
            AudioAttributes.USAGE_MEDIA,
            AudioAttributes.USAGE_GAME,
            AudioAttributes.USAGE_UNKNOWN,
        )

        private val BT_APP_MEDIA_USAGES = listOf(
            AudioAttributes.USAGE_MEDIA,
            AudioAttributes.USAGE_GAME,
            AudioAttributes.USAGE_UNKNOWN,
            AudioAttributes.USAGE_ASSISTANT,
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
        )
    }
}
