package com.lucky.multilock

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch



@Composable
fun LockScreen(
    onPinEnter: (String) -> Unit = {},
    onProfileUnlocked: (String) -> Unit = {},
    onFingerprintClick: () -> Unit = {},
    fingerprintVerified: Boolean = false,
    onFingerprintVerifiedConsumed: () -> Unit = {},
    showFingerprint: Boolean = true
) {
    val context = LocalContext.current
    val securityManager = remember { SecurityManager(context) }
    val scope = rememberCoroutineScope()

    var isInitializing by remember { mutableStateOf(true) }
    var isProcessing by remember { mutableStateOf(false) }
    var lockoutSecondsLeft by remember { mutableLongStateOf(0L) }
    var mode by remember { mutableStateOf(LockScreenMode.UNLOCK) }

    var pin by remember { mutableStateOf("") }
    var pendingMainPin by remember { mutableStateOf("") }
    var pendingRecoveryPin by remember { mutableStateOf("") }
    var pendingNewMainPin by remember { mutableStateOf("") }

    var showForgotPinDialog by remember { mutableStateOf(false) }
    var showRecoveryKeyInputDialog by remember { mutableStateOf(false) }
    var showRecoveryKeyDisplayDialog by remember { mutableStateOf(false) }
    var showSecurityQuestionInputDialog by remember { mutableStateOf(false) }
    var securityQuestionText by remember { mutableStateOf("") }
    var enteredSecurityAnswer by remember { mutableStateOf("") }
    var generatedRecoveryKey by remember { mutableStateOf("") }
    var enteredRecoveryKeyInput by remember { mutableStateOf("") }

    // Screen band hone par adhoora PIN ya adhoora reset wapas shuru se.

    LaunchedEffect(Unit) {
        PanicBus.events.collect {
            pin = ""
            showForgotPinDialog = false
            showRecoveryKeyInputDialog = false
            enteredRecoveryKeyInput = ""
            if (mode == LockScreenMode.ENTER_RECOVERY_PIN ||
                mode == LockScreenMode.RESET_MAIN ||
                mode == LockScreenMode.CONFIRM_RESET_MAIN
            ) {
                pendingNewMainPin = ""
                mode = LockScreenMode.UNLOCK
            }
        }
    }

    LaunchedEffect(Unit) {
        val setupDone = securityManager.isSetupComplete()
        mode = if (setupDone) LockScreenMode.UNLOCK else LockScreenMode.SETUP_MAIN
        lockoutSecondsLeft = securityManager.getRemainingLockoutTimeSeconds()
        isInitializing = false
    }

    LaunchedEffect(lockoutSecondsLeft) {
        if (lockoutSecondsLeft > 0L) {
            delay(1000L)
            lockoutSecondsLeft = securityManager.getRemainingLockoutTimeSeconds()
        }
    }

    LaunchedEffect(fingerprintVerified) {
        if (fingerprintVerified) {
            if (mode == LockScreenMode.UNLOCK) {
                onPinEnter("FINGERPRINT")
            }
            onFingerprintVerifiedConsumed()
        }
    }

    if (isInitializing) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF101820)),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Color(0xFF00D9FF))
        }
        return
    }

    val isInputLocked = isProcessing || (mode == LockScreenMode.UNLOCK && lockoutSecondsLeft > 0L)

    fun submitPin() {
        if (isInputLocked) return
        if (pin.length != 6) {
            Toast.makeText(context, "Enter 6 digit PIN", Toast.LENGTH_SHORT).show()
            return
        }

        when (mode) {
            LockScreenMode.SETUP_MAIN -> {
                pendingMainPin = pin
                pin = ""
                mode = LockScreenMode.CONFIRM_MAIN
            }

            LockScreenMode.CONFIRM_MAIN -> {
                if (pin == pendingMainPin) {
                    pin = ""
                    mode = LockScreenMode.SETUP_RECOVERY
                    Toast.makeText(context, "Main PIN confirmed. Set recovery PIN.", Toast.LENGTH_SHORT).show()
                } else {
                    pin = ""
                    pendingMainPin = ""
                    mode = LockScreenMode.SETUP_MAIN
                    Toast.makeText(context, "PIN does not match. Try again.", Toast.LENGTH_SHORT).show()
                }
            }

            LockScreenMode.SETUP_RECOVERY -> {
                pendingRecoveryPin = pin
                pin = ""
                mode = LockScreenMode.CONFIRM_RECOVERY
            }

            LockScreenMode.CONFIRM_RECOVERY -> {
                if (pin == pendingRecoveryPin) {
                    val mainPinToSave = pendingMainPin
                    val recoveryPinToSave = pin
                    isProcessing = true
                    scope.launch {
                        securityManager.saveMainPin(mainPinToSave)
                        securityManager.saveRecoveryPin(recoveryPinToSave)
                        generatedRecoveryKey = securityManager.generateAndSaveRecoveryKey()

                        pin = ""
                        pendingMainPin = ""
                        pendingRecoveryPin = ""
                        isProcessing = false
                        showRecoveryKeyDisplayDialog = true
                    }
                } else {
                    pin = ""
                    pendingRecoveryPin = ""
                    mode = LockScreenMode.SETUP_RECOVERY
                    Toast.makeText(context, "Recovery PIN does not match. Try again.", Toast.LENGTH_SHORT).show()
                }
            }

            LockScreenMode.UNLOCK -> {
                val enteredPin = pin
                pin = ""
                isProcessing = true
                scope.launch {
                    val unlockedProfile = securityManager.verifyAnyPin(enteredPin)
                    lockoutSecondsLeft = securityManager.getRemainingLockoutTimeSeconds()
                    isProcessing = false
                    if (unlockedProfile != null) {
                        onProfileUnlocked(unlockedProfile)
                        onPinEnter(enteredPin)
                    } else {
                        // FEATURE 4: AI Intruder Radar & GPS Location Logger
                        IntruderCameraManager.captureIntruderSelfie(context)
                        IntruderRadarManager.recordIntruderAttempt(context, attempts = 1)
                        if (lockoutSecondsLeft > 0L) {
                            Toast.makeText(context, "Too many attempts! Locked for ${lockoutSecondsLeft}s", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Wrong PIN!", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }

            LockScreenMode.ENTER_RECOVERY_PIN -> {
                val enteredPin = pin
                pin = ""
                isProcessing = true
                scope.launch {
                    val isValid = securityManager.verifyRecoveryPin(enteredPin)
                    isProcessing = false
                    if (isValid) {
                        Toast.makeText(context, "Recovery PIN Verified!", Toast.LENGTH_SHORT).show()
                        mode = LockScreenMode.RESET_MAIN
                    } else {
                        Toast.makeText(context, "Wrong Recovery PIN!", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            LockScreenMode.RESET_MAIN -> {
                pendingNewMainPin = pin
                pin = ""
                mode = LockScreenMode.CONFIRM_RESET_MAIN
            }

            LockScreenMode.CONFIRM_RESET_MAIN -> {
                if (pin == pendingNewMainPin) {
                    val newPinToSave = pin
                    isProcessing = true
                    scope.launch {
                        val saved = securityManager.saveMainPin(newPinToSave)
                        pin = ""
                        pendingNewMainPin = ""
                        isProcessing = false
                        val message = if (saved) "Main PIN reset successfully!"
                        else "This PIN can't be used. Choose another."
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        mode = if (saved) LockScreenMode.UNLOCK else LockScreenMode.RESET_MAIN
                    }
                } else {
                    Toast.makeText(context, "PIN does not match. Try again.", Toast.LENGTH_SHORT).show()
                    pin = ""
                    pendingNewMainPin = ""
                    mode = LockScreenMode.RESET_MAIN
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101820))
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {

        LockClock()
        Spacer(modifier = Modifier.height(16.dp))

        if (showFingerprint) Canvas(
            modifier = Modifier
                .size(72.dp)
                .clickable(enabled = !isProcessing) {
                    onFingerprintClick()
                }
        ) {
            val center = androidx.compose.ui.geometry.Offset(
                size.width / 2,
                size.height / 2
            )
            val cyan = Color(0xFF00D9FF)

            drawCircle(
                color = cyan.copy(alpha = 0.10f),
                radius = size.minDimension * 0.48f,
                center = center
            )

            drawCircle(
                color = cyan.copy(alpha = 0.20f),
                radius = size.minDimension * 0.43f,
                center = center,
                style = Stroke(width = 12.dp.toPx())
            )

            drawCircle(
                color = cyan,
                radius = size.minDimension * 0.38f,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            val arcs = listOf(
                Triple(-140f, 280f, 0.13f),
                Triple(-125f, 250f, 0.21f),
                Triple(-110f, 220f, 0.29f),
                Triple(-95f, 190f, 0.37f),
                Triple(-80f, 160f, 0.44f)
            )

            arcs.forEach { (start, sweep, radius) ->
                drawArc(
                    color = cyan,
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(
                        center.x - size.minDimension * radius,
                        center.y - size.minDimension * radius
                    ),
                    size = androidx.compose.ui.geometry.Size(
                        size.minDimension * radius * 2,
                        size.minDimension * radius * 2
                    ),
                    style = Stroke(
                        width = 2.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                )
            }
        }

        if (showFingerprint) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "TOUCH TO UNLOCK",
                color = Color(0xFF00D9FF),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

        Text(
            text = when (mode) {
                LockScreenMode.SETUP_MAIN -> "Set Your Main PIN"
                LockScreenMode.CONFIRM_MAIN -> "Confirm Your Main PIN"
                LockScreenMode.SETUP_RECOVERY -> "Set Recovery PIN"
                LockScreenMode.CONFIRM_RECOVERY -> "Confirm Recovery PIN"
                LockScreenMode.UNLOCK -> if (lockoutSecondsLeft > 0L) "Too Many Attempts" else "Enter PIN"
                LockScreenMode.ENTER_RECOVERY_PIN -> "Enter Recovery PIN"
                LockScreenMode.RESET_MAIN -> "Set New Main PIN"
                LockScreenMode.CONFIRM_RESET_MAIN -> "Confirm New Main PIN"
            },
            color = Color.White,
            fontSize = 25.sp,
            fontWeight = FontWeight.Bold
        )

        val helperText = when {
            mode == LockScreenMode.UNLOCK && lockoutSecondsLeft > 0L ->
                "Try again in $lockoutSecondsLeft seconds"
            mode == LockScreenMode.SETUP_MAIN -> "Enter a 6-digit main PIN"
            mode == LockScreenMode.CONFIRM_MAIN -> "Re-enter your 6-digit main PIN"
            mode == LockScreenMode.SETUP_RECOVERY -> "Enter a separate 6-digit recovery PIN"
            mode == LockScreenMode.CONFIRM_RECOVERY -> "Re-enter your recovery PIN"
            mode == LockScreenMode.ENTER_RECOVERY_PIN -> "Enter your 6-digit recovery PIN"
            mode == LockScreenMode.RESET_MAIN -> "Enter your new 6-digit main PIN"
            mode == LockScreenMode.CONFIRM_RESET_MAIN -> "Re-enter your new main PIN"
            else -> null
        }

        if (helperText != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = helperText,
                color = if (lockoutSecondsLeft > 0L) Color(0xFFFF6B6B) else Color.LightGray,
                fontSize = 14.sp,
                fontWeight = if (lockoutSecondsLeft > 0L) FontWeight.SemiBold else FontWeight.Normal
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        if (isProcessing) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = Color(0xFF00D9FF),
                strokeWidth = 2.5.dp
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                repeat(6) { index ->
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .background(
                                if (index < pin.length) Color(0xFF00D9FF)
                                else Color.Gray,
                                CircleShape
                            )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(25.dp))

        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("⌫", "0", "↵")
        )

        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                row.forEach { number ->
                    Box(
                        modifier = Modifier
                            .padding(6.dp)
                            .size(64.dp)
                            .background(
                                if (isInputLocked) Color(0xFF1A2530) else Color(0xFF263746),
                                RoundedCornerShape(20.dp)
                            )
                            .clickable(enabled = !isInputLocked) {
                                when (number) {
                                    "⌫" -> {
                                        if (pin.isNotEmpty()) {
                                            pin = pin.dropLast(1)
                                        }
                                    }

                                    "↵" -> submitPin()

                                    else -> {
                                        if (pin.length < 6) {
                                            pin += number
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = number,
                            color = if (isInputLocked) Color.Gray else Color.White,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (mode == LockScreenMode.UNLOCK) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Forgot PIN?",
                color = Color(0xFF00D9FF),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(enabled = !isProcessing) { showForgotPinDialog = true }
                    .padding(8.dp)
            )
        } else if (mode == LockScreenMode.ENTER_RECOVERY_PIN) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Back to Lock Screen",
                color = Color.Gray,
                fontSize = 14.sp,
                modifier = Modifier
                    .clickable(enabled = !isProcessing) {
                        pin = ""
                        mode = LockScreenMode.UNLOCK
                    }
                    .padding(8.dp)
            )
        }
    }

    if (showForgotPinDialog) {
        AlertDialog(
            onDismissRequest = { showForgotPinDialog = false },
            containerColor = Color(0xFF1E2A38),
            titleContentColor = Color.White,
            textContentColor = Color.LightGray,
            title = {
                Text(
                    text = "Account PIN Recovery",
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Choose a verification method to reset your main PIN:",
                        fontSize = 14.sp,
                        color = Color.LightGray
                    )

                    Button(
                        onClick = {
                            showForgotPinDialog = false
                            pin = ""
                            mode = LockScreenMode.ENTER_RECOVERY_PIN
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF263746),
                            contentColor = Color(0xFF00D9FF)
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("1. Recovery PIN", fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        onClick = {
                            showForgotPinDialog = false
                            enteredRecoveryKeyInput = ""
                            showRecoveryKeyInputDialog = true
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF263746),
                            contentColor = Color(0xFF00D9FF)
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("2. Recovery Key", fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        onClick = {
                            showForgotPinDialog = false
                            onFingerprintClick()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF263746),
                            contentColor = Color(0xFF00D9FF)
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("3. Biometric Fingerprint Reset", fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        onClick = {
                            showForgotPinDialog = false
                            scope.launch {
                                val question = securityManager.getSecurityQuestion() ?: "What is your secret hint?"
                                securityQuestionText = question
                                enteredSecurityAnswer = ""
                                showSecurityQuestionInputDialog = true
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF263746),
                            contentColor = Color(0xFF00D9FF)
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("4. Secret Security Question", fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showForgotPinDialog = false }) {
                    Text("Cancel", color = Color.Gray)
                }
            }
        )
    }

    if (showRecoveryKeyInputDialog) {
        AlertDialog(
            onDismissRequest = { if (!isProcessing) showRecoveryKeyInputDialog = false },
            containerColor = Color(0xFF1E2A38),
            titleContentColor = Color.White,
            title = {
                Text(
                    text = "Enter Recovery Key",
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Enter your 16-character recovery key (e.g. XXXX-XXXX-XXXX-XXXX):",
                        fontSize = 13.sp,
                        color = Color.LightGray
                    )

                    OutlinedTextField(
                        value = enteredRecoveryKeyInput,
                        onValueChange = { enteredRecoveryKeyInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !isProcessing,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF00D9FF),
                            unfocusedBorderColor = Color.Gray,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            cursorColor = Color(0xFF00D9FF)
                        ),
                        placeholder = {
                            Text("XXXX-XXXX-XXXX-XXXX", color = Color.Gray)
                        }
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !isProcessing,
                    onClick = {
                        val keyToVerify = enteredRecoveryKeyInput
                        isProcessing = true
                        scope.launch {
                            val isValid = securityManager.verifyRecoveryKey(keyToVerify)
                            isProcessing = false
                            if (isValid) {
                                Toast.makeText(context, "Recovery Key Verified!", Toast.LENGTH_SHORT).show()
                                showRecoveryKeyInputDialog = false
                                enteredRecoveryKeyInput = ""
                                pin = ""
                                mode = LockScreenMode.RESET_MAIN
                            } else {
                                Toast.makeText(context, "Invalid Recovery Key!", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF00D9FF),
                        contentColor = Color.Black
                    )
                ) {
                    Text(if (isProcessing) "Verifying..." else "Verify Key", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isProcessing,
                    onClick = { showRecoveryKeyInputDialog = false }
                ) {
                    Text("Cancel", color = Color.Gray)
                }
            }
        )
    }

    if (showSecurityQuestionInputDialog) {
        AlertDialog(
            onDismissRequest = { if (!isProcessing) showSecurityQuestionInputDialog = false },
            containerColor = Color(0xFF1E2A38),
            titleContentColor = Color.White,
            title = {
                Text(
                    text = "Secret Security Question",
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = securityQuestionText,
                        color = Color(0xFF00D9FF),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = enteredSecurityAnswer,
                        onValueChange = { enteredSecurityAnswer = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("Enter your secret answer", color = Color.Gray) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            cursorColor = Color(0xFF00D9FF)
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !isProcessing && enteredSecurityAnswer.isNotBlank(),
                    onClick = {
                        val answerToVerify = enteredSecurityAnswer
                        isProcessing = true
                        scope.launch {
                            val isValid = securityManager.verifySecurityAnswer(answerToVerify)
                            isProcessing = false
                            if (isValid) {
                                Toast.makeText(context, "Security Answer Verified!", Toast.LENGTH_SHORT).show()
                                showSecurityQuestionInputDialog = false
                                enteredSecurityAnswer = ""
                                pin = ""
                                mode = LockScreenMode.RESET_MAIN
                            } else {
                                Toast.makeText(context, "Incorrect Security Answer!", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF00D9FF),
                        contentColor = Color.Black
                    )
                ) {
                    Text(if (isProcessing) "Verifying..." else "Verify Answer", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isProcessing,
                    onClick = { showSecurityQuestionInputDialog = false }
                ) {
                    Text("Cancel", color = Color.Gray)
                }
            }
        )
    }

    if (showRecoveryKeyDisplayDialog) {
        AlertDialog(
            onDismissRequest = { },
            containerColor = Color(0xFF1E2A38),
            titleContentColor = Color.White,
            title = {
                Text(
                    text = "Save Your Recovery Key",
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "This key can be used to reset your PIN if forgotten. Please store it in a secure location.",
                        fontSize = 13.sp,
                        color = Color.LightGray,
                        textAlign = TextAlign.Center
                    )

                    Surface(
                        color = Color(0xFF101820),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        Text(
                            text = generatedRecoveryKey,
                            color = Color(0xFF00D9FF),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp,
                            modifier = Modifier.padding(16.dp)
                        )
                    }

                    Button(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = ClipData.newPlainText("Recovery Key", generatedRecoveryKey)
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, "Recovery Key copied to clipboard!", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF263746),
                            contentColor = Color(0xFF00D9FF)
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Copy to Clipboard")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRecoveryKeyDisplayDialog = false
                        mode = LockScreenMode.UNLOCK
                        Toast.makeText(context, "Setup completed successfully!", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF00D9FF),
                        contentColor = Color.Black
                    )
                ) {
                    Text("I Have Saved My Key", fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

/** Lock screen ki ghadi aur tareekh. */
@Composable
fun LockClock(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(java.util.Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = java.util.Date()
            delay(1000L)
        }
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = android.text.format.DateFormat.getTimeFormat(context).format(now),
            color = Color.White,
            fontSize = 52.sp,
            fontWeight = FontWeight.Light
        )
        Text(
            text = java.text.SimpleDateFormat("EEEE, d MMMM", java.util.Locale.getDefault()).format(now),
            color = Color.LightGray,
            fontSize = 15.sp
        )
    }
}