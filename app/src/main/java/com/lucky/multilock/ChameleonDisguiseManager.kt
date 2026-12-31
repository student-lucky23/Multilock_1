package com.lucky.multilock

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

// FEATURE 2: Chameleon Disguise Manager - Dynamic App Icon & Name Disguise
enum class DisguiseMode(val title: String, val aliasClassName: String) {
    DEFAULT("MultiLock (Original)", "com.lucky.multilock.MainActivity"),
    CALCULATOR("Calculator Disguise", "com.lucky.multilock.MainActivityCalculator"),
    NOTES("Notes Disguise", "com.lucky.multilock.MainActivityNotes"),
    WEATHER("Weather Disguise", "com.lucky.multilock.MainActivityWeather")
}

object ChameleonDisguiseManager {
    private const val PREFS_NAME = "multilock_chameleon_disguise"
    private const val KEY_DISGUISE_MODE = "current_disguise_mode"

    // Set dynamic disguise mode for app launcher
    fun setDisguiseMode(context: Context, mode: DisguiseMode) {
        val pm = context.packageManager
        
        // Save selected mode in prefs
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DISGUISE_MODE, mode.name)
            .apply()

        // Enable target alias and disable default/other aliases
        for (m in DisguiseMode.entries) {
            val state = if (m == mode) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            try {
                pm.setComponentEnabledSetting(
                    ComponentName(context, m.aliasClassName),
                    state,
                    PackageManager.DONT_KILL_APP
                )
            } catch (e: Exception) {
                // Ignore alias configuration exception if component not registered in manifest
            }
        }
    }

    // Get active disguise mode
    fun getCurrentDisguiseMode(context: Context): DisguiseMode {
        val name = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DISGUISE_MODE, DisguiseMode.DEFAULT.name) ?: DisguiseMode.DEFAULT.name
        return try {
            DisguiseMode.valueOf(name)
        } catch (e: Exception) {
            DisguiseMode.DEFAULT
        }
    }
}
