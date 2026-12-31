package com.lucky.multilock

import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppLockService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var isMonitoring = false
    private var lastForegroundApp: String = ""

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                unlockedPackages.clear()
                lastForegroundApp = ""
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        registerReceiver(screenReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_UNLOCK_PACKAGE) {
            val pkg = intent.getStringExtra(EXTRA_PACKAGE)
            if (!pkg.isNullOrEmpty()) {
                unlockedPackages.add(pkg)
            }
        }

        startForegroundServiceNotification()

        if (!isMonitoring) {
            isMonitoring = true
            startAppMonitoring()
        }

        return START_STICKY
    }

    private fun startForegroundServiceNotification() {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("MultiLock Protection Active")
            .setContentText("App Locker background protection is running")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startAppMonitoring() {
        serviceScope.launch {
            val usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            while (isMonitoring) {
                try {
                    val currentApp = getForegroundApp(usageStatsManager)
                    if (
                        currentApp.isNotEmpty() &&
                        currentApp != packageName &&
                        currentApp != lastForegroundApp
                    ) {
                        val lockedApps = getLockedPackages(this@AppLockService)
                        if (
                            lockedApps.contains(currentApp) &&
                            !unlockedPackages.contains(currentApp)
                        ) {
                            lastForegroundApp = currentApp
                            launchLockOverlay(currentApp)
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                delay(500)
            }
        }
    }

    private fun getForegroundApp(usageStatsManager: UsageStatsManager): String {
        var currentApp = ""
        val time = System.currentTimeMillis()
        val usageEvents = usageStatsManager.queryEvents(time - 3000, time)
        val event = UsageEvents.Event()

        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                currentApp = event.packageName
            }
        }
        return currentApp
    }

    private fun launchLockOverlay(packageName: String) {
        val lockIntent = Intent(this, AppLockActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(EXTRA_LOCKED_PACKAGE_NAME, packageName)
        }
        startActivity(lockIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        isMonitoring = false
        serviceScope.cancel()
        try {
            unregisterReceiver(screenReceiver)
        } catch (e: Exception) {
            // Receiver not registered
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "App Lock Protection Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "app_lock_service_channel"
        const val NOTIFICATION_ID = 1001
        const val EXTRA_LOCKED_PACKAGE_NAME = "extra_locked_package_name"
        const val ACTION_UNLOCK_PACKAGE = "com.lucky.multilock.UNLOCK_PACKAGE"
        const val EXTRA_PACKAGE = "extra_package"

        val unlockedPackages = mutableSetOf<String>()

        private const val PREF_FILE = "secure_multilock_applock_prefs"
        private const val KEY_LOCKED_PACKAGES = "locked_packages"

        private fun getEncryptedPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            return EncryptedSharedPreferences.create(
                context.applicationContext,
                PREF_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }

        suspend fun getLockedPackages(context: Context): Set<String> = withContext(Dispatchers.IO) {
            try {
                val prefs = getEncryptedPrefs(context)
                prefs.getStringSet(KEY_LOCKED_PACKAGES, emptySet()) ?: emptySet()
            } catch (e: Exception) {
                emptySet()
            }
        }

        suspend fun setPackageLocked(
            context: Context,
            packageName: String,
            locked: Boolean
        ) = withContext(Dispatchers.IO) {
            try {
                val prefs = getEncryptedPrefs(context)
                val current = prefs.getStringSet(KEY_LOCKED_PACKAGES, emptySet())?.toMutableSet()
                    ?: mutableSetOf()
                if (locked) {
                    current.add(packageName)
                } else {
                    current.remove(packageName)
                }
                prefs.edit().putStringSet(KEY_LOCKED_PACKAGES, current).apply()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        fun unlockPackageSession(context: Context, packageName: String) {
            unlockedPackages.add(packageName)
        }

        fun hasUsageStatsPermission(context: Context): Boolean {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(),
                    context.packageName
                )
            }
            return mode == AppOpsManager.MODE_ALLOWED
        }

        fun hasOverlayPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(context)
            } else {
                true
            }
        }

        fun startService(context: Context) {
            val intent = Intent(context, AppLockService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            val intent = Intent(context, AppLockService::class.java)
            context.stopService(intent)
        }
    }
}
