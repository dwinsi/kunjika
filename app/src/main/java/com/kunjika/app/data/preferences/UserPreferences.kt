package com.kunjika.app.data.preferences

import android.content.Context
import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kunjika.app.core.security.KeyDerivation
import com.kunjika.app.core.security.KeyDerivation.toHex
import com.kunjika.app.core.security.KeystoreManager
import com.kunjika.app.core.security.VaultCrypto
import com.kunjika.app.core.security.VaultKeyMaterial
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Base64
import javax.crypto.Cipher

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "kunjika_settings")

class UserPreferences(private val context: Context) {

    companion object {
        private val KEY_MASTER_PIN_HASH = stringPreferencesKey("master_pin_hash")
        private val KEY_MASTER_PIN_SALT = stringPreferencesKey("master_pin_salt")
        private val KEY_ENCRYPTED_DB_PASSPHRASE = stringPreferencesKey("encrypted_db_passphrase")
        private val KEY_PIN_WRAPPED_VAULT_KEY = stringPreferencesKey("pin_wrapped_vault_key")
        private val KEY_BIOMETRIC_WRAPPED_VAULT_KEY = stringPreferencesKey("biometric_wrapped_vault_key")
        private val KEY_BIOMETRIC_ENCRYPTED_PIN = stringPreferencesKey("biometric_encrypted_pin")
        private val KEY_BIOMETRIC_IV = stringPreferencesKey("biometric_iv")
        private val KEY_IS_BIOMETRIC_ENABLED = booleanPreferencesKey("is_biometric_enabled")
        private val KEY_AUTO_LOCK_TIMEOUT_SEC = intPreferencesKey("auto_lock_timeout_sec")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val KEY_DARK_THEME = booleanPreferencesKey("dark_theme")
        private val KEY_LOCK_ON_EXIT = booleanPreferencesKey("lock_on_exit")
        private val KEY_LOCK_VAULT_ON_TAB_SELECT = booleanPreferencesKey("lock_vault_on_tab_select")
        private val KEY_PIN_HINT = stringPreferencesKey("pin_hint")
        private val KEY_IS_FIRST_LAUNCH = booleanPreferencesKey("is_first_launch")
        private val KEY_HAS_SEEN_GENERATOR_TOUR = booleanPreferencesKey("has_seen_generator_tour")
        private val KEY_HAS_SEEN_VAULT_TOUR = booleanPreferencesKey("has_seen_vault_tour")
        private val KEY_LAST_BACKUP_TIMESTAMP = stringPreferencesKey("last_backup_timestamp")
        private val KEY_CHANGES_SINCE_BACKUP = intPreferencesKey("changes_since_backup")
        private val KEY_DURESS_PIN_HASH = stringPreferencesKey("duress_pin_hash")
        private val KEY_DURESS_PIN_SALT = stringPreferencesKey("duress_pin_salt")
        private val KEY_PIN_FAILURES = intPreferencesKey("pin_failures")
        private val KEY_PIN_LOCKOUT_UNTIL = longPreferencesKey("pin_lockout_until")
        private val KEY_PIN_LOCKOUT_ELAPSED = longPreferencesKey("pin_lockout_elapsed")

        const val MIN_CREDENTIAL_LENGTH = 6
    }

    enum class PinMode {
        MASTER,
        DURESS,
        INVALID
    }

    sealed class UnlockResult {
        data class Master(val keyMaterial: VaultKeyMaterial) : UnlockResult()
        data object Duress : UnlockResult()
        data class LockedOut(val remainingSeconds: Long) : UnlockResult()
        data object Invalid : UnlockResult()
    }

    sealed class ChangePinResult {
        data object Success : ChangePinResult()
        data class Error(val message: String) : ChangePinResult()
    }

    val isMasterPinSet: Flow<Boolean> = context.dataStore.data.map { preferences ->
        !preferences[KEY_MASTER_PIN_HASH].isNullOrEmpty()
    }

    val isBiometricEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_IS_BIOMETRIC_ENABLED] ?: true
    }

    val hasBiometricWrappedKey: Flow<Boolean> = context.dataStore.data.map { preferences ->
        !preferences[KEY_BIOMETRIC_WRAPPED_VAULT_KEY].isNullOrEmpty() &&
            !preferences[KEY_BIOMETRIC_IV].isNullOrEmpty()
    }

    val lockOnExit: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_LOCK_ON_EXIT] ?: false
    }

    val lockVaultOnTabSelect: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_LOCK_VAULT_ON_TAB_SELECT] ?: true
    }

    val autoLockTimeoutSec: Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[KEY_AUTO_LOCK_TIMEOUT_SEC] ?: 30
    }

    val useDynamicColor: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_DYNAMIC_COLOR] ?: true
    }

    val useDarkTheme: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_DARK_THEME] ?: true
    }

    val pinHint: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[KEY_PIN_HINT] ?: ""
    }

    val isFirstLaunch: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_IS_FIRST_LAUNCH] ?: true
    }

    val hasSeenGeneratorTour: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_HAS_SEEN_GENERATOR_TOUR] ?: false
    }

    val hasSeenVaultTour: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_HAS_SEEN_VAULT_TOUR] ?: false
    }

    val changesSinceBackup: Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[KEY_CHANGES_SINCE_BACKUP] ?: 0
    }

    val isDuressPinSet: Flow<Boolean> = context.dataStore.data.map { preferences ->
        !preferences[KEY_DURESS_PIN_HASH].isNullOrEmpty()
    }

    /**
     * Initial Master PIN/Passphrase setup: hashes credential with Argon2id and creates
     * a fresh random [VaultKeyMaterial] wrapped under the Master credential.
     */
    suspend fun setupMasterCredential(credential: String): VaultKeyMaterial = withContext(Dispatchers.Default) {
        require(credential.length >= MIN_CREDENTIAL_LENGTH) {
            "Master PIN/Passphrase must be at least $MIN_CREDENTIAL_LENGTH characters"
        }

        val salt = KeyDerivation.generateSalt()
        val hash = hashCredentialArgon2(credential, salt)
        val keyMaterial = VaultKeyMaterial.generateFresh()
        val wrappedVaultKey = VaultCrypto.wrapKeyMaterialWithPassphrase(keyMaterial, credential)

        context.dataStore.edit { preferences ->
            preferences[KEY_MASTER_PIN_HASH] = hash
            preferences[KEY_MASTER_PIN_SALT] = Base64.getEncoder().encodeToString(salt)
            preferences[KEY_PIN_WRAPPED_VAULT_KEY] = wrappedVaultKey
            preferences.remove(KEY_ENCRYPTED_DB_PASSPHRASE)
            preferences.remove(KEY_BIOMETRIC_WRAPPED_VAULT_KEY)
            preferences.remove(KEY_BIOMETRIC_ENCRYPTED_PIN)
            preferences.remove(KEY_BIOMETRIC_IV)
            preferences[KEY_PIN_FAILURES] = 0
            preferences[KEY_PIN_LOCKOUT_UNTIL] = 0L
            preferences[KEY_PIN_LOCKOUT_ELAPSED] = 0L
        }

        keyMaterial
    }

    /**
     * Verifies the credential against Master or Duress hash (with lockout enforcement)
     * and unwraps [VaultKeyMaterial] on Master match.
     *
     * Automatically migrates legacy PBKDF2 hashes to Argon2id and legacy Keystore-wrapped
     * database passphrases to Master-credential-wrapped vault keys.
     */
    suspend fun unlockWithCredential(credential: String): UnlockResult = withContext(Dispatchers.Default) {
        val preferences = context.dataStore.data.first()
        val lockoutRemaining = computeLockoutRemainingSeconds(preferences)
        if (lockoutRemaining > 0L) {
            return@withContext UnlockResult.LockedOut(lockoutRemaining)
        }

        val storedMasterHash = preferences[KEY_MASTER_PIN_HASH]
        val masterSaltB64 = preferences[KEY_MASTER_PIN_SALT]
        if (!storedMasterHash.isNullOrEmpty() && !masterSaltB64.isNullOrEmpty()) {
            val salt = Base64.getDecoder().decode(masterSaltB64)
            if (verifyStoredCredential(credential, salt, storedMasterHash)) {
                resetPinFailures()
                upgradeCredentialHashIfLegacy(credential, salt, storedMasterHash, KEY_MASTER_PIN_HASH)

                val material = unwrapOrMigrateVaultKey(preferences, credential)
                return@withContext if (material != null) {
                    UnlockResult.Master(material)
                } else {
                    UnlockResult.Invalid
                }
            }
        }

        val storedDuressHash = preferences[KEY_DURESS_PIN_HASH]
        val duressSaltB64 = preferences[KEY_DURESS_PIN_SALT]
        if (!storedDuressHash.isNullOrEmpty() && !duressSaltB64.isNullOrEmpty()) {
            val salt = Base64.getDecoder().decode(duressSaltB64)
            if (verifyStoredCredential(credential, salt, storedDuressHash)) {
                resetPinFailures()
                upgradeCredentialHashIfLegacy(credential, salt, storedDuressHash, KEY_DURESS_PIN_HASH)
                return@withContext UnlockResult.Duress
            }
        }

        recordPinFailure()
        UnlockResult.Invalid
    }

    /**
     * Verifies a credential without modifying VaultSession (used for Vault tab lock and step-up auth).
     */
    suspend fun verifyPinMode(credential: String): PinMode = withContext(Dispatchers.Default) {
        val preferences = context.dataStore.data.first()
        if (computeLockoutRemainingSeconds(preferences) > 0L) return@withContext PinMode.INVALID

        val storedMasterHash = preferences[KEY_MASTER_PIN_HASH]
        val masterSaltB64 = preferences[KEY_MASTER_PIN_SALT]
        if (!storedMasterHash.isNullOrEmpty() && !masterSaltB64.isNullOrEmpty()) {
            val salt = Base64.getDecoder().decode(masterSaltB64)
            if (verifyStoredCredential(credential, salt, storedMasterHash)) {
                resetPinFailures()
                upgradeCredentialHashIfLegacy(credential, salt, storedMasterHash, KEY_MASTER_PIN_HASH)
                return@withContext PinMode.MASTER
            }
        }

        val storedDuressHash = preferences[KEY_DURESS_PIN_HASH]
        val duressSaltB64 = preferences[KEY_DURESS_PIN_SALT]
        if (!storedDuressHash.isNullOrEmpty() && !duressSaltB64.isNullOrEmpty()) {
            val salt = Base64.getDecoder().decode(duressSaltB64)
            if (verifyStoredCredential(credential, salt, storedDuressHash)) {
                resetPinFailures()
                upgradeCredentialHashIfLegacy(credential, salt, storedDuressHash, KEY_DURESS_PIN_HASH)
                return@withContext PinMode.DURESS
            }
        }

        recordPinFailure()
        PinMode.INVALID
    }

    suspend fun verifyMasterPin(credential: String): Boolean {
        return verifyPinMode(credential) == PinMode.MASTER
    }

    /**
     * Verifies [currentCredential], unwraps the existing [VaultKeyMaterial], and re-wraps it
     * under [newCredential] with a fresh Argon2id salt. Invalidates biometric-wrapped keys
     * so biometrics re-enroll cleanly after a credential change.
     */
    suspend fun changeMasterCredential(
        currentCredential: String,
        newCredential: String
    ): ChangePinResult = withContext(Dispatchers.Default) {
        if (newCredential.length < MIN_CREDENTIAL_LENGTH) {
            return@withContext ChangePinResult.Error("New PIN/Passphrase must be at least $MIN_CREDENTIAL_LENGTH characters")
        }

        val preferences = context.dataStore.data.first()
        val lockoutRemaining = computeLockoutRemainingSeconds(preferences)
        if (lockoutRemaining > 0L) {
            return@withContext ChangePinResult.Error("Too many failed attempts. Try again in ${lockoutRemaining}s.")
        }

        val storedMasterHash = preferences[KEY_MASTER_PIN_HASH]
        val masterSaltB64 = preferences[KEY_MASTER_PIN_SALT]
        if (storedMasterHash.isNullOrEmpty() || masterSaltB64.isNullOrEmpty()) {
            return@withContext ChangePinResult.Error("Master credential is not initialized.")
        }

        val currentSalt = Base64.getDecoder().decode(masterSaltB64)
        if (!verifyStoredCredential(currentCredential, currentSalt, storedMasterHash)) {
            recordPinFailure()
            return@withContext ChangePinResult.Error("Current Master PIN/Passphrase is incorrect.")
        }

        // Prevent setting new Master credential equal to Duress credential
        val duressHash = preferences[KEY_DURESS_PIN_HASH]
        val duressSaltB64 = preferences[KEY_DURESS_PIN_SALT]
        if (!duressHash.isNullOrEmpty() && !duressSaltB64.isNullOrEmpty()) {
            val duressSalt = Base64.getDecoder().decode(duressSaltB64)
            if (verifyStoredCredential(newCredential, duressSalt, duressHash)) {
                return@withContext ChangePinResult.Error("Master credential cannot match your Duress PIN.")
            }
        }

        resetPinFailures()
        val keyMaterial = unwrapOrMigrateVaultKey(preferences, currentCredential)
            ?: return@withContext ChangePinResult.Error("Could not re-wrap vault encryption key.")

        return@withContext try {
            val newSalt = KeyDerivation.generateSalt()
            val newHash = hashCredentialArgon2(newCredential, newSalt)
            val rewrappedVaultKey = VaultCrypto.wrapKeyMaterialWithPassphrase(keyMaterial, newCredential)

            context.dataStore.edit { prefs ->
                prefs[KEY_MASTER_PIN_HASH] = newHash
                prefs[KEY_MASTER_PIN_SALT] = Base64.getEncoder().encodeToString(newSalt)
                prefs[KEY_PIN_WRAPPED_VAULT_KEY] = rewrappedVaultKey
                prefs.remove(KEY_ENCRYPTED_DB_PASSPHRASE)
                prefs.remove(KEY_BIOMETRIC_WRAPPED_VAULT_KEY)
                prefs.remove(KEY_BIOMETRIC_ENCRYPTED_PIN)
                prefs.remove(KEY_BIOMETRIC_IV)
            }
            ChangePinResult.Success
        } finally {
            keyMaterial.wipe()
        }
    }

    private suspend fun unwrapOrMigrateVaultKey(
        preferences: Preferences,
        credential: String
    ): VaultKeyMaterial? {
        val wrapped = preferences[KEY_PIN_WRAPPED_VAULT_KEY]
        if (!wrapped.isNullOrEmpty()) {
            return VaultCrypto.unwrapKeyMaterialWithPassphrase(wrapped, credential)
        }

        // Migrate legacy Keystore-wrapped SQLCipher passphrase to Master-credential wrapping
        val legacyEncryptedDbPass = preferences[KEY_ENCRYPTED_DB_PASSPHRASE]
        val material = if (!legacyEncryptedDbPass.isNullOrEmpty()) {
            val decryptedPass = KeystoreManager.decrypt(legacyEncryptedDbPass)
            val passBytes = decryptedPass.toByteArray(Charsets.UTF_8)
            try {
                VaultKeyMaterial.fromLegacyDatabasePassphrase(passBytes)
            } finally {
                passBytes.fill(0)
            }
        } else {
            VaultKeyMaterial.generateFresh()
        }

        val newWrapped = VaultCrypto.wrapKeyMaterialWithPassphrase(material, credential)
        context.dataStore.edit { prefs ->
            prefs[KEY_PIN_WRAPPED_VAULT_KEY] = newWrapped
            prefs.remove(KEY_ENCRYPTED_DB_PASSPHRASE)
            prefs.remove(KEY_BIOMETRIC_ENCRYPTED_PIN)
            prefs.remove(KEY_BIOMETRIC_WRAPPED_VAULT_KEY)
            prefs.remove(KEY_BIOMETRIC_IV)
        }
        return material
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_IS_BIOMETRIC_ENABLED] = enabled
            if (!enabled) {
                preferences.remove(KEY_BIOMETRIC_WRAPPED_VAULT_KEY)
                preferences.remove(KEY_BIOMETRIC_ENCRYPTED_PIN)
                preferences.remove(KEY_BIOMETRIC_IV)
            }
        }
    }

    suspend fun clearBiometricWrappedKey() {
        context.dataStore.edit { preferences ->
            preferences.remove(KEY_BIOMETRIC_WRAPPED_VAULT_KEY)
            preferences.remove(KEY_BIOMETRIC_ENCRYPTED_PIN)
            preferences.remove(KEY_BIOMETRIC_IV)
        }
    }

    suspend fun saveBiometricWrappedVaultKey(material: VaultKeyMaterial, cipher: Cipher): Boolean {
        val serialized = material.serialize()
        return try {
            val encryptedBytes = cipher.doFinal(serialized)
            val iv = cipher.iv
            val encoder = Base64.getEncoder()
            context.dataStore.edit { preferences ->
                preferences[KEY_BIOMETRIC_WRAPPED_VAULT_KEY] = encoder.encodeToString(encryptedBytes)
                preferences[KEY_BIOMETRIC_IV] = encoder.encodeToString(iv)
                preferences.remove(KEY_BIOMETRIC_ENCRYPTED_PIN)
            }
            true
        } catch (_: Exception) {
            false
        } finally {
            serialized.fill(0)
        }
    }

    suspend fun getBiometricIv(): ByteArray? {
        val preferences = context.dataStore.data.first()
        if (preferences[KEY_BIOMETRIC_WRAPPED_VAULT_KEY].isNullOrEmpty()) return null
        val ivBase64 = preferences[KEY_BIOMETRIC_IV] ?: return null
        return runCatching { Base64.getDecoder().decode(ivBase64) }.getOrNull()
    }

    suspend fun unwrapVaultKeyWithBiometric(cipher: Cipher): VaultKeyMaterial? {
        val preferences = context.dataStore.data.first()
        val encryptedBase64 = preferences[KEY_BIOMETRIC_WRAPPED_VAULT_KEY] ?: return null
        var decryptedBytes: ByteArray? = null
        return try {
            val encryptedBytes = Base64.getDecoder().decode(encryptedBase64)
            decryptedBytes = cipher.doFinal(encryptedBytes)
            VaultKeyMaterial.deserialize(decryptedBytes)
        } catch (_: Exception) {
            null
        } finally {
            decryptedBytes?.fill(0)
        }
    }

    suspend fun setDuressPin(pin: String): Boolean = withContext(Dispatchers.Default) {
        require(pin.length >= MIN_CREDENTIAL_LENGTH) {
            "Duress PIN must contain at least $MIN_CREDENTIAL_LENGTH characters"
        }

        // Prevent setting Duress PIN equal to Master PIN
        val preferences = context.dataStore.data.first()
        val masterHash = preferences[KEY_MASTER_PIN_HASH]
        val masterSaltB64 = preferences[KEY_MASTER_PIN_SALT]
        if (!masterHash.isNullOrEmpty() && !masterSaltB64.isNullOrEmpty()) {
            val masterSalt = Base64.getDecoder().decode(masterSaltB64)
            if (verifyStoredCredential(pin, masterSalt, masterHash)) {
                return@withContext false
            }
        }

        val salt = KeyDerivation.generateSalt()
        val hash = hashCredentialArgon2(pin, salt)
        context.dataStore.edit { prefs ->
            prefs[KEY_DURESS_PIN_HASH] = hash
            prefs[KEY_DURESS_PIN_SALT] = Base64.getEncoder().encodeToString(salt)
        }
        true
    }

    suspend fun setLockOnExit(enabled: Boolean) {
        context.dataStore.edit { preferences -> preferences[KEY_LOCK_ON_EXIT] = enabled }
    }

    suspend fun setLockVaultOnTabSelect(enabled: Boolean) {
        context.dataStore.edit { preferences -> preferences[KEY_LOCK_VAULT_ON_TAB_SELECT] = enabled }
    }

    suspend fun setAutoLockTimeout(seconds: Int) {
        context.dataStore.edit { preferences -> preferences[KEY_AUTO_LOCK_TIMEOUT_SEC] = seconds }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { preferences -> preferences[KEY_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.dataStore.edit { preferences -> preferences[KEY_DARK_THEME] = enabled }
    }

    suspend fun setPinHint(hint: String) {
        context.dataStore.edit { preferences -> preferences[KEY_PIN_HINT] = hint }
    }

    suspend fun setFirstLaunchCompleted() {
        context.dataStore.edit { preferences -> preferences[KEY_IS_FIRST_LAUNCH] = false }
    }

    suspend fun setHasSeenGeneratorTour(hasSeen: Boolean = true) {
        context.dataStore.edit { preferences -> preferences[KEY_HAS_SEEN_GENERATOR_TOUR] = hasSeen }
    }

    suspend fun setHasSeenVaultTour(hasSeen: Boolean = true) {
        context.dataStore.edit { preferences -> preferences[KEY_HAS_SEEN_VAULT_TOUR] = hasSeen }
    }

    suspend fun resetFeatureTours() {
        context.dataStore.edit { preferences ->
            preferences[KEY_HAS_SEEN_GENERATOR_TOUR] = false
            preferences[KEY_HAS_SEEN_VAULT_TOUR] = false
        }
    }

    suspend fun incrementChangesSinceBackup() {
        context.dataStore.edit { preferences ->
            val current = preferences[KEY_CHANGES_SINCE_BACKUP] ?: 0
            preferences[KEY_CHANGES_SINCE_BACKUP] = current + 1
        }
    }

    suspend fun resetBackupTracker() {
        context.dataStore.edit { preferences ->
            preferences[KEY_CHANGES_SINCE_BACKUP] = 0
            preferences[KEY_LAST_BACKUP_TIMESTAMP] = System.currentTimeMillis().toString()
        }
    }

    private fun computeLockoutRemainingSeconds(preferences: Preferences): Long {
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val untilWall = preferences[KEY_PIN_LOCKOUT_UNTIL] ?: 0L
        val untilElapsed = preferences[KEY_PIN_LOCKOUT_ELAPSED] ?: 0L

        val wallRem = if (untilWall > nowWall) (untilWall - nowWall + 999L) / 1000L else 0L
        val elapsedRem = if (untilElapsed > nowElapsed && untilElapsed - nowElapsed <= 24L * 3600L * 1000L) {
            (untilElapsed - nowElapsed + 999L) / 1000L
        } else {
            0L
        }
        return maxOf(wallRem, elapsedRem)
    }

    private suspend fun recordPinFailure() {
        context.dataStore.edit { prefs ->
            val failures = (prefs[KEY_PIN_FAILURES] ?: 0) + 1
            prefs[KEY_PIN_FAILURES] = failures
            if (failures >= 5) {
                val exponent = (failures - 5).coerceAtMost(10)
                val delayMillis = 60_000L * (1L shl exponent)
                prefs[KEY_PIN_LOCKOUT_UNTIL] = System.currentTimeMillis() + delayMillis
                prefs[KEY_PIN_LOCKOUT_ELAPSED] = SystemClock.elapsedRealtime() + delayMillis
            }
        }
    }

    private suspend fun resetPinFailures() {
        context.dataStore.edit { prefs ->
            prefs[KEY_PIN_FAILURES] = 0
            prefs[KEY_PIN_LOCKOUT_UNTIL] = 0L
            prefs[KEY_PIN_LOCKOUT_ELAPSED] = 0L
        }
    }

    private fun verifyStoredCredential(credential: String, salt: ByteArray, stored: String): Boolean {
        return when {
            stored.startsWith("v3:") -> {
                val expected = stored.removePrefix("v3:")
                val computed = hashCredentialArgon2Raw(credential, salt)
                KeyDerivation.constantTimeEquals(expected, computed)
            }
            stored.startsWith("v2:") -> {
                val expected = stored.removePrefix("v2:")
                val computed = hashCredentialPbkdf2(credential, salt, KeyDerivation.PBKDF2_CURRENT_ITERATIONS)
                KeyDerivation.constantTimeEquals(expected, computed)
            }
            else -> {
                val computed = hashCredentialPbkdf2(credential, salt, KeyDerivation.PBKDF2_LEGACY_PIN_ITERATIONS)
                KeyDerivation.constantTimeEquals(stored, computed)
            }
        }
    }

    private suspend fun upgradeCredentialHashIfLegacy(
        credential: String,
        salt: ByteArray,
        oldHash: String,
        key: Preferences.Key<String>
    ) {
        if (oldHash.startsWith("v3:")) return
        val upgraded = hashCredentialArgon2(credential, salt)
        context.dataStore.edit { it[key] = upgraded }
    }

    private fun hashCredentialArgon2(credential: String, salt: ByteArray): String =
        "v3:${hashCredentialArgon2Raw(credential, salt)}"

    private fun hashCredentialArgon2Raw(credential: String, salt: ByteArray): String {
        val chars = credential.toCharArray()
        val derived = try {
            KeyDerivation.deriveArgon2id(chars, salt)
        } finally {
            chars.fill('\u0000')
        }
        return try {
            derived.toHex()
        } finally {
            derived.fill(0)
        }
    }

    private fun hashCredentialPbkdf2(credential: String, salt: ByteArray, iterations: Int): String {
        val chars = credential.toCharArray()
        val derived = try {
            KeyDerivation.derivePbkdf2(chars, salt, iterations)
        } finally {
            chars.fill('\u0000')
        }
        return try {
            derived.toHex()
        } finally {
            derived.fill(0)
        }
    }
}
