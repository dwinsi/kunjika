package com.kunjika.app.ui.viewmodel

import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.biometric.BiometricPrompt
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kunjika.app.core.security.BiometricKeyManager
import com.kunjika.app.core.security.VaultSession
import com.kunjika.app.data.local.AppDatabase
import com.kunjika.app.data.preferences.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class AuthState {
    object Loading : AuthState()
    object Onboarding : AuthState()
    object SetupRequired : AuthState()
    object Locked : AuthState()
    object Authenticated : AuthState()
}

class AuthViewModel(
    private val userPreferences: UserPreferences,
    private val onMasterUnlocked: (suspend () -> Unit)? = null,
    private val onDecoyUnlocked: (() -> Unit)? = null,
    private val onSessionLocked: (() -> Unit)? = null
) : ViewModel() {

    private val _authState = MutableStateFlow<AuthState>(AuthState.Loading)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _isAuthenticating = MutableStateFlow(false)
    val isAuthenticating: StateFlow<Boolean> = _isAuthenticating.asStateFlow()

    val isBiometricEnabled: StateFlow<Boolean> = userPreferences.isBiometricEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val hasBiometricWrappedKey: StateFlow<Boolean> = userPreferences.hasBiometricWrappedKey
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _isDecoyMode = MutableStateFlow(false)
    val isDecoyMode: StateFlow<Boolean> = _isDecoyMode.asStateFlow()

    private val _shouldPromptBiometricEnrollment = MutableStateFlow(false)
    val shouldPromptBiometricEnrollment: StateFlow<Boolean> = _shouldPromptBiometricEnrollment.asStateFlow()

    init {
        VaultSession.lock()
        checkInitialStatus()
    }

    private fun checkInitialStatus() {
        viewModelScope.launch {
            val isFirstLaunch = userPreferences.isFirstLaunch.first()
            if (isFirstLaunch) {
                _authState.value = AuthState.Onboarding
            } else {
                val isPinSet = userPreferences.isMasterPinSet.first()
                _authState.value = if (!isPinSet) AuthState.SetupRequired else AuthState.Locked
            }
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            userPreferences.setFirstLaunchCompleted()
            _authState.value = AuthState.SetupRequired
        }
    }

    fun setupMasterPin(credential: String) {
        if (_isAuthenticating.value) return
        if (credential.length < UserPreferences.MIN_CREDENTIAL_LENGTH) {
            _errorMessage.value = "Master PIN/Passphrase must be at least ${UserPreferences.MIN_CREDENTIAL_LENGTH} characters"
            return
        }
        _isAuthenticating.value = true
        viewModelScope.launch {
            try {
                val keyMaterial = userPreferences.setupMasterCredential(credential)
                VaultSession.unlockMaster(keyMaterial)
                _isDecoyMode.value = false
                _errorMessage.value = null
                onMasterUnlocked?.invoke()
                _authState.value = AuthState.Authenticated
                evaluateBiometricEnrollmentPrompt()
            } catch (_: Exception) {
                VaultSession.lock()
                _errorMessage.value = "Could not secure the Master credential. Please try again."
            } finally {
                _isAuthenticating.value = false
            }
        }
    }

    fun unlockWithPin(credential: String) {
        if (_isAuthenticating.value) return
        if (credential.isEmpty()) {
            _errorMessage.value = "Please enter your Master PIN or Passphrase"
            return
        }
        _isAuthenticating.value = true
        viewModelScope.launch {
            try {
                when (val result = userPreferences.unlockWithCredential(credential)) {
                    is UserPreferences.UnlockResult.Master -> {
                        VaultSession.unlockMaster(result.keyMaterial)
                        _isDecoyMode.value = false
                        _errorMessage.value = null
                        onMasterUnlocked?.invoke()
                        _authState.value = AuthState.Authenticated
                        evaluateBiometricEnrollmentPrompt()
                    }
                    UserPreferences.UnlockResult.Duress -> {
                        AppDatabase.closeDatabase()
                        VaultSession.unlockDecoy()
                        _isDecoyMode.value = true
                        _shouldPromptBiometricEnrollment.value = false
                        _errorMessage.value = null
                        onDecoyUnlocked?.invoke()
                        _authState.value = AuthState.Authenticated
                    }
                    is UserPreferences.UnlockResult.LockedOut -> {
                        _errorMessage.value = "Too many failed attempts. Try again in ${result.remainingSeconds}s."
                    }
                    UserPreferences.UnlockResult.Invalid -> {
                        _errorMessage.value = "Incorrect Master PIN or Passphrase"
                    }
                }
            } catch (_: Exception) {
                VaultSession.lock()
                _errorMessage.value = "Could not verify your credential. Please try again."
            } finally {
                _isAuthenticating.value = false
            }
        }
    }

    /**
     * Verifies the Master credential for step-up actions.
     * Always returns false during Duress/Decoy mode so real credentials cannot be probed or modified.
     */
    suspend fun verifyMasterPin(credential: String): Boolean {
        if (_isDecoyMode.value || VaultSession.isDecoyActive) return false
        return userPreferences.verifyMasterPin(credential)
    }

    /**
     * Verifies the credential for re-authenticating on the Vault tab.
     * In Duress mode, accepts the Duress PIN to keep the decoy vault believable.
     * In Master mode, accepts ONLY the Master credential.
     */
    suspend fun verifyVaultTabCredential(credential: String): Boolean {
        val mode = userPreferences.verifyPinMode(credential)
        return if (_isDecoyMode.value || VaultSession.isDecoyActive) {
            mode == UserPreferences.PinMode.DURESS
        } else {
            mode == UserPreferences.PinMode.MASTER
        }
    }

    /**
     * Prepares a hardware-backed decryption CryptoObject ONLY if a wrapped vault key exists.
     */
    fun prepareBiometricUnlockCryptoObject(onReady: (BiometricPrompt.CryptoObject?) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val iv = userPreferences.getBiometricIv() ?: return@withContext null to null
                try {
                    val cipher = BiometricKeyManager.getDecryptionCipher(iv)
                    BiometricPrompt.CryptoObject(cipher) to null
                } catch (_: KeyPermanentlyInvalidatedException) {
                    BiometricKeyManager.resetBiometricKey()
                    userPreferences.clearBiometricWrappedKey()
                    null to "Biometrics changed on this device. Unlock with your Master PIN to re-enable."
                } catch (_: Exception) {
                    null to "Biometric hardware key unavailable. Use your Master PIN."
                }
            }
            if (result.second != null) {
                _errorMessage.value = result.second
            }
            onReady(result.first)
        }
    }

    /**
     * Unlocks the Master Vault by cryptographically unwrapping the stored [VaultKeyMaterial]
     * using the hardware-authenticated [BiometricPrompt.CryptoObject] cipher.
     */
    fun unlockWithBiometrics(result: BiometricPrompt.AuthenticationResult) {
        val cipher = result.cryptoObject?.cipher
        if (cipher == null) {
            _errorMessage.value = "Biometric authentication failed to provide a cryptographic cipher."
            return
        }

        if (_isAuthenticating.value) return
        _isAuthenticating.value = true
        viewModelScope.launch {
            try {
                val material = withContext(Dispatchers.IO) {
                    userPreferences.unwrapVaultKeyWithBiometric(cipher)
                }
                if (material != null) {
                    VaultSession.unlockMaster(material)
                    _isDecoyMode.value = false
                    _errorMessage.value = null
                    onMasterUnlocked?.invoke()
                    _authState.value = AuthState.Authenticated
                } else {
                    _errorMessage.value = "Biometric key unwrapping failed. Please unlock with your Master PIN."
                }
            } catch (_: Exception) {
                VaultSession.lock()
                _errorMessage.value = "Biometric key unwrapping failed. Please unlock with your Master PIN."
            } finally {
                _isAuthenticating.value = false
            }
        }
    }

    /**
     * Prepares an encryption CryptoObject to wrap the currently unlocked [VaultKeyMaterial]
     * under the hardware-backed biometric key.
     */
    fun prepareBiometricEnrollmentCryptoObject(onReady: (BiometricPrompt.CryptoObject?) -> Unit) {
        if (!VaultSession.isMasterUnlocked || _isDecoyMode.value) {
            onReady(null)
            return
        }
        viewModelScope.launch {
            val cryptoObject = withContext(Dispatchers.IO) {
                runCatching {
                    BiometricPrompt.CryptoObject(BiometricKeyManager.getEncryptionCipher())
                }.getOrNull()
            }
            onReady(cryptoObject)
        }
    }

    fun completeBiometricEnrollment(
        result: BiometricPrompt.AuthenticationResult,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val cipher = result.cryptoObject?.cipher
        val snapshot = VaultSession.snapshotKeyMaterial()
        if (cipher == null || snapshot == null) {
            snapshot?.wipe()
            _shouldPromptBiometricEnrollment.value = false
            onComplete(false)
            return
        }
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    userPreferences.saveBiometricWrappedVaultKey(snapshot, cipher)
                } finally {
                    snapshot.wipe()
                }
            }
            _shouldPromptBiometricEnrollment.value = false
            onComplete(saved)
        }
    }

    fun dismissBiometricEnrollmentPrompt() {
        _shouldPromptBiometricEnrollment.value = false
    }

    fun requestBiometricEnrollmentPrompt() {
        if (VaultSession.isMasterUnlocked && !_isDecoyMode.value) {
            _shouldPromptBiometricEnrollment.value = true
        }
    }

    private suspend fun evaluateBiometricEnrollmentPrompt() {
        val enabled = userPreferences.isBiometricEnabled.first()
        val hasWrapped = userPreferences.hasBiometricWrappedKey.first()
        _shouldPromptBiometricEnrollment.value = enabled && !hasWrapped && VaultSession.isMasterUnlocked
    }

    fun lock() {
        VaultSession.lock()
        AppDatabase.closeDatabase()
        _isDecoyMode.value = false
        _shouldPromptBiometricEnrollment.value = false
        onSessionLocked?.invoke()
        viewModelScope.launch {
            val isPinSet = userPreferences.isMasterPinSet.first()
            if (isPinSet) {
                _authState.value = AuthState.Locked
            }
        }
    }

    fun onAppBackgrounded() {
        VaultSession.markBackgrounded()
        viewModelScope.launch {
            if (userPreferences.lockOnExit.first()) {
                lock()
            }
        }
    }

    fun onAppForegrounded() {
        if (_authState.value == AuthState.Authenticated) {
            viewModelScope.launch {
                val timeoutSec = userPreferences.autoLockTimeoutSec.first()
                if (VaultSession.isSessionTimedOut(timeoutSec)) {
                    lock()
                } else {
                    VaultSession.markForegrounded()
                }
            }
        }
    }

    fun setValidationError(message: String) {
        _errorMessage.value = message
    }

    fun clearError() {
        _errorMessage.value = null
    }
}
