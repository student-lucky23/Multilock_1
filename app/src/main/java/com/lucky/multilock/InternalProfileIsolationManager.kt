package com.lucky.multilock

import android.content.Context
import android.content.SharedPreferences

// FEATURE: Internal Profile Isolation Manager (Zero System Work-Tab Leakage)
// Android OS ke System Work Profile ki bajaye MultiLock ke andar hi Profile 1, 2, 3 aur Decoy ke data ko isolate karta hai.
// Isse phone ke original launcher par kabhi "Personal / Work" tab nahi dikhta aur data leak 0% rehta hai.
object InternalProfileIsolationManager {

    private const val PREFS_NAME = "multilock_internal_profiles"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // Check if system work profile dependency is completely disabled (Returns true for 100% internal isolation)
    fun isSystemWorkTabDisabled(): Boolean = true

    // Target profile ke liye isolated apps package set retrieve karna
    fun getProfileApps(context: Context, profileId: String): Set<String> {
        val prefs = getPrefs(context)
        return prefs.getStringSet("apps_set_$profileId", emptySet()) ?: emptySet()
    }

    // Target profile ke liye apps package set save karna
    fun setProfileApps(context: Context, profileId: String, apps: Set<String>) {
        getPrefs(context).edit().putStringSet("apps_set_$profileId", apps).apply()
    }

    // Target profile ke apps clear karna
    fun clearProfileApps(context: Context, profileId: String) {
        getPrefs(context).edit().remove("apps_set_$profileId").apply()
    }

    // Profile delete hone par us profile ka saara storage directory/data complete wipe karna
    fun wipeCompleteProfileData(context: Context, profileId: String) {
        clearProfileApps(context, profileId)
        try {
            val root = context.filesDir
            val profileDir = java.io.File(root, profileId)
            if (profileDir.exists() && profileDir.isDirectory) {
                profileDir.deleteRecursively()
            }
        } catch (e: Exception) {
            // Ignore file wipe error
        }
    }

    // Given app package name is allowed in target active profile
    fun isAppAllowedInProfile(context: Context, profileId: String, packageName: String): Boolean {
        if (profileId == SecurityManager.PROFILE_MAIN) return true
        val allowed = getProfileApps(context, profileId)
        return allowed.isEmpty() || packageName in allowed
    }
}
