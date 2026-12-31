package com.lucky.multilock

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.lucky.multilock.ui.theme.MultilockTheme

class AppLockActivity : FragmentActivity() {

    private val fingerprintVerified = mutableStateOf(false)
    private lateinit var biometricPrompt: BiometricPrompt
    private lateinit var promptInfo: BiometricPrompt.PromptInfo

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val lockedPackageName = intent.getStringExtra(AppLockService.EXTRA_LOCKED_PACKAGE_NAME) ?: ""

        val executor = ContextCompat.getMainExecutor(this)
        biometricPrompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    fingerprintVerified.value = true
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    Toast.makeText(this@AppLockActivity, errString, Toast.LENGTH_SHORT).show()
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    Toast.makeText(this@AppLockActivity, "Fingerprint not matched", Toast.LENGTH_SHORT).show()
                }
            }
        )

        promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("MultiLock Authentication")
            .setSubtitle("Scan fingerprint to unlock app")
            .setNegativeButtonText("Cancel")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()

        setContent {
            MultilockTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    BackHandler {
                        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_HOME)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        startActivity(homeIntent)
                        finish()
                    }

                    LockScreen(
                        onPinEnter = {
                            if (lockedPackageName.isNotEmpty()) {
                                AppLockService.unlockPackageSession(this, lockedPackageName)
                            }
                            finish()
                        },
                        onFingerprintClick = {
                            val settingsPrefs = getSharedPreferences("multilock_ui_settings", MODE_PRIVATE)
                            val bioEnabled = settingsPrefs.getBoolean("biometric_enabled", true)
                            if (!bioEnabled) {
                                Toast.makeText(this, "Fingerprint unlock is disabled in Settings.", Toast.LENGTH_SHORT).show()
                                return@LockScreen
                            }
                            val biometricManager = BiometricManager.from(this)
                            if (biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS) {
                                biometricPrompt.authenticate(promptInfo)
                            } else {
                                Toast.makeText(this, "Fingerprint unavailable. Check phone settings.", Toast.LENGTH_LONG).show()
                            }
                        },
                        fingerprintVerified = fingerprintVerified.value,
                        onFingerprintVerifiedConsumed = {
                            fingerprintVerified.value = false
                            if (lockedPackageName.isNotEmpty()) {
                                AppLockService.unlockPackageSession(this, lockedPackageName)
                            }
                            finish()
                        }
                    )
                }
            }
        }
    }
}
