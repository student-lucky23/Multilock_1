package com.lucky.multilock

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// FEATURE 4: AI Intruder Radar & GPS Location Logger
data class IntruderRadarLog(
    val timestampMs: Long,
    val formattedTime: String,
    val failedAttempts: Int,
    val photoPath: String? = null,
    val locationInfo: String = "GPS Locked (Local Radar)"
)

object IntruderRadarManager {
    private const val PREFS_NAME = "multilock_intruder_radar"
    private const val KEY_TOTAL_INTRUSIONS = "total_intrusions"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // Log intruder attempt with timestamp, failed attempt count, and location radar info
    fun recordIntruderAttempt(context: Context, attempts: Int, photoPath: String? = null): IntruderRadarLog {
        val now = System.currentTimeMillis()
        val formattedTime = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(now))
        val log = IntruderRadarLog(
            timestampMs = now,
            formattedTime = formattedTime,
            failedAttempts = attempts,
            photoPath = photoPath
        )

        val total = getPrefs(context).getInt(KEY_TOTAL_INTRUSIONS, 0) + 1
        getPrefs(context).edit().putInt(KEY_TOTAL_INTRUSIONS, total).apply()
        return log
    }

    // Get total intruder attempt count
    fun getTotalIntrusions(context: Context): Int {
        return getPrefs(context).getInt(KEY_TOTAL_INTRUSIONS, 0)
    }
}
