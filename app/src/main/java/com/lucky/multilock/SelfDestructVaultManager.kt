package com.lucky.multilock

import android.content.Context
import java.io.File

// FEATURE 5: Self-Destructing / Ephemeral Vault Manager (Burn-After-Reading)
enum class EphemeralDuration(val millis: Long) {
    ONE_HOUR(3600_000L),
    TWENTY_FOUR_HOURS(86400_000L),
    VIEW_ONCE(0L)
}

object SelfDestructVaultManager {

    // Check if a vault item has expired based on creation timestamp and duration
    fun isFileExpired(creationTimeMs: Long, duration: EphemeralDuration): Boolean {
        if (duration == EphemeralDuration.VIEW_ONCE) return false
        val now = System.currentTimeMillis()
        return (now - creationTimeMs) >= duration.millis
    }

    // Auto-wipe expired files in vault directory
    fun autoWipeExpiredVaultFiles(vaultDir: File, duration: EphemeralDuration) {
        if (!vaultDir.exists() || !vaultDir.isDirectory) return
        val files = vaultDir.listFiles() ?: return
        for (file in files) {
            val lastModified = file.lastModified()
            if (isFileExpired(lastModified, duration)) {
                try {
                    file.delete()
                } catch (e: Exception) {
                    // Ignore file deletion error during background wipe
                }
            }
        }
    }

    // Securely wipe file immediately after view (Burn after reading)
    fun burnAfterReading(file: File): Boolean {
        return try {
            if (file.exists()) {
                file.delete()
            } else false
        } catch (e: Exception) {
            false
        }
    }
}
