package com.lucky.multilock

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppInfoItem(
    val name: String,
    val packageName: String,
    val iconBitmap: ImageBitmap?,
    val isLocked: Boolean
)

object AppLockManager {

    private fun Drawable.toBitmapImage(): ImageBitmap {
        val bitmap = if (intrinsicWidth > 0 && intrinsicHeight > 0) {
            Bitmap.createBitmap(intrinsicWidth, intrinsicHeight, Bitmap.Config.ARGB_8888)
        } else {
            Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        }
        val canvas = android.graphics.Canvas(bitmap)
        setBounds(0, 0, canvas.width, canvas.height)
        draw(canvas)
        return bitmap.asImageBitmap()
    }

    suspend fun loadInstalledApps(context: Context): List<AppInfoItem> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val lockedSet = AppLockService.getLockedPackages(context)
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = pm.queryIntentActivities(mainIntent, 0)

            val items = resolveInfos.mapNotNull { resolveInfo ->
                val pkgName = resolveInfo.activityInfo.packageName
                if (pkgName == context.packageName) return@mapNotNull null
                val name = resolveInfo.loadLabel(pm).toString()
                val iconDrawable = try {
                    resolveInfo.loadIcon(pm)
                } catch (e: Exception) {
                    null
                }
                val iconBitmap = try {
                    iconDrawable?.toBitmapImage()
                } catch (e: Exception) {
                    null
                }

                AppInfoItem(
                    name = name,
                    packageName = pkgName,
                    iconBitmap = iconBitmap,
                    isLocked = lockedSet.contains(pkgName)
                )
            }.distinctBy { it.packageName }
                .sortedBy { it.name.lowercase() }

            items
        }

    suspend fun getLockedPackages(context: Context): Set<String> =
        AppLockService.getLockedPackages(context)

    suspend fun setPackageLocked(
        context: Context,
        packageName: String,
        locked: Boolean
    ) = AppLockService.setPackageLocked(context, packageName, locked)

    fun hasUsageStatsPermission(context: Context): Boolean =
        AppLockService.hasUsageStatsPermission(context)

    fun hasOverlayPermission(context: Context): Boolean =
        AppLockService.hasOverlayPermission(context)

    fun startService(context: Context) =
        AppLockService.startService(context)

    fun stopService(context: Context) =
        AppLockService.stopService(context)

    fun unlockPackageSession(context: Context, packageName: String) =
        AppLockService.unlockPackageSession(context, packageName)
}
