package com.lucky.multilock

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class SecurityManager(context: Context) {

    private val appContext = context.applicationContext
    private val mutex = Mutex()

    private val prefs: SharedPreferences by lazy {
        createEncryptedPreferences()
    }

    companion object {
        private const val PREF_FILE = "secure_multilock_prefs"

        private const val PBKDF2_ITERATIONS = 10_000
        private const val KEY_LENGTH_BITS = 256
        private const val SALT_LENGTH = 16
        private const val HASH_LENGTH = 32

        private const val MAX_FAILED_ATTEMPTS = 5
        private const val LOCKOUT_DURATION_MS = 30_000L

        private const val KEY_MAIN_HASH = "main_pin_hash"
        private const val KEY_MAIN_SALT = "main_pin_salt"

        private const val KEY_RECOVERY_HASH = "recovery_pin_hash"
        private const val KEY_RECOVERY_SALT = "recovery_pin_salt"

        private const val KEY_RECOVERY_KEY_HASH = "recovery_key_hash"
        private const val KEY_RECOVERY_KEY_SALT = "recovery_key_salt"

        private const val KEY_SECURITY_QUESTION = "security_question"
        private const val KEY_SECURITY_ANSWER_HASH = "security_answer_hash"
        private const val KEY_SECURITY_ANSWER_SALT = "security_answer_salt"

        private const val KEY_LEGACY_HASH = "legacy_main_pin_hash"
        const val PROFILE_MAIN = "main"
        const val PROFILE_1 = "profile1"
        const val PROFILE_2 = "profile2"
        const val PROFILE_3 = "profile3"
        const val PROFILE_DECOY = "decoy"
        private val PROFILE_IDS = listOf(PROFILE_1, PROFILE_2, PROFILE_3, PROFILE_DECOY)
        private const val LEGACY_PREFS = "MultiLockPrefs"
        private const val LEGACY_PIN_HASH = "pin_hash"

        private const val KEY_MAIN_ATTEMPTS = "main_failed_attempts"
        private const val KEY_MAIN_LOCKOUT = "main_lockout_until"

        private const val KEY_RECOVERY_ATTEMPTS = "recovery_failed_attempts"
        private const val KEY_RECOVERY_LOCKOUT = "recovery_lockout_until"

        private const val KEY_KEY_ATTEMPTS = "key_failed_attempts"
        private const val KEY_KEY_LOCKOUT = "key_lockout_until"

        private const val RECOVERY_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        private val secureRandom = SecureRandom()
    }

    // --------------------------------------------------
    // ENCRYPTED STORAGE
    // --------------------------------------------------

    private fun createEncryptedPreferences(): SharedPreferences {
        try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            return EncryptedSharedPreferences.create(
                appContext,
                PREF_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            throw IllegalStateException(
                "Secure storage unavailable. Credentials were not saved.",
                e
            )
        }
    }

    private fun migrateLegacyPrefsIfNeeded() {
        val legacyPrefs = appContext.getSharedPreferences(
            LEGACY_PREFS,
            Context.MODE_PRIVATE
        )

        val oldHash = legacyPrefs.getString(LEGACY_PIN_HASH, null)

        if (
            oldHash != null &&
            !prefs.contains(KEY_MAIN_HASH) &&
            !prefs.contains(KEY_LEGACY_HASH)
        ) {
            prefs.edit()
                .putString(KEY_LEGACY_HASH, oldHash)
                .apply()
        }
    }

    // --------------------------------------------------
    // VALIDATION
    // --------------------------------------------------

    private fun isValidPin(pin: String): Boolean {
        return pin.matches(Regex("[0-9]{6}"))
    }

    // --------------------------------------------------
    // RANDOM SALT AND PBKDF2
    // --------------------------------------------------

    private fun generateSalt(): ByteArray {
        return ByteArray(SALT_LENGTH).also {
            secureRandom.nextBytes(it)
        }
    }

    private fun pbkdf2Hash(
        secret: String,
        salt: ByteArray
    ): ByteArray {
        val spec = PBEKeySpec(
            secret.toCharArray(),
            salt,
            PBKDF2_ITERATIONS,
            KEY_LENGTH_BITS
        )

        return try {
            SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec)
                .encoded
        } finally {
            spec.clearPassword()
        }
    }

    // --------------------------------------------------
    // HEX ENCODING
    // --------------------------------------------------

    private fun bytesToHex(bytes: ByteArray): String {
        return bytes.joinToString("") {
            "%02x".format(it)
        }
    }

    private fun hexToBytes(hex: String): ByteArray? {
        if (hex.isEmpty() || hex.length % 2 != 0) {
            return null
        }

        return try {
            hex.chunked(2)
                .map { it.toInt(16).toByte() }
                .toByteArray()
        } catch (e: Exception) {
            null
        }
    }

    private fun secureCompare(
        first: ByteArray?,
        second: ByteArray?
    ): Boolean {
        if (first == null || second == null) return false
        if (first.size != HASH_LENGTH || second.size != HASH_LENGTH) {
            return false
        }

        return MessageDigest.isEqual(first, second)
    }

    private fun getStoredSalt(key: String): ByteArray? {
        val stored = prefs.getString(key, null) ?: return null
        val salt = hexToBytes(stored) ?: return null

        return if (salt.size == SALT_LENGTH) salt else null
    }

    // --------------------------------------------------
    // INDEPENDENT RATE LIMITING
    // --------------------------------------------------

    private fun isMethodLocked(
        attemptsKey: String,
        lockoutKey: String
    ): Boolean {
        val lockoutUntil = prefs.getLong(lockoutKey, 0L)
        val now = System.currentTimeMillis()

        if (now < lockoutUntil) return true

        if (
            lockoutUntil != 0L &&
            prefs.getInt(attemptsKey, 0) >= MAX_FAILED_ATTEMPTS
        ) {
            resetMethodAttempts(attemptsKey, lockoutKey)
        }

        return false
    }

    private fun recordFailedAttempt(
        attemptsKey: String,
        lockoutKey: String
    ) {
        val attempts = prefs.getInt(attemptsKey, 0) + 1

        val editor = prefs.edit()
            .putInt(attemptsKey, attempts)

        if (attempts >= MAX_FAILED_ATTEMPTS) {
            editor.putLong(
                lockoutKey,
                System.currentTimeMillis() + LOCKOUT_DURATION_MS
            )
        }

        editor.apply()
    }

    private fun resetMethodAttempts(
        attemptsKey: String,
        lockoutKey: String
    ) {
        prefs.edit()
            .putInt(attemptsKey, 0)
            .putLong(lockoutKey, 0L)
            .apply()
    }

    suspend fun isLockedOut(): Boolean = withContext(Dispatchers.IO) {
        isMethodLocked(
            KEY_MAIN_ATTEMPTS,
            KEY_MAIN_LOCKOUT
        )
    }

    suspend fun getRemainingLockoutTimeSeconds(): Long = withContext(Dispatchers.IO) {
        val remaining = prefs.getLong(KEY_MAIN_LOCKOUT, 0L) -
                System.currentTimeMillis()

        if (remaining > 0) {
            (remaining + 999) / 1000
        } else {
            0L
        }
    }

    // --------------------------------------------------
    // SETUP STATUS
    // --------------------------------------------------

    suspend fun isSetupComplete(): Boolean = withContext(Dispatchers.IO) {
        migrateLegacyPrefsIfNeeded()
        prefs.contains(KEY_MAIN_HASH) ||
                prefs.contains(KEY_LEGACY_HASH) ||
                appContext.getSharedPreferences(
                    LEGACY_PREFS,
                    Context.MODE_PRIVATE
                ).contains(LEGACY_PIN_HASH)
    }
    // --------------------------------------------------
    // SECURITY QUESTION RECOVERY
    // --------------------------------------------------

    suspend fun saveSecurityQuestion(question: String, answer: String): Boolean = withContext(Dispatchers.Default) {
        mutex.withLock {
            if (question.isBlank() || answer.isBlank()) return@withLock false
            val salt = generateSalt()
            val hash = pbkdf2Hash(answer.trim().lowercase(), salt)
            prefs.edit()
                .putString(KEY_SECURITY_QUESTION, question.trim())
                .putString(KEY_SECURITY_ANSWER_SALT, bytesToHex(salt))
                .putString(KEY_SECURITY_ANSWER_HASH, bytesToHex(hash))
                .apply()
            true
        }
    }

    suspend fun getSecurityQuestion(): String? = withContext(Dispatchers.IO) {
        prefs.getString(KEY_SECURITY_QUESTION, null)
    }

    suspend fun verifySecurityAnswer(answer: String): Boolean = withContext(Dispatchers.Default) {
        val savedHashStr = prefs.getString(KEY_SECURITY_ANSWER_HASH, null) ?: return@withContext false
        val salt = getStoredSalt(KEY_SECURITY_ANSWER_SALT) ?: return@withContext false
        val savedHash = hexToBytes(savedHashStr) ?: return@withContext false
        val computedHash = pbkdf2Hash(answer.trim().lowercase(), salt)
        secureCompare(computedHash, savedHash)
    }

    // --------------------------------------------------
    // EXTRA PROFILE PINS
    // --------------------------------------------------

    private fun profileHashKey(id: String) = "profile_${id}_pin_hash"
    private fun profileSaltKey(id: String) = "profile_${id}_pin_salt"

    suspend fun hasProfilePin(id: String): Boolean = withContext(Dispatchers.IO) {
        prefs.contains(profileHashKey(id))
    }

    suspend fun removeProfilePin(id: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            prefs.edit()
                .remove(profileHashKey(id))
                .remove(profileSaltKey(id))
                .apply()
            true
        }
    }

    suspend fun saveProfilePin(id: String, pin: String): Boolean =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                require(id in PROFILE_IDS) { "Unknown profile." }
                require(isValidPin(pin)) { "PIN must contain exactly 6 digits." }

                val mainHash = prefs.getString(KEY_MAIN_HASH, null)?.let { hexToBytes(it) }
                val mainSalt = getStoredSalt(KEY_MAIN_SALT)
                if (mainHash != null && mainSalt != null &&
                    secureCompare(pbkdf2Hash(pin, mainSalt), mainHash)
                ) {
                    return@withLock false
                }

                val salt = generateSalt()
                val hash = pbkdf2Hash(pin, salt)
                prefs.edit()
                    .putString(profileSaltKey(id), bytesToHex(salt))
                    .putString(profileHashKey(id), bytesToHex(hash))
                    .apply()
                true
            }
        }

    private fun matchProfilePin(pin: String): String? {
        for (id in PROFILE_IDS) {
            val hashStr = prefs.getString(profileHashKey(id), null) ?: continue
            val salt = getStoredSalt(profileSaltKey(id)) ?: continue
            val hash = hexToBytes(hashStr)
            if (secureCompare(pbkdf2Hash(pin, salt), hash)) {
                return id
            }
        }
        return null
    }

    suspend fun verifyAnyPin(pin: String): String? = withContext(Dispatchers.Default) {
        if (!isValidPin(pin)) return@withContext null
        if (isMethodLocked(KEY_MAIN_ATTEMPTS, KEY_MAIN_LOCKOUT)) return@withContext null

        // Fast path: Verify Main PIN first (instant unlock, 1x PBKDF2)
        if (verifyMainPin(pin)) {
            resetMethodAttempts(KEY_MAIN_ATTEMPTS, KEY_MAIN_LOCKOUT)
            return@withContext PROFILE_MAIN
        }

        // Check configured extra profiles (Profile 1, 2, 3, Decoy)
        val profile = matchProfilePin(pin)
        if (profile != null) {
            resetMethodAttempts(KEY_MAIN_ATTEMPTS, KEY_MAIN_LOCKOUT)
            return@withContext profile
        }

        null
    }
    // --------------------------------------------------
    // MAIN PIN
    // --------------------------------------------------

    /** false: ye PIN kisi doosri profile ka hai, isliye save nahi hua. */
    suspend fun saveMainPin(pin: String): Boolean = withContext(Dispatchers.Default) {
        mutex.withLock {
            require(isValidPin(pin)) { "Main PIN must contain exactly 6 digits." }
            if (matchProfilePin(pin) != null) return@withLock false
            saveMainPinInternal(pin)
            true
        }
    }

    private fun saveMainPinInternal(pin: String) {
        require(isValidPin(pin)) {
            "Main PIN must contain exactly 6 digits."
        }

        val salt = generateSalt()
        val hash = pbkdf2Hash(pin, salt)

        prefs.edit()
            .putString(KEY_MAIN_SALT, bytesToHex(salt))
            .putString(KEY_MAIN_HASH, bytesToHex(hash))
            .remove(KEY_LEGACY_HASH)
            .apply()

        resetMethodAttempts(
            KEY_MAIN_ATTEMPTS,
            KEY_MAIN_LOCKOUT
        )
    }

    suspend fun verifyMainPin(pin: String): Boolean = withContext(Dispatchers.Default) {
        if (!isValidPin(pin)) return@withContext false

        if (
            isMethodLocked(
                KEY_MAIN_ATTEMPTS,
                KEY_MAIN_LOCKOUT
            )
        ) return@withContext false

        val savedHashString = prefs.getString(KEY_MAIN_HASH, null)

        if (savedHashString == null) {
            return@withContext verifyLegacyMainPin(pin)
        }

        val savedHash = hexToBytes(savedHashString)
        val salt = getStoredSalt(KEY_MAIN_SALT)

        if (savedHash == null || salt == null) {
            recordFailedAttempt(
                KEY_MAIN_ATTEMPTS,
                KEY_MAIN_LOCKOUT
            )
            return@withContext false
        }

        val computedHash = pbkdf2Hash(pin, salt)
        val matches = secureCompare(computedHash, savedHash)

        if (matches) {
            resetMethodAttempts(
                KEY_MAIN_ATTEMPTS,
                KEY_MAIN_LOCKOUT
            )
        } else {
            recordFailedAttempt(
                KEY_MAIN_ATTEMPTS,
                KEY_MAIN_LOCKOUT
            )
        }

        matches
    }

    private fun verifyLegacyMainPin(pin: String): Boolean {
        val oldHash = prefs.getString(KEY_LEGACY_HASH, null)
            ?: appContext.getSharedPreferences(
                LEGACY_PREFS,
                Context.MODE_PRIVATE
            ).getString(LEGACY_PIN_HASH, null)
            ?: return false

        val computed = MessageDigest.getInstance("SHA-256")
            .digest(pin.toByteArray(Charsets.UTF_8))

        val stored = oldHash.toByteArray(Charsets.UTF_8)
        val calculated = bytesToHex(computed)
            .toByteArray(Charsets.UTF_8)

        val matches = MessageDigest.isEqual(calculated, stored)

        if (matches) {
            saveMainPinInternal(pin)
            return true
        }

        recordFailedAttempt(
            KEY_MAIN_ATTEMPTS,
            KEY_MAIN_LOCKOUT
        )

        return false
    }

    // --------------------------------------------------
    // RECOVERY PIN
    // --------------------------------------------------

    suspend fun saveRecoveryPin(pin: String) = withContext(Dispatchers.Default) {
        mutex.withLock {
            require(isValidPin(pin)) {
                "Recovery PIN must contain exactly 6 digits."
            }

            check(!prefs.contains(KEY_RECOVERY_HASH)) {
                "Recovery PIN already exists."
            }

            val salt = generateSalt()
            val hash = pbkdf2Hash(pin, salt)

            prefs.edit()
                .putString(KEY_RECOVERY_SALT, bytesToHex(salt))
                .putString(KEY_RECOVERY_HASH, bytesToHex(hash))
                .apply()

            resetMethodAttempts(
                KEY_RECOVERY_ATTEMPTS,
                KEY_RECOVERY_LOCKOUT
            )
        }
    }

    suspend fun verifyRecoveryPin(pin: String): Boolean = withContext(Dispatchers.Default) {
        if (!isValidPin(pin)) return@withContext false

        if (
            isMethodLocked(
                KEY_RECOVERY_ATTEMPTS,
                KEY_RECOVERY_LOCKOUT
            )
        ) return@withContext false

        val savedHashString =
            prefs.getString(KEY_RECOVERY_HASH, null)

        val salt = getStoredSalt(KEY_RECOVERY_SALT)
        val savedHash = savedHashString?.let { hexToBytes(it) }

        if (savedHash == null || salt == null) {
            recordFailedAttempt(
                KEY_RECOVERY_ATTEMPTS,
                KEY_RECOVERY_LOCKOUT
            )
            return@withContext false
        }

        val computedHash = pbkdf2Hash(pin, salt)
        val matches = secureCompare(computedHash, savedHash)

        if (matches) {
            resetMethodAttempts(
                KEY_RECOVERY_ATTEMPTS,
                KEY_RECOVERY_LOCKOUT
            )
        } else {
            recordFailedAttempt(
                KEY_RECOVERY_ATTEMPTS,
                KEY_RECOVERY_LOCKOUT
            )
        }

        matches
    }

    // --------------------------------------------------
    // RECOVERY KEY
    // --------------------------------------------------

    suspend fun generateAndSaveRecoveryKey(): String = withContext(Dispatchers.Default) {
        mutex.withLock {
            if (prefs.contains(KEY_RECOVERY_KEY_HASH)) {
                return@withContext ""
            }

            check(prefs.contains(KEY_RECOVERY_HASH)) {
                "Set Recovery PIN before generating Recovery Key."
            }

            val rawKey = buildString {
                repeat(16) {
                    append(
                        RECOVERY_CHARS[
                            secureRandom.nextInt(RECOVERY_CHARS.length)
                        ]
                    )
                }
            }

            val salt = generateSalt()
            val hash = pbkdf2Hash(rawKey, salt)

            prefs.edit()
                .putString(KEY_RECOVERY_KEY_SALT, bytesToHex(salt))
                .putString(KEY_RECOVERY_KEY_HASH, bytesToHex(hash))
                .apply()

            rawKey.chunked(4).joinToString("-")
        }
    }

    suspend fun verifyRecoveryKey(key: String): Boolean = withContext(Dispatchers.Default) {
        val normalized = key
            .replace("-", "")
            .replace(" ", "")
            .trim()
            .uppercase(Locale.ROOT)

        if (
            normalized.length != 16 ||
            normalized.any { it !in RECOVERY_CHARS }
        ) return@withContext false

        if (
            isMethodLocked(
                KEY_KEY_ATTEMPTS,
                KEY_KEY_LOCKOUT
            )
        ) return@withContext false

        val savedHashString =
            prefs.getString(KEY_RECOVERY_KEY_HASH, null)

        val salt = getStoredSalt(KEY_RECOVERY_KEY_SALT)
        val savedHash = savedHashString?.let { hexToBytes(it) }

        if (savedHash == null || salt == null) {
            recordFailedAttempt(
                KEY_KEY_ATTEMPTS,
                KEY_KEY_LOCKOUT
            )
            return@withContext false
        }

        val computedHash = pbkdf2Hash(normalized, salt)
        val matches = secureCompare(computedHash, savedHash)

        if (matches) {
            resetMethodAttempts(
                KEY_KEY_ATTEMPTS,
                KEY_KEY_LOCKOUT
            )
        } else {
            recordFailedAttempt(
                KEY_KEY_ATTEMPTS,
                KEY_KEY_LOCKOUT
            )
        }

        matches
    }
}