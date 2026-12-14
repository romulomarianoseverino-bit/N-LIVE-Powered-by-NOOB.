package com.example.media

/**
 * Peak limiter for signed 16-bit little-endian PCM buffers.
 *
 * Fast attack limits transient peaks before AAC encoding; gradual release
 * avoids abrupt gain changes between adjacent audio buffers.
 */
internal class PcmPeakLimiter(
    private val ceiling: Float = 0.92f,
    private val releaseCoefficient: Float = 0.08f
) {
    private var currentGain = 1f

    init {
        require(ceiling in 0.1f..1f)
        require(releaseCoefficient in 0.001f..1f)
    }

    @Synchronized
    fun process(pcmBuffer: ByteArray): ByteArray {
        if (pcmBuffer.size < 2) return pcmBuffer

        var peak = 0f
        var index = 0
        while (index + 1 < pcmBuffer.size) {
            val sample = readSample(pcmBuffer, index)
            peak = maxOf(peak, kotlin.math.abs(sample.toFloat()) / 32768f)
            index += 2
        }

        val targetGain = if (peak > ceiling) ceiling / peak else 1f
        currentGain = if (targetGain < currentGain) {
            targetGain
        } else {
            (currentGain + (targetGain - currentGain) * releaseCoefficient).coerceAtMost(1f)
        }

        index = 0
        while (index + 1 < pcmBuffer.size) {
            val limited = (readSample(pcmBuffer, index) * currentGain)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcmBuffer[index] = limited.toByte()
            pcmBuffer[index + 1] = (limited shr 8).toByte()
            index += 2
        }
        return pcmBuffer
    }

    private fun readSample(buffer: ByteArray, offset: Int): Int =
        ((buffer[offset + 1].toInt() shl 8) or (buffer[offset].toInt() and 0xff)).toShort().toInt()
}
