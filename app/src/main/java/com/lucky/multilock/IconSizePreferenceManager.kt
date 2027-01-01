package com.lucky.multilock

import android.content.Context
import android.content.SharedPreferences

// REQUIREMENT 2: App Icon Size Customization Manager (Small, Medium, Large)
// User settings me jaakar launcher app icons ki size Small (42dp), Medium (56dp), ya Large (72dp) set kar sakta hai.
enum class AppIconSize(val label: String, val sizeDp: Int) {
    SMALL("Small (Compact)", 42),
    MEDIUM("Medium (Standard)", 56),
    LARGE("Large (Big)", 72)
}

object IconSizePreferenceManager {
    private const val PREFS_NAME = "multilock_icon_size_prefs"
    private const val KEY_ICON_SIZE = "selected_icon_size"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // Selected icon size preference read karna
    fun getIconSize(context: Context): AppIconSize {
        val name = getPrefs(context).getString(KEY_ICON_SIZE, AppIconSize.MEDIUM.name) ?: AppIconSize.MEDIUM.name
        return try {
            AppIconSize.valueOf(name)
        } catch (e: Exception) {
            AppIconSize.MEDIUM
        }
    }

    // Selected icon size preference save karna
    fun setIconSize(context: Context, size: AppIconSize) {
        getPrefs(context).edit().putString(KEY_ICON_SIZE, size.name).apply()
    }
}
