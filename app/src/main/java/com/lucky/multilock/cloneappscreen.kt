package com.lucky.multilock

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Main profile: ek button se setup, phir har app par "Add". */
@Composable
fun CloneAppsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(isWorkReady(context)) }
    var added by remember { mutableStateOf(emptySet<String>()) }
    var reload by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reload++ }
    LaunchedEffect(reload) {
        ready = isWorkReady(context)
        added = withContext(Dispatchers.IO) {
            loadWorkApps(context).map { it.packageName }.toSet()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Profile 1 apps", color = Color.White, fontSize = 20.sp)
        Spacer(Modifier.height(8.dp))

        if (!ready) {
            Text(
                "One-time setup. Apps you add start empty, without your data.",
                color = Color.LightGray
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                if (!startWorkSetup(context)) {
                    Toast.makeText(
                        context,
                        "Can't set up: this phone already has a work profile or doesn't support it",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }) { Text("Set up Profile 1") }
        } else {
            LazyColumn {
                items(AppCache.apps.distinctBy { it.packageName }, key = { it.packageName }) { app ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(app.icon, app.label, Modifier.size(40.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(app.label, color = Color.White, modifier = Modifier.weight(1f))
                        if (app.packageName in added) {
                            Text("Added", color = Color.LightGray)
                        } else {
                            Button(onClick = { addToProfile1(context, app.packageName) }) { Text("Add") }
                        }
                    }
                }
            }
        }
    }
}