package com.example.shizuku

import android.content.Context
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
 * Holds MODIFY_AUDIO_ROUTING and shell appops permissions to register exclusive per-UID
 * AudioPolicy routes and manage TAKE_AUDIO_FOCUS for simultaneous multi-app playback.
 */
@Keep
class SplitRoutingUserService : ISplitRoutingUserService.Stub {

    private val serviceContext: Context?

    @Volatile
    private var activePolicy: Any? = null

    @Volatile
    private var activeStrategy: String = "Idle"

    @Volatile
    private var activeSummary: String = "No active True Split policy"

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

        // Strategy 1: AudioMix with ROUTE_FLAG_RENDER + setDevice(AudioDeviceInfo) + RULE_MATCH_UID
        val tier1Result = tryRegisterRenderMixPolicy(ctx, audioManager, resolvedPairs)
        if (tier1Result.first) {
            activeStrategy = "AudioPolicy Render Mix"
            activeSummary = resolvedPairs.joinToString(", ") { (_, dev, label) ->
                "$label → ${friendlyDeviceName(dev)}"
            }
            return "OK|$activeStrategy|$activeSummary"
        }

        // Strategy 2: AudioPolicy + setUidDeviceAffinity(uid, List<AudioDeviceInfo>)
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
        return "OK|Cleared|True Split audio policy unregistered."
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
        val policyActive = activePolicy != null
        return buildString {
            appendLine("Shizuku Process UID: $uid (${if (uid == 0) "root" else if (uid == 2000) "shell" else "other"})")
            appendLine("Android SDK: ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})")
            appendLine("True Split Active: $policyActive ($activeStrategy)")
            append("Routes: $activeSummary")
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
                // Set target mix role to players when available (Android 14+)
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

            val mediaAttr = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .build()

            // Register one render mix per unique target device so setUidDeviceAffinity can bind UIDs to it
            val distinctDevices = routes.map { it.second }.distinctBy { it.id }
            for (device in distinctDevices) {
                val ruleBuilder = mixingRuleBuilderClass.getConstructor().newInstance()
                mixingRuleBuilderClass.getMethod(
                    "addRule",
                    android.media.AudioAttributes::class.java,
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

    private fun clearSplitRoutesInternal(audioManager: AudioManager? = null) {
        val policy = activePolicy ?: return
        val resolvedAudioManager = audioManager
            ?: (serviceContext ?: obtainSystemContext())?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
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
        activePolicy = null
        activeAffinityUids = emptyList()
        activeStrategy = "Idle"
        activeSummary = "No active True Split policy"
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
