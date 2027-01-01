package com.lucky.multilock

import android.content.Context
import android.content.SharedPreferences

// REQUIREMENT 4: Drag-Drop App Rearrangement & Multi-Page Home Screen Manager
// User apps ko custom position par move kar sakta hai aur Home Screen par Multiple Pages create/arrange kar sakta hai.
object MultiPageHomeLayoutManager {

    private const val PREFS_NAME = "multilock_multipage_home"
    private const val KEY_PAGE_COUNT = "home_page_count"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // Get total custom pages created by user on home launcher
    fun getPageCount(context: Context): Int {
        return getPrefs(context).getInt(KEY_PAGE_COUNT, 2)
    }

    // Add a new blank page to home launcher
    fun addNewPage(context: Context): Int {
        val current = getPageCount(context)
        val updated = (current + 1).coerceAtMost(10)
        getPrefs(context).edit().putInt(KEY_PAGE_COUNT, updated).apply()
        return updated
    }

    // Save app ordering or page index assignment
    fun setAppPageAssignment(context: Context, packageName: String, pageIndex: Int) {
        getPrefs(context).edit().putInt("app_page_$packageName", pageIndex).apply()
    }

    // Get assigned page index for a given app
    fun getAppPageAssignment(context: Context, packageName: String, defaultPage: Int = 1): Int {
        return getPrefs(context).getInt("app_page_$packageName", defaultPage)
    }

    // Save custom app ordering after long-press drag/move
    fun saveCustomAppOrder(context: Context, profileId: String, packages: List<String>) {
        val joined = packages.joinToString(",")
        getPrefs(context).edit().putString("custom_app_order_$profileId", joined).apply()
    }

    // Retrieve custom app ordering list
    fun getCustomAppOrder(context: Context, profileId: String): List<String> {
        val joined = getPrefs(context).getString("custom_app_order_$profileId", null) ?: return emptyList()
        return if (joined.isBlank()) emptyList() else joined.split(",")
    }
}
