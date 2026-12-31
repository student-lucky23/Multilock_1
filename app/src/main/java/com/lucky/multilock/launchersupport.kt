package com.lucky.multilock

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** Home button dabne ki khabar LauncherRoot tak. */
object HomeBus {
    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val events: SharedFlow<Unit> = _events
    fun press() {
        _events.tryEmit(Unit)
    }
}

fun isDefaultHome(context: Context): Boolean {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val info = context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
    return info?.activityInfo?.packageName == context.packageName
}

/**
 * Screen band hote hi MultiLock ko saamne le aata hai, taaki phone kholne par wahi dikhe.
 * "Display over other apps" permission chahiye. Call ke dauraan kuch nahi karta.
 */
fun showHomeAfterScreenOff(context: Context) {
    val audio = context.getSystemService(AudioManager::class.java)
    if (audio.mode != AudioManager.MODE_NORMAL) return
    if (!isDefaultHome(context) || !Settings.canDrawOverlays(context)) return
    context.startActivity(
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

/** Main profile me tab tak dikhta hai jab tak launcher setup poora na ho. */
@Composable
fun HomeSetupCard() {
    val context = LocalContext.current
    var isHome by remember { mutableStateOf(isDefaultHome(context)) }
    var canOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    fun refresh() {
        isHome = isDefaultHome(context)
        canOverlay = Settings.canDrawOverlays(context)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }

    fun openSettings(intent: Intent) {
        RelockGuard.suppress = true
        context.startActivity(intent)
    }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        refresh()
        // System ne popup nahi dikhaya ya mana hua: settings khol do.
        if (result.resultCode != Activity.RESULT_OK && !isHome) {
            openSettings(Intent(Settings.ACTION_HOME_SETTINGS))
        }
    }

    if (isHome && canOverlay) return

    Surface(
        color = Color(0xFF1E2A38),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                if (!isHome) "Set MultiLock as your Home app"
                else "Allow “Display over other apps” so MultiLock shows after screen off",
                color = Color.White,
                fontSize = 13.sp
            )
            Button(
                onClick = {
                    if (isHome) {
                        openSettings(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        RelockGuard.suppress = true
                        val roles = context.getSystemService(RoleManager::class.java)
                        roleLauncher.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
                    } else {
                        openSettings(Intent(Settings.ACTION_HOME_SETTINGS))
                    }
                }
            ) { Text(if (!isHome) "Set as Home" else "Allow") }
        }
    }
}