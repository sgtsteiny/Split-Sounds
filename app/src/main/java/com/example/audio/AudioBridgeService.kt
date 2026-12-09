package com.example.audio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.tile.SplitSoundsTileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Foreground service active ONLY when the user explicitly starts the Audio Playback Capture Bridge.
 * Captures internal app playback audio (Android 10+) and routes it to a specific Bluetooth device
 * or the built-in speaker via AudioTrack.setPreferredDevice with real-time PCM gain control.
 */
class AudioBridgeService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var captureJob: Job? = null
    private var mediaProjection: MediaProjection? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopBridgeInternal(null)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopBridgeInternal(null)
                return START_NOT_STICKY
            }
            ACTION_UPDATE_TARGET -> {
                val newTargetId = intent.getIntExtra(EXTRA_TARGET_DEVICE_ID, -1).takeIf { it >= 0 }
                val newTargetName = intent.getStringExtra(EXTRA_TARGET_DEVICE_NAME) ?: "Phone Speaker"
                updateOutputDeviceLive(newTargetId, newTargetName)
                return START_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
                }
                val targetDeviceId = intent.getIntExtra(EXTRA_TARGET_DEVICE_ID, -1).takeIf { it >= 0 }
                val targetDeviceName = intent.getStringExtra(EXTRA_TARGET_DEVICE_NAME) ?: "Phone Speaker"
                val sourceAppLabel = intent.getStringExtra(EXTRA_SOURCE_APP_LABEL) ?: "Captured App Audio"
                val sourcePackageName = intent.getStringExtra(EXTRA_SOURCE_PACKAGE_NAME)?.takeIf { it.isNotBlank() }

                if (resultCode != Activity.RESULT_OK || data == null) {
                    AudioBridgeStateHolder.setStopped("Capture permission was cancelled.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startBridgeInternal(
                    resultCode = resultCode,
                    projectionData = data,
                    targetDeviceId = targetDeviceId,
                    targetDeviceName = targetDeviceName,
                    sourceAppLabel = sourceAppLabel,
                    sourcePackageName = sourcePackageName,
                )
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startBridgeInternal(
        resultCode: Int,
        projectionData: Intent,
        targetDeviceId: Int?,
        targetDeviceName: String,
        sourceAppLabel: String,
        sourcePackageName: String?,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            AudioBridgeStateHolder.setStopped("Audio Playback Capture requires Android 10 or higher.")
            stopSelf()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            AudioBridgeStateHolder.setStopped("Internal audio capture permission is required.")
            stopSelf()
            return
        }

        ensureNotificationChannel()
        val notification = buildBridgeNotification(targetDeviceName, sourceAppLabel)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        stopAudioResourcesOnly()

        try {
            val mpManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mpManager.getMediaProjection(resultCode, projectionData)
            if (projection == null) {
                stopBridgeInternal("Android declined to start MediaProjection.")
                return
            }
            mediaProjection = projection
            projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))

            val myUid = Process.myUid()
            val resolvedAppUid = sourcePackageName?.let { pkg ->
                runCatching { packageManager.getApplicationInfo(pkg, 0).uid }
                    .getOrNull()
                    ?.takeIf { it > 0 && it != myUid }
            }

            val captureConfigBuilder = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)

            // Android disallows calling addMatchingUid and excludeUid together on the same builder.
            // When routing a specific saved app, isolate strictly to that app's UID (which already excludes us).
            // Otherwise, explicitly exclude Split Sounds' own UID to prevent self-capture echo loops.
            if (resolvedAppUid != null) {
                captureConfigBuilder.addMatchingUid(resolvedAppUid)
            } else {
                captureConfigBuilder.excludeUid(myUid)
            }
            val captureConfig = captureConfigBuilder.build()

            val sampleRate = 48_000
            val audioFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()

            val minRecordBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(2048)

            val record = AudioRecord.Builder()
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(minRecordBuf)
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()

            val minTrackBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(2048)

            val trackAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
                .build()

            val track = AudioTrack.Builder()
                .setAudioAttributes(trackAttributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setBufferSizeInBytes(minTrackBuf)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val preferredSink = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.id == targetDeviceId }
            if (preferredSink != null) {
                track.preferredDevice = preferredSink
            }

            audioRecord = record
            audioTrack = track

            record.startRecording()
            track.play()

            AudioBridgeStateHolder.setRunning(
                targetDeviceId = targetDeviceId,
                targetDeviceName = targetDeviceName,
                sourceAppLabel = sourceAppLabel,
                sourcePackageName = sourcePackageName,
                isUidIsolated = resolvedAppUid != null,
            )
            requestTileRefresh()

            captureJob = serviceScope.launch {
                val frameSize = 512
                val buffer = ShortArray(frameSize)
                var meterCounter = 0
                while (isActive) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        val gain = AudioBridgeStateHolder.gainMultiplier
                        var sumSquares = 0.0
                        for (i in 0 until read) {
                            val scaled = (buffer[i] * gain).toInt()
                                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                .toShort()
                            buffer[i] = scaled
                            val norm = scaled / 32768.0
                            sumSquares += norm * norm
                        }
                        track.write(buffer, 0, read)
                        meterCounter++
                        if (meterCounter >= 6) {
                            meterCounter = 0
                            val rms = sqrt(sumSquares / read.toDouble()).toFloat()
                            AudioBridgeStateHolder.updateLiveAudioLevel((rms * 3.2f).coerceIn(0f, 1f))
                        }
                    } else if (read < 0) {
                        break
                    }
                }
            }
        } catch (e: Exception) {
            stopBridgeInternal("Audio bridge failed: ${e.localizedMessage ?: "unknown error"}")
        }
    }

    private fun updateOutputDeviceLive(newTargetId: Int?, newTargetName: String) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val sink = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.id == newTargetId }
        if (sink != null) {
            audioTrack?.preferredDevice = sink
            AudioBridgeStateHolder.setTargetSelection(newTargetId, newTargetName)
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(
                NOTIFICATION_ID,
                buildBridgeNotification(
                    newTargetName,
                    AudioBridgeStateHolder.state.value.sourceAppLabel,
                ),
            )
            requestTileRefresh()
        }
    }

    private fun stopAudioResourcesOnly() {
        captureJob?.cancel()
        captureJob = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null

        try {
            audioTrack?.stop()
        } catch (_: Exception) {
        }
        try {
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null

        try {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null
    }

    private fun stopBridgeInternal(errorMessage: String?) {
        stopAudioResourcesOnly()
        AudioBridgeStateHolder.setStopped(errorMessage)
        requestTileRefresh()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun requestTileRefresh() {
        try {
            TileService.requestListeningState(
                this,
                ComponentName(this, SplitSoundsTileService::class.java),
            )
        } catch (_: Exception) {
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.bridge_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.bridge_notification_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildBridgeNotification(targetDeviceName: String, sourceLabel: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AudioBridgeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qs_split_sounds)
            .setContentTitle(getString(R.string.bridge_notification_title))
            .setContentText("Routing $sourceLabel → $targetDeviceName")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.bridge_notification_stop), stopIntent)
            .build()
    }

    override fun onDestroy() {
        stopAudioResourcesOnly()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "split_sounds_bridge_channel"
        private const val NOTIFICATION_ID = 4102

        const val ACTION_START = "com.example.action.BRIDGE_START"
        const val ACTION_STOP = "com.example.action.BRIDGE_STOP"
        const val ACTION_UPDATE_TARGET = "com.example.action.BRIDGE_UPDATE_TARGET"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_PROJECTION_DATA = "extra_projection_data"
        const val EXTRA_TARGET_DEVICE_ID = "extra_target_device_id"
        const val EXTRA_TARGET_DEVICE_NAME = "extra_target_device_name"
        const val EXTRA_SOURCE_APP_LABEL = "extra_source_app_label"
        const val EXTRA_SOURCE_PACKAGE_NAME = "extra_source_package_name"

        fun createStartIntent(
            context: Context,
            resultCode: Int,
            projectionData: Intent,
            targetDeviceId: Int?,
            targetDeviceName: String,
            sourceAppLabel: String,
            sourcePackageName: String? = null,
        ): Intent = Intent(context, AudioBridgeService::class.java).apply {
            action = ACTION_START
            putExtra(EXTRA_RESULT_CODE, resultCode)
            putExtra(EXTRA_PROJECTION_DATA, projectionData)
            putExtra(EXTRA_TARGET_DEVICE_ID, targetDeviceId ?: -1)
            putExtra(EXTRA_TARGET_DEVICE_NAME, targetDeviceName)
            putExtra(EXTRA_SOURCE_APP_LABEL, sourceAppLabel)
            if (!sourcePackageName.isNullOrBlank()) {
                putExtra(EXTRA_SOURCE_PACKAGE_NAME, sourcePackageName)
            }
        }

        fun createStopIntent(context: Context): Intent =
            Intent(context, AudioBridgeService::class.java).setAction(ACTION_STOP)

        fun createUpdateTargetIntent(
            context: Context,
            targetDeviceId: Int,
            targetDeviceName: String,
        ): Intent = Intent(context, AudioBridgeService::class.java).apply {
            action = ACTION_UPDATE_TARGET
            putExtra(EXTRA_TARGET_DEVICE_ID, targetDeviceId)
            putExtra(EXTRA_TARGET_DEVICE_NAME, targetDeviceName)
        }
    }
}
