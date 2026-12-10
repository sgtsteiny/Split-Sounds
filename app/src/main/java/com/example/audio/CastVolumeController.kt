package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.pow

/**
 * Registers an active remote MediaSession with a MediaSession.Callback and platform VolumeProvider
 * while Split Audio is On.
 *
 * Attaching a MediaSession.Callback is required by AOSP MediaSession so dispatchSetVolumeTo() and
 * dispatchAdjustVolume() deliver Pixel system volume panel Cast slider drags to VolumeProvider.
 */
class CastVolumeController(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var mediaSession: MediaSession? = null

    @Volatile
    private var volumeProvider: VolumeProvider? = null

    @Volatile
    var currentStep: Int = MAX_STEPS
        private set

    @Volatile
    var currentGain: Float = 1.0f
        private set

    @Volatile
    private var lastNonZeroStep: Int = MAX_STEPS

    @Volatile
    var isActive: Boolean = false
        private set

    private val callbackCount = AtomicInteger(0)

    val receivedCallbacks: Int
        get() = callbackCount.get()

    fun start(
        title: String,
        subtitle: String,
        initialStep: Int = currentStep,
        onGainChanged: (Float) -> Unit,
    ) {
        val clampedInitial = initialStep.coerceIn(0, MAX_STEPS)
        val initialGain = stepToGain(clampedInitial)
        currentStep = clampedInitial
        currentGain = initialGain
        if (clampedInitial > 0) lastNonZeroStep = clampedInitial
        callbackCount.set(0)

        mainHandler.post {
            stopOnMainThread()

            val provider = object : VolumeProvider(
                VOLUME_CONTROL_ABSOLUTE,
                MAX_STEPS,
                clampedInitial,
            ) {
                override fun onSetVolumeTo(volume: Int) {
                    callbackCount.incrementAndGet()
                    applyStep(volume, onGainChanged)
                }

                override fun onAdjustVolume(direction: Int) {
                    callbackCount.incrementAndGet()
                    val nextStep = when (direction) {
                        AudioManager.ADJUST_RAISE -> (currentStep + 1).coerceAtMost(MAX_STEPS)
                        AudioManager.ADJUST_LOWER -> (currentStep - 1).coerceAtLeast(0)
                        AudioManager.ADJUST_MUTE -> 0
                        AudioManager.ADJUST_UNMUTE -> lastNonZeroStep.coerceAtLeast(1)
                        AudioManager.ADJUST_TOGGLE_MUTE -> {
                            if (currentStep > 0) 0 else lastNonZeroStep.coerceAtLeast(1)
                        }
                        else -> currentStep
                    }
                    applyStep(nextStep, onGainChanged)
                }

                private fun applyStep(target: Int, callback: (Float) -> Unit) {
                    val clamped = target.coerceIn(0, MAX_STEPS)
                    val nextGain = stepToGain(clamped)
                    currentStep = clamped
                    currentGain = nextGain
                    if (clamped > 0) lastNonZeroStep = clamped
                    setCurrentVolume(clamped)
                    callback(nextGain)
                }
            }

            runCatching {
                val session = MediaSession(context, SESSION_TAG)
                // CRITICAL: AOSP MediaSession routes dispatchSetVolumeTo / dispatchAdjustVolume
                // through mCallback; without setCallback(..., mainHandler), all slider events drop.
                session.setCallback(object : MediaSession.Callback() {}, mainHandler)
                session.setMetadata(
                    MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
                        .build(),
                )
                session.setPlaybackState(
                    PlaybackState.Builder()
                        .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1.0f)
                        .setActions(PlaybackState.ACTION_PLAY_PAUSE)
                        .build(),
                )
                session.setPlaybackToRemote(provider)
                session.isActive = true

                volumeProvider = provider
                mediaSession = session
                isActive = true
            }

            onGainChanged(initialGain)
        }
    }

    fun stop() {
        mainHandler.post {
            stopOnMainThread()
        }
    }

    private fun stopOnMainThread() {
        val session = mediaSession
        mediaSession = null
        volumeProvider = null
        isActive = false
        if (session != null) {
            runCatching {
                session.setPlaybackToLocal(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build(),
                )
            }
            runCatching {
                session.setPlaybackState(
                    PlaybackState.Builder()
                        .setState(PlaybackState.STATE_STOPPED, 0L, 0f)
                        .build(),
                )
            }
            runCatching { session.setCallback(null) }
            runCatching { session.isActive = false }
            runCatching { session.release() }
        }
    }

    companion object {
        const val MAX_STEPS = 25
        private const val SESSION_TAG = "SplitSoundsCastVolume"

        fun stepToGain(step: Int): Float {
            val clamped = step.coerceIn(0, MAX_STEPS)
            if (clamped == 0) return 0f
            if (clamped == MAX_STEPS) return 1f
            return (clamped.toFloat() / MAX_STEPS.toFloat()).pow(1.8f)
        }
    }
}
