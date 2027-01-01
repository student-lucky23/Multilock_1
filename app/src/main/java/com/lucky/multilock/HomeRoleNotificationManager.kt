package com.lucky.multilock

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat

// REQUIREMENT 3: Default Home Launcher Role & Notification Manager
// Notification bhejta hai ki MultiLock ko Default Home Launcher set karein. Notification tap karne par System Home Settings khulti hai.
object HomeRoleNotificationManager {

    private const val CHANNEL_ID = "multilock_home_role_channel"
    private const val NOTIFICATION_ID = 2001

    // Default Home notification post karna agar MultiLock default launcher nahi hai
    fun showDefaultHomeNotification(context: Context) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        // 1. Create Notification Channel on Android O+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Default Launcher Prompt",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies user to select MultiLock or System OS launcher"
            }
            notificationManager.createNotificationChannel(channel)
        }

        // 2. Intent to open System Home App Selection settings
        val settingsIntent = Intent(Settings.ACTION_HOME_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0

        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            settingsIntent,
            pendingFlags
        )

        // 3. Build Notification
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Set MultiLock as Default Launcher")
            .setContentText("Tap to open Settings and select MultiLock or System Launcher")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        try {
            notificationManager.notify(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            // Notification permission catch
        }
    }

    // Cancel notification once set as home
    fun dismissNotification(context: Context) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        notificationManager?.cancel(NOTIFICATION_ID)
    }
}
