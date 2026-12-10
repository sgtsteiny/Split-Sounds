package com.example.audio

import java.util.Arrays

/**
 * Click-free 16-bit little-endian stereo PCM software gain ramp.
 * Keeps AudioTrack at unity gain while applying smooth per-frame volume scaling
 * that works consistently across Bluetooth A2DP, LE Audio, and Absolute Volume stacks.
 */
object PcmGainScaler {

    fun applyStereoPcm16GainRamp(
        buffer: ByteArray,
        byteCount: Int,
        startGain: Float,
        endGain: Float,
    ): Float {
        val alignedBytes = byteCount and 3.inv()
        if (alignedBytes <= 0) return endGain

        val clampedStart = startGain.coerceIn(0f, 1f)
        val clampedEnd = endGain.coerceIn(0f, 1f)

        // Fast path: full mute
        if (clampedStart <= 0.0001f && clampedEnd <= 0.0001f) {
            Arrays.fill(buffer, 0, alignedBytes, 0.toByte())
            return 0f
        }

        // Fast path: unity pass-through
        if (clampedStart >= 0.9999f && clampedEnd >= 0.9999f) {
            return 1f
        }

        val frameCount = alignedBytes ushr 2
        val gainDelta = (clampedEnd - clampedStart) / frameCount.toFloat()
        var gain = clampedStart
        var offset = 0

        while (offset < alignedBytes) {
            val left = (buffer[offset].toInt() and 0xFF) or (buffer[offset + 1].toInt() shl 8)
            val right = (buffer[offset + 2].toInt() and 0xFF) or (buffer[offset + 3].toInt() shl 8)

            val scaledLeft = (left * gain).toInt().coerceIn(-32768, 32767)
            val scaledRight = (right * gain).toInt().coerceIn(-32768, 32767)

            buffer[offset] = (scaledLeft and 0xFF).toByte()
            buffer[offset + 1] = ((scaledLeft shr 8) and 0xFF).toByte()
            buffer[offset + 2] = (scaledRight and 0xFF).toByte()
            buffer[offset + 3] = ((scaledRight shr 8) and 0xFF).toByte()

            gain += gainDelta
            offset += 4
        }

        return clampedEnd
    }
}
