package com.example.network

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Prevents repeated YouTube live-creation calls after the API explicitly reports
 * that the project quota has been exhausted.
 */
object YouTubeQuotaPolicy {
    fun isQuotaExceeded(httpCode: Int, errorBody: String?): Boolean {
        if (httpCode != 403 || errorBody.isNullOrBlank()) return false
        return Regex("\\\"reason\\\"\\s*:\\s*\\\"quotaExceeded\\\"", RegexOption.IGNORE_CASE)
            .containsMatchIn(errorBody)
    }

    /** YouTube Data API daily quota resets at midnight US Pacific time. */
    fun nextDailyResetAtMs(nowMs: Long = System.currentTimeMillis()): Long {
        val pacific = TimeZone.getTimeZone("America/Los_Angeles")
        val calendar = Calendar.getInstance(pacific, Locale.US).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendar.timeInMillis
    }
}
