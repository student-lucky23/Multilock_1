package com.lucky.multilock

import android.content.Context
import android.content.SharedPreferences

object NotificationShieldManager {
    private const val PREF_NAME = "multilock_notification_shield"
    private const val KEY_SHIELD_ENABLED = "shield_enabled"
    private const val KEY_DISGUISE_TEXT = "disguise_text"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun isShieldEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_SHIELD_ENABLED, false)
    }

    fun setShieldEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_SHIELD_ENABLED, enabled).apply()
    }

    fun getDisguiseText(context: Context): String {
        return getPrefs(context).getString(KEY_DISGUISE_TEXT, "System notification") ?: "System notification"
    }

    fun setDisguiseText(context: Context, text: String) {
        getPrefs(context).edit().putString(KEY_DISGUISE_TEXT, text).apply()
    }
}
