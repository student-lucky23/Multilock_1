package com.lucky.multilock

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onChooseProfileApps: () -> Unit = {},
    onOpenAppLock: () -> Unit = {},
    onOpenIntruders: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val securityManager = remember { SecurityManager(context) }
    val prefs = remember {
        context.getSharedPreferences("multilock_ui_settings", Context.MODE_PRIVATE)
    }

    val devicePolicyManager = remember {
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    }
    val adminComponent = remember {
        ComponentName(context, DeviceAdminReceiverImpl::class.java)
    }

    var isBiometricEnabled by remember {
        mutableStateOf(prefs.getBoolean("biometric_enabled", true))
    }
    var isImmediateLock by remember {
        mutableStateOf(prefs.getBoolean("lock_on_leave", false))
    }
    var isUninstallProtected by remember {
        mutableStateOf(devicePolicyManager.isAdminActive(adminComponent))
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isUninstallProtected = devicePolicyManager.isAdminActive(adminComponent)
        if (result.resultCode == Activity.RESULT_OK && isUninstallProtected) {
            Toast.makeText(context, "Uninstall Protection Active!", Toast.LENGTH_SHORT).show()
        }
    }

    var showChangePinDialog by remember { mutableStateOf(false) }
    var oldPinInput by remember { mutableStateOf("") }
    var newPinInput by remember { mutableStateOf("") }
    var isUpdatingPin by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101820))
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onBack) {
                Text("← Back", color = Color(0xFF00D9FF), fontSize = 16.sp)
            }
            Text(
                text = "Security Settings",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.width(60.dp))
        }

        // Option 1: Biometric Toggle
        SettingSwitchCard(
            title = "Fingerprint Unlock",
            subtitle = "Allow biometric authentication on lock screen",
            checked = isBiometricEnabled,
            onCheckedChange = { enabled ->
                isBiometricEnabled = enabled
                prefs.edit().putBoolean("biometric_enabled", enabled).apply()
            }
        )

        // Add / Manage Multiple Fingerprints Card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    RelockGuard.suppress = true
                    try {
                        context.startActivity(Intent(Settings.ACTION_BIOMETRIC_ENROLL))
                    } catch (e: Exception) {
                        try {
                            context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                        } catch (ex: Exception) {
                            Toast.makeText(context, "Open Settings to manage fingerprints", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            color = Color(0xFF263746),
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier.padding(18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Add / Manage Fingerprints",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Register multiple fingerprints (Thumb, Index finger) in System Settings",
                        color = Color.LightGray,
                        fontSize = 13.sp
                    )
                }
                Text("Manage ›", color = Color(0xFF00D9FF), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }

        // FEATURE: Dual Network Speed Boost (Wi-Fi + Mobile Data Acceleration Toggle)
        var isDualSpeedBoost by remember { mutableStateOf(DualNetworkSpeedManager.isBoostActive(context)) }
        var dualSpeedMsg by remember { mutableStateOf("Combine Mobile Data + Wi-Fi for faster downloads & uploads") }

        SettingSwitchCard(
            title = "⚡ Dual Network Speed Boost",
            subtitle = dualSpeedMsg,
            checked = isDualSpeedBoost,
            onCheckedChange = { enabled ->
                isDualSpeedBoost = enabled
                if (enabled) {
                    DualNetworkSpeedManager.enableDualNetworkBoost(context) { active, msg ->
                        isDualSpeedBoost = active
                        dualSpeedMsg = msg
                    }
                } else {
                    DualNetworkSpeedManager.disableDualNetworkBoost(context) { active, msg ->
                        isDualSpeedBoost = active
                        dualSpeedMsg = msg
                    }
                }
            }
        )

        // Option 2: Immediate Auto-Lock
        SettingSwitchCard(
            title = "Lock When Leaving",
            subtitle = "Also lock when you open another app. Screen off always locks.",
            checked = isImmediateLock,
            onCheckedChange = { enabled ->
                isImmediateLock = enabled
                prefs.edit().putBoolean("lock_on_leave", enabled).apply()
            }
        )
        // Panic: phone 3 baar hilao to turant lock
        var isPanicShake by remember { mutableStateOf(prefs.getBoolean("panic_shake", true)) }
        SettingSwitchCard(
            title = "Shake to Lock",
            subtitle = "Shake the phone 3 times to lock instantly (works while MultiLock is open)",
            checked = isPanicShake,
            onCheckedChange = { enabled ->
                isPanicShake = enabled
                prefs.edit().putBoolean("panic_shake", enabled).apply()
            }
        )
        // REQUIREMENT 2: App Icon Size Customization Setting Card
        var currentIconSize by remember { mutableStateOf(IconSizePreferenceManager.getIconSize(context)) }

        Surface(
            color = Color(0xFF1E2A38),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("App Icon Size", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Customize icon size for launcher app grid", color = Color.LightGray, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (size in AppIconSize.entries) {
                        val isSelected = size == currentIconSize
                        Surface(
                            onClick = {
                                currentIconSize = size
                                IconSizePreferenceManager.setIconSize(context, size)
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) Color(0xFF00D9FF) else Color(0xFF263746),
                            contentColor = if (isSelected) Color.Black else Color.White,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = size.name,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 8.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        // Option 3: Uninstall Protection (Device Admin)
        SettingSwitchCard(
            title = "Uninstall Protection",
            subtitle = "Prevent unauthorized uninstallation of MultiLock",
            checked = isUninstallProtected,
            onCheckedChange = { enabled ->
                if (enabled) {
                    val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                        putExtra(
                            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "Enable Device Admin to prevent anyone from uninstalling MultiLock without your PIN."
                        )
                    }
                    RelockGuard.suppress = true
                    deviceAdminLauncher.launch(intent)
                } else {
                    devicePolicyManager.removeActiveAdmin(adminComponent)
                    isUninstallProtected = false
                    Toast.makeText(context, "Uninstall Protection Disabled", Toast.LENGTH_SHORT).show()
                }
            }
        )
        // App Lock aur Intruder logs
        Surface(
            color = Color(0xFF1E2A38),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("App Lock", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("Lock other apps with your PIN", color = Color.LightGray, fontSize = 12.sp)
                    }
                    Button(
                        onClick = onOpenAppLock,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF263746),
                            contentColor = Color(0xFF00D9FF)
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("Open") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Intruder Logs", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("Photos taken after wrong PINs", color = Color.LightGray, fontSize = 12.sp)
                    }
                    Button(
                        onClick = onOpenIntruders,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF263746),
                            contentColor = Color(0xFF00D9FF)
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("Open") }
                }
            }
        }
        // Profile 1: PIN aur apps
        Profile1SettingsSection(onChooseApps = onChooseProfileApps)

        // Profile 2 setup card
        ProfileCardSection(
            title = "Profile 2",
            subtitle = "Set up PIN for secondary private workspace",
            profileId = SecurityManager.PROFILE_2,
            context = context,
            securityManager = securityManager
        )

        // Profile 3 setup card
        ProfileCardSection(
            title = "Profile 3",
            subtitle = "Set up PIN for tertiary private workspace",
            profileId = SecurityManager.PROFILE_3,
            context = context,
            securityManager = securityManager
        )

        // Decoy / Fake Profile setup card
        ProfileCardSection(
            title = "Decoy / Fake Profile",
            subtitle = "Entering this PIN opens a harmless dummy profile",
            profileId = SecurityManager.PROFILE_DECOY,
            context = context,
            securityManager = securityManager
        )

        // FEATURE: Secret Security Question Setup (With 2-step Answer Confirmation)
        var showSecurityQuestionSetupDialog by remember { mutableStateOf(false) }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    showSecurityQuestionSetupDialog = true
                },
            color = Color(0xFF263746),
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier.padding(18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Secret Security Question",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Set custom question & 2-step confirmed answer for recovery",
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                }
                Text("Set Question ›", color = Color(0xFF00D9FF), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (showSecurityQuestionSetupDialog) {
            var customQuestion by remember { mutableStateOf("") }
            var secretAnswer1 by remember { mutableStateOf("") }
            var secretAnswer2 by remember { mutableStateOf("") }

            AlertDialog(
                onDismissRequest = { showSecurityQuestionSetupDialog = false },
                title = { Text("Set Secret Security Question", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Enter your custom question and confirm your answer twice:", color = Color.LightGray, fontSize = 12.sp)
                        OutlinedTextField(
                            value = customQuestion,
                            onValueChange = { customQuestion = it },
                            label = { Text("Custom Security Question") },
                            placeholder = { Text("e.g. What is your favorite city?") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = secretAnswer1,
                            onValueChange = { secretAnswer1 = it },
                            label = { Text("Secret Answer (Step 1)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = secretAnswer2,
                            onValueChange = { secretAnswer2 = it },
                            label = { Text("Confirm Secret Answer (Step 2)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = customQuestion.isNotBlank() && secretAnswer1.isNotBlank() && secretAnswer2.isNotBlank(),
                        onClick = {
                            if (secretAnswer1.trim() != secretAnswer2.trim()) {
                                Toast.makeText(context, "Secret answers do not match! Please re-enter.", Toast.LENGTH_SHORT).show()
                            } else {
                                scope.launch {
                                    securityManager.saveSecurityQuestion(customQuestion.trim(), secretAnswer1.trim())
                                    Toast.makeText(context, "Secret Security Question & Answer saved!", Toast.LENGTH_SHORT).show()
                                    showSecurityQuestionSetupDialog = false
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D9FF), contentColor = Color.Black)
                    ) {
                        Text("Save Question", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSecurityQuestionSetupDialog = false }) {
                        Text("Cancel", color = Color.Gray)
                    }
                },
                containerColor = Color(0xFF1E2A38)
            )
        }

        var showWorkTabDialog by remember { mutableStateOf(false) }

        // FEATURE: Remove System Work Profile Card (Shows 2 Easy Methods Instruction Dialog)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    showWorkTabDialog = true
                },
            color = Color(0xFF263746),
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier.padding(18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Remove System Work Profile Tab",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Instructions & 2 easy methods to remove Personal/Work tab",
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                }
                Text("Instructions ›", color = Color(0xFF00D9FF), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (showWorkTabDialog) {
            AlertDialog(
                onDismissRequest = { showWorkTabDialog = false },
                title = {
                    Text("How to Remove Work Tab (Step-by-Step)", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Phone ke launcher se 'Personal / Work' tab permanently delete karne ke 2 aasan tarike:",
                            color = Color.LightGray,
                            fontSize = 12.sp
                        )

                        // Method 1: Passwords & Accounts / Security
                        Surface(
                            color = Color(0xFF101820),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("🔹 Method 1: Security / Accounts (Best)", color = Color(0xFF00D9FF), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("📍 Step 1 (Kahan jana hai): Phone ki Main Settings App kholiye.", color = Color.White, fontSize = 11.sp)
                                Text("📍 Step 2 (Kya click karna hai): 'Passwords & accounts' ya 'Security & Privacy' par tap karein.", color = Color.White, fontSize = 11.sp)
                                Text("📍 Step 3 (Kya remove karna hai): Niche 'Work Profile' section me 'Remove Work profile' button par tap karke confirm kar dein.", color = Color.White, fontSize = 11.sp)
                            }
                        }

                        // Method 2: System -> Multiple Users
                        Surface(
                            color = Color(0xFF101820),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("🔹 Method 2: Multiple Users", color = Color(0xFF00D9FF), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("📍 Step 1 (Kahan jana hai): Phone ki Main Settings App kholiye.", color = Color.White, fontSize = 11.sp)
                                Text("📍 Step 2 (Kya click karna hai): Niche 'System' -> 'Multiple Users' par tap karein.", color = Color.White, fontSize = 11.sp)
                                Text("📍 Step 3 (Kya remove karna hai): 'Work Profile' par tap karke Delete icon dabayein.", color = Color.White, fontSize = 11.sp)
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showWorkTabDialog = false
                            RelockGuard.suppress = true
                            try {
                                context.startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))
                            } catch (e: Exception) {
                                try {
                                    context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                                } catch (ex: Exception) {
                                    Toast.makeText(context, "Open Phone Settings", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D9FF), contentColor = Color.Black)
                    ) {
                        Text("Open Settings", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showWorkTabDialog = false }) {
                        Text("Close", color = Color.Gray)
                    }
                },
                containerColor = Color(0xFF1E2A38)
            )
        }
        Surface(
            color = Color(0xFF1E2A38),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Change Main PIN",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Update your 6-digit security PIN",
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                }
                Button(
                    onClick = {
                        oldPinInput = ""
                        newPinInput = ""
                        showChangePinDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF263746),
                        contentColor = Color(0xFF00D9FF)
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Change")
                }
            }
        }
    }

    if (showChangePinDialog) {
        AlertDialog(
            onDismissRequest = { if (!isUpdatingPin) showChangePinDialog = false },
            containerColor = Color(0xFF1E2A38),
            titleContentColor = Color.White,
            title = { Text("Change Main PIN", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = oldPinInput,
                        onValueChange = { if (it.length <= 6 && it.all { char -> char.isDigit() }) oldPinInput = it },
                        label = { Text("Current 6-Digit PIN", color = Color.LightGray) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF00D9FF),
                            unfocusedBorderColor = Color.Gray,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                    OutlinedTextField(
                        value = newPinInput,
                        onValueChange = { if (it.length <= 6 && it.all { char -> char.isDigit() }) newPinInput = it },
                        label = { Text("New 6-Digit PIN", color = Color.LightGray) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF00D9FF),
                            unfocusedBorderColor = Color.Gray,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !isUpdatingPin && oldPinInput.length == 6 && newPinInput.length == 6,
                    onClick = {
                        isUpdatingPin = true
                        scope.launch {
                            val isValidOld = securityManager.verifyMainPin(oldPinInput)
                            if (isValidOld) {
                                if (securityManager.saveMainPin(newPinInput)) {
                                    Toast.makeText(context, "PIN updated successfully!", Toast.LENGTH_SHORT).show()
                                    showChangePinDialog = false
                                } else {
                                    Toast.makeText(context, "Main PIN must differ from Profile 1 PIN", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                Toast.makeText(context, "Current PIN is incorrect", Toast.LENGTH_SHORT).show()
                            }
                            isUpdatingPin = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF00D9FF),
                        contentColor = Color.Black
                    )
                ) {
                    Text(if (isUpdatingPin) "Updating..." else "Update", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isUpdatingPin,
                    onClick = { showChangePinDialog = false }
                ) {
                    Text("Cancel", color = Color.Gray)
                }
            }
        )
    }
}

@Composable
private fun SettingSwitchCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        color = Color(0xFF1E2A38),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    color = Color.LightGray,
                    fontSize = 12.sp
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.Black,
                    checkedTrackColor = Color(0xFF00D9FF),
                    uncheckedThumbColor = Color.LightGray,
                    uncheckedTrackColor = Color(0xFF263746)
                )
            )
        }
    }
}