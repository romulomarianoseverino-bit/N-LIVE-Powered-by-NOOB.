package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmAudioMetricsTest {
    @Test fun silenceHasZeroRms() {
        assertEquals(0f, PcmAudioMetrics.rms16Le(byteArrayOf(0, 0, 0, 0)), 0.0001f)
    }

    @Test fun fullScaleSamplesHaveExpectedRms() {
        assertEquals(32767f / 32768f, PcmAudioMetrics.rms16Le(byteArrayOf(0xFF.toByte(), 0x7F)), 0.0001f)
        assertEquals(1f, PcmAudioMetrics.rms16Le(byteArrayOf(0x00, 0x80.toByte())), 0.0001f)
    }

    @Test fun rmsOnlyUsesReadByteCountAndIgnoresOddTail() {
        val pcm = byteArrayOf(0x00, 0x40, 0x00, 0x40, 0xFF.toByte())
        assertEquals(0.5f, PcmAudioMetrics.rms16Le(pcm, 4), 0.0001f)
        assertEquals(0.5f, PcmAudioMetrics.rms16Le(pcm), 0.0001f)
    }

    @Test fun mixAppliesIndependentInputGains() {
        val mic = byteArrayOf(0x00, 0x20) // 8192
        val game = byteArrayOf(0x00, 0x10) // 4096
        val output = ByteArray(2)
        assertTrue(PcmAudioMetrics.mix16Le(mic, game, 0.5f, 1f, output))
        assertEquals(8192, decode(output))
    }

    @Test fun mixSupportsMicrophoneGainAboveUnity() {
        val mic = byteArrayOf(0x00, 0x20) // 8192
        val silence = byteArrayOf(0, 0)
        val output = ByteArray(2)
        assertTrue(PcmAudioMetrics.mix16Le(mic, silence, 1.2f, 1f, output))
        assertEquals(9830, decode(output))
    }

    @Test fun mixReducesCombinedPeaksBeforePcmClipping() {
        val full = byteArrayOf(0xFF.toByte(), 0x7F)
        val output = ByteArray(2)
        assertTrue(PcmAudioMetrics.mix16Le(full, full, 1f, 1f, output))
        assertTrue(decode(output) in 28834..28836)
        assertTrue(decode(output) < Short.MAX_VALUE.toInt())
    }

    private fun decode(pcm: ByteArray): Int =
        ((pcm[1].toInt() shl 8) or (pcm[0].toInt() and 0xFF)).toShort().toInt()
}
