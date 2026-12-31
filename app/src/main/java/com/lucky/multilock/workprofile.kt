package com.lucky.multilock

import android.app.Activity
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.widget.Toast
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import kotlin.concurrent.thread

private const val ACTION_CLONE = "com.lucky.multilock.CLONE"
private const val ACTION_STATUS = "com.lucky.multilock.INSTALL_STATUS"

/** Work Profile ke andar MultiLock ka admin. */
class WorkAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) = configure(context)
    override fun onProfileProvisioningComplete(context: Context, intent: Intent) = configure(context)

    private fun configure(context: Context) {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        if (!dpm.isProfileOwnerApp(context.packageName)) return
        val admin = ComponentName(context, WorkAdminReceiver::class.java)
        dpm.setProfileName(admin, "Profile 1")
        // Main profile se "app add karo" request yahan tak aa sake.
        dpm.addCrossProfileIntentFilter(
            admin,
            IntentFilter(ACTION_CLONE).apply { addCategory(Intent.CATEGORY_DEFAULT) },
            DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED
        )
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)

        // Work copy me MultiLock khud launcher ya app lock na bane.
        val pm = context.packageManager
        fun set(cls: Class<*>, state: Int) = pm.setComponentEnabledSetting(
            ComponentName(context, cls), state, PackageManager.DONT_KILL_APP
        )
        set(CloneActivity::class.java, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        set(MainActivity::class.java, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        set(AppLockService::class.java, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        set(BootReceiver::class.java, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)

        dpm.setProfileEnabled(admin)
    }
}

/** false: is phone par abhi Work Profile nahi ban sakta. */
fun startWorkSetup(context: Context): Boolean {
    val dpm = context.getSystemService(DevicePolicyManager::class.java)
    val action = DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE
    if (!dpm.isProvisioningAllowed(action)) return false
    RelockGuard.suppress = true
    context.startActivity(
        Intent(action).putExtra(
            DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
            ComponentName(context, WorkAdminReceiver::class.java)
        )
    )
    return true
}

// FEATURE: Remove System Work Profile (Direct Programmatic Wipe & Removal)
fun removeSystemWorkProfile(context: Context) {
    RelockGuard.suppress = true
    val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
    val admin = ComponentName(context, WorkAdminReceiver::class.java)

    // Programmatic 1-click wipe if Profile Owner / Admin active
    if (dpm != null) {
        try {
            if (dpm.isProfileOwnerApp(context.packageName) || dpm.isAdminActive(admin)) {
                dpm.wipeData(0)
                Toast.makeText(context, "System Work Profile removed!", Toast.LENGTH_SHORT).show()
                return
            }
        } catch (e: Exception) {
            // Fallthrough to direct work profile settings page
        }
    }

    // Direct launch into Android Work Profile removal settings page
    val workIntents = listOf(
        Intent("android.settings.WORK_PROFILE_SETTINGS"),
        Intent("android.settings.MANAGED_PROFILE_SETTINGS"),
        Intent(android.provider.Settings.ACTION_SYNC_SETTINGS),
        Intent("android.settings.USER_SETTINGS")
    )

    for (intent in workIntents) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        } catch (e: Exception) {
            // Try next direct work profile intent
        }
    }

    Toast.makeText(context, "Open Settings -> Security -> Remove Work Profile", Toast.LENGTH_LONG).show()
}

private fun cloneIntent() = Intent(ACTION_CLONE).addCategory(Intent.CATEGORY_DEFAULT)

/** MultiLock ka banaya Work Profile taiyaar hai ya nahi. */
fun isWorkReady(context: Context): Boolean =
    context.packageManager.resolveActivity(cloneIntent(), PackageManager.MATCH_DEFAULT_ONLY) != null

fun addToProfile1(context: Context, packageName: String) {
    try {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        val system = info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
        val apks = arrayListOf(info.sourceDir).apply { info.splitSourceDirs?.let { addAll(it) } }
        RelockGuard.suppress = true
        context.startActivity(
            cloneIntent()
                .putExtra("package", packageName)
                .putExtra("system", system)
                .putStringArrayListExtra("apks", apks)
        )
    } catch (e: Exception) {
        Toast.makeText(context, "Couldn't add this app", Toast.LENGTH_SHORT).show()
    }
}

/** Sirf Work Profile me chalti hai: wahan app ki nayi, khaali copy install karti hai. */
class CloneActivity : Activity() {
    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.let { startActivity(it) }
            } else {
                done(status == PackageInstaller.STATUS_SUCCESS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(
            this, statusReceiver, IntentFilter(ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        if (savedInstanceState != null) return

        val dpm = getSystemService(DevicePolicyManager::class.java)
        val pkg = intent.getStringExtra("package")
        if (pkg == null || !dpm.isProfileOwnerApp(packageName)) return done(false)

        if (intent.getBooleanExtra("system", false)) {
            val admin = ComponentName(this, WorkAdminReceiver::class.java)
            done(runCatching { dpm.enableSystemApp(admin, pkg) }.isSuccess)
            return
        }

        // Sirf phone par pehle se installed apps ki files.
        val apks = intent.getStringArrayListExtra("apks").orEmpty().map { File(it) }
        if (apks.isEmpty() || apks.any { !it.canonicalPath.startsWith("/data/app/") }) return done(false)

        thread {
            try {
                install(pkg, apks)
            } catch (e: Exception) {
                runOnUiThread { done(false) }
            }
        }
    }

    private fun install(pkg: String, apks: List<File>) {
        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(pkg)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apks.forEach { apk ->
                session.openWrite(apk.name, 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val callback = PendingIntent.getBroadcast(
                this, id, Intent(ACTION_STATUS).setPackage(packageName), flags
            )
            session.commit(callback.intentSender)
        }
    }

    private fun done(ok: Boolean) {
        val text = if (ok) "Added to Profile 1" else "Couldn't add this app"
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onDestroy() {
        unregisterReceiver(statusReceiver)
        super.onDestroy()
    }
}

/** Profile 1 (Work Profile) ke apps ki list read karta hai. */
fun loadWorkApps(context: Context): List<AppEntry> {
    val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps ?: return emptyList()
    val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager ?: return emptyList()
    val myUser = Process.myUserHandle()

    val workUsers = userManager.userProfiles.filter { it != myUser }
    if (workUsers.isEmpty()) return emptyList()

    val result = mutableListOf<AppEntry>()
    for (user in workUsers) {
        val activities = launcherApps.getActivityList(null, user)
        for (info in activities) {
            if (info.applicationInfo.packageName == context.packageName) continue
            val label = info.label?.toString() ?: info.applicationInfo.packageName
            val iconDrawable = info.getBadgedIcon(0) ?: info.getIcon(0)
            val iconBitmap = iconDrawable.toBitmap(128, 128).asImageBitmap()
            result.add(
                AppEntry(
                    label = label,
                    packageName = info.applicationInfo.packageName,
                    icon = iconBitmap,
                    component = info.componentName,
                    user = user
                )
            )
        }
    }
    return result.sortedBy { it.label.lowercase() }
}

/** Profile 1 (Work Profile) ke app ko launch karta hai. */
fun openWorkApp(context: Context, app: AppEntry) {
    if (app.component != null && app.user != null) {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        if (launcherApps != null) {
            try {
                launcherApps.startMainActivity(app.component, app.user, null, null)
                return
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
    context.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
        context.startActivity(it)
    }
}