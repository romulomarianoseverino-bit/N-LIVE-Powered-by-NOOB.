package com.example.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class YouTubeQuotaPolicyTest {

    @Test
    fun detectsOnlyExplicitQuotaExceededResponses() {
        val quotaError = """{"error":{"errors":[{"reason":"quotaExceeded"}]}}"""
        val otherError = """{"error":{"errors":[{"reason":"accessNotConfigured"}]}}"""

        assertTrue(YouTubeQuotaPolicy.isQuotaExceeded(403, quotaError))
        assertFalse(YouTubeQuotaPolicy.isQuotaExceeded(403, otherError))
        assertFalse(YouTubeQuotaPolicy.isQuotaExceeded(400, quotaError))
        assertFalse(YouTubeQuotaPolicy.isQuotaExceeded(403, null))
    }

    @Test
    fun calculatesNextResetAtPacificMidnight() {
        val zone = TimeZone.getTimeZone("America/Los_Angeles")
        val now = Calendar.getInstance(zone, Locale.US).apply {
            set(2026, Calendar.DECEMBER, 2, 23, 45, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val reset = Calendar.getInstance(zone, Locale.US).apply {
            timeInMillis = YouTubeQuotaPolicy.nextDailyResetAtMs(now)
        }

        assertEquals(2026, reset.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, reset.get(Calendar.MONTH))
        assertEquals(3, reset.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, reset.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, reset.get(Calendar.MINUTE))
        assertEquals(0, reset.get(Calendar.SECOND))
    }
}
