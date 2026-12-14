package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmPeakLimiterTest {

    @Test
    fun `limits positive and negative full scale peaks below encoder ceiling`() {
        val limiter = PcmPeakLimiter(ceiling = 0.92f)
        val pcm = encode(shortArrayOf(32767, -32768, 16384))

        val result = limiter.process(pcm)
        val decoded = decode(result)

        val peak = decoded.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("Peak $peak exceeded configured ceiling", peak <= 30147)
        assertEquals(result, pcm)
    }

    @Test
    fun `leaves audio below ceiling unchanged before gain reduction`() {
        val limiter = PcmPeakLimiter(ceiling = 0.92f)
        val original = shortArrayOf(10000, -12000, 5000)
        val result = decode(limiter.process(encode(original)))

        assertTrue(original.contentEquals(result))
    }

    @Test
    fun `releases gain gradually after a loud buffer`() {
        val limiter = PcmPeakLimiter(ceiling = 0.92f)
        limiter.process(encode(shortArrayOf(32767, -32768)))
        val afterAttack = decode(limiter.process(encode(shortArrayOf(10000))))[0].toInt()

        assertTrue("Release should recover gradually without an abrupt jump", afterAttack in 9200..9400)
    }

    private fun encode(samples: ShortArray): ByteArray {
        val bytes = ByteArray(samples.size * 2)
        samples.forEachIndexed { index, sample ->
            bytes[index * 2] = sample.toInt().toByte()
            bytes[index * 2 + 1] = (sample.toInt() shr 8).toByte()
        }
        return bytes
    }

    private fun decode(bytes: ByteArray): ShortArray =
        ShortArray(bytes.size / 2) { index ->
            ((bytes[index * 2 + 1].toInt() shl 8) or (bytes[index * 2].toInt() and 0xff)).toShort()
        }
}
