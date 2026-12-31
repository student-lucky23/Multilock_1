package com.lucky.multilock

import android.content.Context
import android.content.SharedPreferences

// FEATURE 1: Biometric Fingerprint Router - Fast profile mapping and management
object BiometricRouterManager {
    private const val PREFS_NAME = "multilock_biometric_router"
    private const val KEY_DEFAULT_BIOMETRIC_PROFILE = "default_biometric_profile"
    private const val KEY_ENABLE_BIOMETRIC_ROUTER = "enable_biometric_router"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // Biometric routing enabled check
    fun isRouterEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_ENABLE_BIOMETRIC_ROUTER, true)
    }

    // Toggle biometric router setting
    fun setRouterEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_ENABLE_BIOMETRIC_ROUTER, enabled).apply()
    }

    // Get mapped profile ID for fingerprint unlock
    fun getMappedProfile(context: Context): String {
        return getPrefs(context).getString(KEY_DEFAULT_BIOMETRIC_PROFILE, SecurityManager.PROFILE_MAIN)
            ?: SecurityManager.PROFILE_MAIN
    }

    // Save target profile ID for fingerprint unlock
    fun setMappedProfile(context: Context, profileId: String) {
        getPrefs(context).edit().putString(KEY_DEFAULT_BIOMETRIC_PROFILE, profileId).apply()
    }
}
