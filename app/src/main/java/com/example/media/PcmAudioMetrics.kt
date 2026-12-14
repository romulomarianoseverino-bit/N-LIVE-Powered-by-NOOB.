package com.example.media

import kotlin.math.sqrt

/** PCM 16-bit little-endian analysis and mixing helpers. */
internal object PcmAudioMetrics {
    fun rms16Le(buffer: ByteArray, byteCount: Int = buffer.size): Float {
        val safeCount = minOf(byteCount, buffer.size) and -2
        if (safeCount <= 0) return 0f
        var sumSquares = 0.0
        var count = 0
        var i = 0
        while (i + 1 < safeCount) {
            val sample = readSample(buffer, i)
            sumSquares += sample.toDouble() * sample.toDouble()
            count++
            i += 2
        }
        return if (count == 0) 0f else
            (sqrt(sumSquares / count) / 32768.0).toFloat().coerceIn(0f, 1f)
    }

    /** Mirrors RootEncoder's independent gain + saturated-sum mixer. */
    fun mix16Le(
        microphone: ByteArray,
        internalAudio: ByteArray,
        microphoneGain: Float,
        internalGain: Float,
        destination: ByteArray
    ): Boolean {
        if (microphone.size != internalAudio.size ||
            destination.size != microphone.size || microphone.size % 2 != 0
        ) return false
        val micGain = microphoneGain.coerceAtLeast(0f)
        val deviceGain = internalGain.coerceAtLeast(0f)
        var i = 0
        while (i + 1 < microphone.size) {
            val mic = (readSample(microphone, i) * micGain).toInt()
            val device = (readSample(internalAudio, i) * deviceGain).toInt()
            val mixed = (mic + device).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            destination[i] = mixed.toByte()
            destination[i + 1] = (mixed shr 8).toByte()
            i += 2
        }
        return true
    }

    private fun readSample(buffer: ByteArray, offset: Int): Int =
        ((buffer[offset + 1].toInt() shl 8) or (buffer[offset].toInt() and 0xff)).toShort().toInt()
}
