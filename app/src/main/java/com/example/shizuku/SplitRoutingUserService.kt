package com.example.shizuku

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import android.os.Process
import androidx.annotation.Keep
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.system.exitProcess

/**
 * Privileged Shizuku UserService running under com.android.shell (UID 2000) without root.
 * Supports Samsung-style "One Bluetooth App + Phone Speaker Default" exclusive separation:
 *  - Strategy 1: Dual AudioPolicy Render Mix (RULE_MATCH_UID -> BT, excludeMixRule(UID) -> Phone Speaker)
 *  - Strategy 2: AudioProductStrategy(MEDIA -> Phone Speaker) + AudioPolicy UID Override(app -> BT)
 */
@Keep
class SplitRoutingUserService : ISplitRoutingUserService.Stub {

    private val serviceContext: Context?

    @Volatile
    private var activePolicy: Any? = null

    @Volatile
    private var overriddenStrategies: List<Any> = emptyList()

    @Volatile
    private var activeStrategy: String = "Idle"

    @Volatile
    private var activeSummary: String = "No active Split Audio policy"

    @Volatile
    private var activeAffinityUids: List<Int> = emptyList()

    @Keep
    constructor() {
        this.serviceContext = obtainSystemContext()
    }

    @Keep
    constructor(context: Context) {
        this.serviceContext = context
    }

    override fun destroy() {
        clearSplitRoutesInternal()
        exitProcess(0)
    }

    override fun exit() {
        clearSplitRoutesInternal()
        exitProcess(0)
    }

    @Synchronized
    override fun applyExclusiveBluetoothSplit(
        btAppUid: Int,
        btAppLabel: String?,
        btDeviceId: Int,
        speakerDeviceId: Int,
    ): String {
        val ctx = serviceContext ?: obtainSystemContext()
            ?: return "ERR|Unable to obtain Android system context inside Shizuku process."
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return "ERR|AudioManager service unavailable inside Shizuku process."

        clearSplitRoutesInternal(audioManager)

        if (btAppUid <= 0) {
            return "ERR|Selected Bluetooth app UID is invalid."
        }

        val allOutputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val btDevice = allOutputs.firstOrNull { it.id == btDeviceId }
            ?: allOutputs.firstOrNull { isBluetoothOutput(it) }
            ?: return "ERR|No connected Bluetooth audio device found."

        val speakerDevice = allOutputs.firstOrNull { it.id == speakerDeviceId }
            ?: allOutputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?: return "ERR|Built-in phone speaker device unavailable."

        val appName = btAppLabel?.takeIf { it.isNotBlank() } ?: "Selected App"
        val btName = friendlyDeviceName(btDevice)

        // Strategy 1: Dual Render Mix AudioPolicy
        // Mix A: Selected App UID -> Connected Bluetooth
        // Mix B: All Other Apps (excludeMixRule selected UID) -> Phone Speaker
        val dualMixResult = tryRegisterExclusiveDualMixPolicy(
            context = ctx,
            audioManager = audioManager,
            btAppUid = btAppUid,
            btDevice = btDevice,
            speakerDevice = speakerDevice,
        )
        if (dualMixResult.first) {
            activeStrategy = "Dual Render Mix"
            activeSummary = "$appName → $btName • All other audio → Phone Speaker"
            return "OK|$activeStrategy|$activeSummary"
        }

        // Strategy 2 Fallback:
        // Force default phone MEDIA strategy -> Phone Speaker ("as if Bluetooth wasn't connected")
        // AND bind selected App UID -> Connected Bluetooth via AudioPolicy
        val strategyPlusUidResult = tryRegisterSpeakerStrategyWithBtUidOverride(
            context = ctx,
            audioManager = audioManager,
            btAppUid = btAppUid,
            btDevice = btDevice,
            speakerDevice = speakerDevice,
        )
        if (strategyPlusUidResult.first) {
            activeStrategy = "Speaker Default + BT UID"
            activeSummary = "$appName → $btName • All other audio → Phone Speaker"
            return "OK|$activeStrategy|$activeSummary"
        }

        activeStrategy = "Failed"
        activeSummary = "DualMix: ${dualMixResult.second} | StrategyFallback: ${strategyPlusUidResult.second}"
        return "ERR|$activeSummary"
    }

    @Synchronized
    override fun applySplitRoutes(
        uids: IntArray?,
        targetDeviceIds: IntArray?,
        labels: Array<out String>?,
    ): String {
        val ctx = serviceContext ?: obtainSystemContext()
            ?: return "ERR|Unable to obtain Android system context inside Shizuku process."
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

        val tier1Result = tryRegisterRenderMixPolicy(ctx, audioManager, resolvedPairs)
        if (tier1Result.first) {
            activeStrategy = "AudioPolicy Render Mix"
            activeSummary = resolvedPairs.joinToString(", ") { (_, dev, label) ->
                "$label → ${friendlyDeviceName(dev)}"
            }
            return "OK|$activeStrategy|$activeSummary"
        }

        val tier2Result = tryRegisterUidAffinityPolicy(ctx, audioManager, resolvedPairs)
        if (tier2Result.first) {
            activeStrategy = "AudioPolicy UID Affinity"
            activeSummary = resolvedPairs.joinToString(", ") { (_, dev, label) ->
                "$label → ${friendlyDeviceName(dev)}"
            }
            return "OK|$activeStrategy|$activeSummary"
        }

        activeStrategy = "Failed"
        activeSummary = "RenderMix: ${tier1Result.second} | UidAffinity: ${tier2Result.second}"
        return "ERR|$activeSummary"
    }

    @Synchronized
    override fun clearSplitRoutes(): String {
        val ctx = serviceContext ?: obtainSystemContext()
        val audioManager = ctx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        clearSplitRoutesInternal(audioManager)
        return "OK|Cleared|Split Audio policy unregistered and default Pixel routing restored."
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
        val policyActive = activePolicy != null || overriddenStrategies.isNotEmpty()
        return buildString {
            appendLine("Shizuku Process UID: $uid (${if (uid == 0) "root" else if (uid == 2000) "shell" else "other"})")
            appendLine("Android SDK: ${Build.VERSION.SDK_INT} (Android ${Build.VERSION.RELEASE})")
            appendLine("Exclusive Split Active: $policyActive ($activeStrategy)")
            append("Routes: $activeSummary")
        }
    }

    /**
     * Strategy 1 for Exclusive Bluetooth Split:
     * Registers two ROUTE_FLAG_RENDER mixes in one AudioPolicy:
     *  - Mix A: RULE_MATCH_UID(btAppUid) -> Connected Bluetooth
     *  - Mix B: USAGE_MEDIA / USAGE_GAME / USAGE_UNKNOWN / USAGE_NOTIFICATION + excludeMixRule(RULE_MATCH_UID, btAppUid) -> Phone Speaker
     */
    private fun tryRegisterExclusiveDualMixPolicy(
        context: Context,
        audioManager: AudioManager,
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
                .setSampleRate(48_000)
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

            // Mix B: All other media/social/game/notification playback (excluding btAppUid) -> Phone Speaker
            val speakerRuleBuilder = mixingRuleBuilderClass.getConstructor().newInstance()
            runCatching {
                mixingRuleBuilderClass.getMethod("setTargetMixRole", Int::class.javaPrimitiveType)
                    .invoke(speakerRuleBuilder, mixRolePlayers)
            }
            val speakerUsages = listOf(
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
            speakerUsages.forEach { usage ->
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

            val policyBuilder = audioPolicyBuilderClass.getConstructor(Context::class.java).newInstance(context)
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

    /**
     * Strategy 2 Fallback:
     * 1) Sets the system MEDIA AudioProductStrategy preferred device to Phone Speaker
     *    (making all apps play on Phone Speaker as if Bluetooth were disconnected).
     * 2) Registers an AudioPolicy binding ONLY btAppUid to Connected Bluetooth.
     */
    private fun tryRegisterSpeakerStrategyWithBtUidOverride(
        context: Context,
        audioManager: AudioManager,
        btAppUid: Int,
        btDevice: AudioDeviceInfo,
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
                return false to "setPreferredDeviceForStrategy(SPEAKER) returned false"
            }
            overriddenStrategies = appliedStrategies

            // Now bind the single selected app UID to Connected Bluetooth
            val singleBtRoutes = listOf(Triple(btAppUid, btDevice, "Bluetooth App"))
            val renderResult = tryRegisterRenderMixPolicy(context, audioManager, singleBtRoutes)
            if (renderResult.first) {
                return true to "Speaker strategy + BT render mix active"
            }
            val affinityResult = tryRegisterUidAffinityPolicy(context, audioManager, singleBtRoutes)
            if (affinityResult.first) {
                return true to "Speaker strategy + BT UID affinity active"
            }

            // Roll back speaker override if Bluetooth UID override failed
            clearStrategyOverrideInternal(audioManager)
            false to "BT override failed (${renderResult.second} / ${affinityResult.second})"
        }.getOrElse { e ->
            clearStrategyOverrideInternal(audioManager)
            val cause = e.cause ?: e
            false to "${cause.javaClass.simpleName}: ${cause.message ?: "error"}"
        }
    }

    private fun tryRegisterRenderMixPolicy(
        context: Context,
        audioManager: AudioManager,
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

            val policyBuilderCtor = audioPolicyBuilderClass.getConstructor(Context::class.java)
            val policyBuilder = policyBuilderCtor.newInstance(context)
            val addMixMethod = audioPolicyBuilderClass.getMethod("addMix", audioMixClass)

            val stereoFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(48_000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()

            for ((uid, device, _) in routes) {
                val ruleBuilder = mixingRuleBuilderClass.getConstructor().newInstance()
                runCatching {
                    val setRole = mixingRuleBuilderClass.getMethod("setTargetMixRole", Int::class.javaPrimitiveType)
                    setRole.invoke(ruleBuilder, mixRolePlayers)
                }
                val addMixRule = mixingRuleBuilderClass.getMethod(
                    "addMixRule",
                    Int::class.javaPrimitiveType,
                    Any::class.java,
                )
                addMixRule.invoke(ruleBuilder, ruleMatchUid, Integer.valueOf(uid))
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

    private fun tryRegisterUidAffinityPolicy(
        context: Context,
        audioManager: AudioManager,
        routes: List<Triple<Int, AudioDeviceInfo, String>>,
    ): Pair<Boolean, String> {
        return runCatching {
            val mixingRuleClass = Class.forName("android.media.audiopolicy.AudioMixingRule")
            val mixingRuleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
            val audioMixClass = Class.forName("android.media.audiopolicy.AudioMix")
            val audioMixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
            val audioPolicyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
            val audioPolicyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")

            val ruleMatchUsage = readStaticIntField(mixingRuleClass, "RULE_MATCH_ATTRIBUTE_USAGE", 0x1)
            val routeFlagRender = readStaticIntField(audioMixClass, "ROUTE_FLAG_RENDER", 0x1)

            val policyBuilder = audioPolicyBuilderClass.getConstructor(Context::class.java).newInstance(context)
            val addMixMethod = audioPolicyBuilderClass.getMethod("addMix", audioMixClass)

            val stereoFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(48_000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()

            val mediaAttr = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .build()

            val distinctDevices = routes.map { it.second }.distinctBy { it.id }
            for (device in distinctDevices) {
                val ruleBuilder = mixingRuleBuilderClass.getConstructor().newInstance()
                mixingRuleBuilderClass.getMethod(
                    "addRule",
                    AudioAttributes::class.java,
                    Int::class.javaPrimitiveType,
                ).invoke(ruleBuilder, mediaAttr, ruleMatchUsage)
                val rule = mixingRuleBuilderClass.getMethod("build").invoke(ruleBuilder)

                val mixBuilder = audioMixBuilderClass.getConstructor(mixingRuleClass).newInstance(rule)
                audioMixBuilderClass.getMethod("setFormat", AudioFormat::class.java)
                    .invoke(mixBuilder, stereoFormat)
                audioMixBuilderClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType)
                    .invoke(mixBuilder, routeFlagRender)
                audioMixBuilderClass.getMethod("setDevice", AudioDeviceInfo::class.java)
                    .invoke(mixBuilder, device)
                val mix = audioMixBuilderClass.getMethod("build").invoke(mixBuilder)
                addMixMethod.invoke(policyBuilder, mix)
            }

            val policy = audioPolicyBuilderClass.getMethod("build").invoke(policyBuilder)
            val registerMethod = AudioManager::class.java.getMethod("registerAudioPolicy", audioPolicyClass)
            val status = registerMethod.invoke(audioManager, policy) as? Int ?: -1

            if (status != AUDIO_MANAGER_SUCCESS) {
                return false to "registerAudioPolicy(affinity) returned $status"
            }

            val setAffinityMethod = audioPolicyClass.getMethod(
                "setUidDeviceAffinity",
                Int::class.javaPrimitiveType,
                List::class.java,
            )
            val appliedUids = mutableListOf<Int>()
            for ((uid, device, _) in routes) {
                val ok = setAffinityMethod.invoke(policy, uid, listOf(device)) as? Boolean ?: false
                if (ok) {
                    appliedUids.add(uid)
                }
            }

            if (appliedUids.isEmpty()) {
                runCatching {
                    AudioManager::class.java.getMethod("unregisterAudioPolicy", audioPolicyClass)
                        .invoke(audioManager, policy)
                }
                false to "setUidDeviceAffinity returned false for all UIDs"
            } else {
                activePolicy = policy
                activeAffinityUids = appliedUids
                true to "Applied to ${appliedUids.size} UID(s)"
            }
        }.getOrElse { e ->
            val cause = e.cause ?: e
            false to "${cause.javaClass.simpleName}: ${cause.message ?: "error"}"
        }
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

    private fun clearSplitRoutesInternal(audioManager: AudioManager? = null) {
        val resolvedAudioManager = audioManager
            ?: (serviceContext ?: obtainSystemContext())?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        clearStrategyOverrideInternal(resolvedAudioManager)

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
                if (resolvedAudioManager != null) {
                    val unregister = runCatching {
                        AudioManager::class.java.getMethod("unregisterAudioPolicy", audioPolicyClass)
                    }.getOrNull() ?: runCatching {
                        AudioManager::class.java.getMethod("unregisterAudioPolicyAsync", audioPolicyClass)
                    }.getOrNull()
                    unregister?.invoke(resolvedAudioManager, policy)
                }
            }
        }
        activePolicy = null
        activeAffinityUids = emptyList()
        activeStrategy = "Idle"
        activeSummary = "No active Split Audio policy"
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

    companion object {
        private const val AUDIO_MANAGER_SUCCESS = 0
        private val PACKAGE_REGEX = Regex("^[a-zA-Z0-9._]+$")
    }
}
