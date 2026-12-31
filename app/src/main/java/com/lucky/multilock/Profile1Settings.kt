package com.lucky.multilock

import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CardColor = Color(0xFF1E2A38)
private val Accent = Color(0xFF00D9FF)

private fun Context.findFragmentActivity(): FragmentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is FragmentActivity) return c
        c = c.baseContext
    }
    return null
}

private fun scanFingerprint(activity: FragmentActivity, onSuccess: () -> Unit) {
    RelockGuard.suppress = true
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }

            override fun onAuthenticationFailed() {
                Toast.makeText(activity, "Fingerprint not matched", Toast.LENGTH_SHORT).show()
            }
        }
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Verify fingerprint")
        .setSubtitle("Needed to set or change the Profile 1 PIN")
        .setNegativeButtonText("Cancel")
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .build()
    prompt.authenticate(info)
}

/** Settings screen ke andar "Profile 1" ka card. */
@Composable
fun Profile1SettingsSection(onChooseApps: () -> Unit) {
    val context = LocalContext.current
    val securityManager = remember { SecurityManager(context) }
    var hasPin by remember { mutableStateOf(false) }
    var showPinFlow by remember { mutableStateOf(false) }

    LaunchedEffect(showPinFlow) {
        hasPin = securityManager.hasProfilePin(SecurityManager.PROFILE_1)
    }

    Surface(
        color = CardColor,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Profile 1", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (hasPin) "Change Profile 1 PIN" else "Set Profile 1 PIN",
                        color = Color.White,
                        fontSize = 14.sp
                    )
                    Text(
                        "Needs your fingerprint and Main PIN",
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                }
                Button(
                    onClick = { showPinFlow = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF263746),
                        contentColor = Accent
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) { Text(if (hasPin) "Change" else "Set") }
            }

            Button(
                onClick = onChooseApps,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF263746),
                    contentColor = Accent
                ),
                shape = RoundedCornerShape(10.dp)
            ) { Text("Add apps to Profile 1") }
        }
    }

    if (showPinFlow) {
        Profile1PinDialog(onDismiss = { showPinFlow = false })
    }
}

@Composable
private fun pinFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Accent,
    unfocusedBorderColor = Color.Gray,
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White
)

/**
 * Step 1: fingerprint + Main PIN dono se pehchaan.
 * Step 2: naya Profile 1 PIN, do baar likhkar confirm.
 */
@Composable
private fun Profile1PinDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val activity = remember { context.findFragmentActivity() }
    val scope = rememberCoroutineScope()
    val securityManager = remember { SecurityManager(context) }

    val fingerprintAvailable = remember {
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS
    }

    var step by remember { mutableIntStateOf(0) }
    var fingerprintOk by remember { mutableStateOf(!fingerprintAvailable) }
    var mainPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var showPins by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val mask = if (showPins) VisualTransformation.None else PasswordVisualTransformation()
    val numberKeyboard = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = CardColor,
        titleContentColor = Color.White,
        title = {
            Text(
                if (step == 0) "Verify it's you" else "New Profile 1 PIN",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (step == 0) {
                    Text("Step 1 of 2", color = Color.LightGray, fontSize = 12.sp)
                    if (fingerprintAvailable) {
                        OutlinedButton(
                            onClick = {
                                if (!fingerprintOk && activity != null) {
                                    scanFingerprint(activity) { fingerprintOk = true }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (fingerprintOk) "✓ Fingerprint verified" else "Scan fingerprint",
                                color = Accent
                            )
                        }
                    } else {
                        Text(
                            "No fingerprint is set up on this phone, so only your Main PIN is needed.",
                            color = Color.LightGray,
                            fontSize = 12.sp
                        )
                    }
                    OutlinedTextField(
                        value = mainPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) mainPin = it },
                        label = { Text("Main PIN", color = Color.Gray) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = numberKeyboard,
                        colors = pinFieldColors()
                    )
                } else {
                    Text("Step 2 of 2", color = Color.LightGray, fontSize = 12.sp)
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPin = it },
                        label = { Text("New 6-digit PIN", color = Color.Gray) },
                        singleLine = true,
                        visualTransformation = mask,
                        keyboardOptions = numberKeyboard,
                        colors = pinFieldColors()
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) confirmPin = it },
                        label = { Text("Confirm PIN", color = Color.Gray) },
                        singleLine = true,
                        visualTransformation = mask,
                        keyboardOptions = numberKeyboard,
                        colors = pinFieldColors()
                    )
                    TextButton(onClick = { showPins = !showPins }) {
                        Text(if (showPins) "Hide PINs" else "Show PINs", color = Accent)
                    }
                }
                error?.let { Text(it, color = Color(0xFFFF6B6B), fontSize = 12.sp) }
            }
        },
        confirmButton = {
            if (step == 0) {
                Button(
                    enabled = !busy && fingerprintOk && mainPin.length == 6,
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            val ok = securityManager.verifyMainPin(mainPin)
                            if (ok) {
                                step = 1
                            } else {
                                val wait = securityManager.getRemainingLockoutTimeSeconds()
                                error = if (wait > 0) {
                                    "Too many attempts. Try again in $wait seconds."
                                } else {
                                    "Main PIN is incorrect."
                                }
                            }
                            mainPin = ""
                            busy = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
                ) { Text("Continue", fontWeight = FontWeight.Bold) }
            } else {
                Button(
                    enabled = !busy && newPin.length == 6 && confirmPin.length == 6,
                    onClick = {
                        if (newPin != confirmPin) {
                            error = "The two PINs do not match."
                            return@Button
                        }
                        busy = true
                        error = null
                        scope.launch {
                            val saved = securityManager.saveProfilePin(SecurityManager.PROFILE_1, newPin)
                            busy = false
                            if (saved) {
                                Toast.makeText(context, "Profile 1 PIN saved", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            } else {
                                error = "Profile 1 PIN must be different from your Main PIN."
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
                ) { Text("Save PIN", fontWeight = FontWeight.Bold) }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel", color = Color.Gray) }
        }
    )
}

/** Apps chunne wali screen: checkbox lagao, Done dabao, apps Profile 1 me chale jaate hain. */
@Composable
fun AppPickerScreen(onFinish: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { profileAppsPrefs(context) }
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var selected by remember {
        mutableStateOf<Set<String>>(
            HashSet(prefs.getStringSet("profile1_apps", emptySet()) ?: emptySet())
        )
    }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val cameras = cameraPackages(context)
        apps = AppCache.refreshApps(context, force = false).filter { it.packageName !in cameras }
    }

    val filtered = apps.filter { it.label.contains(query, ignoreCase = true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onFinish) { Text("Cancel", color = Color.Gray) }
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Choose apps", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("${selected.size} selected", color = Color.LightGray, fontSize = 12.sp)
            }
            Button(
                onClick = {
                    prefs.edit().putStringSet("profile1_apps", selected).apply()
                    InternalProfileIsolationManager.setProfileApps(context, SecurityManager.PROFILE_1, selected)
                    AppCache.profile1Apps = selected
                    Toast.makeText(
                        context,
                        "${selected.size} apps added to Profile 1",
                        Toast.LENGTH_SHORT
                    ).show()
                    onFinish()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
            ) { Text("Done", fontWeight = FontWeight.Bold) }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search apps", color = Color.Gray) },
            singleLine = true,
            colors = pinFieldColors(),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        )

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(filtered, key = { it.packageName }) { app ->
                val checked = app.packageName in selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selected = if (checked) selected - app.packageName else selected + app.packageName
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        bitmap = app.icon,
                        contentDescription = app.label,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(app.label, color = Color.White, modifier = Modifier.weight(1f))
                    Checkbox(
                        checked = checked,
                        onCheckedChange = {
                            selected = if (checked) selected - app.packageName else selected + app.packageName
                        }
                    )
                }
            }
        }
    }
}