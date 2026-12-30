package com.kunjika.app.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kunjika.app.core.backup.BackupManager
import com.kunjika.app.core.security.SecurityManager
import com.kunjika.app.core.security.VaultSession
import com.kunjika.app.core.update.AppUpdateChecker
import com.kunjika.app.core.update.UpdateStatus
import com.kunjika.app.data.preferences.UserPreferences
import com.kunjika.app.data.repository.DecryptedPasswordItem
import com.kunjika.app.data.repository.PasswordRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SecurityStatus(
    val isRooted: Boolean = false,
    val isEmulator: Boolean = false,
    val isHardwareBacked: Boolean = true
)

class SettingsViewModel(
    private val userPreferences: UserPreferences,
    private val exportItemsProvider: (suspend () -> List<DecryptedPasswordItem>)? = null
) : ViewModel() {

    @Volatile
    private var passwordRepository: PasswordRepository? = null

    fun attachRepository(repository: PasswordRepository?) {
        passwordRepository = repository
    }

    val isBiometricEnabled: StateFlow<Boolean> = userPreferences.isBiometricEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val hasBiometricWrappedKey: StateFlow<Boolean> = userPreferences.hasBiometricWrappedKey
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val lockOnExit: StateFlow<Boolean> = userPreferences.lockOnExit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val lockVaultOnTabSelect: StateFlow<Boolean> = userPreferences.lockVaultOnTabSelect
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val autoLockTimeoutSec: StateFlow<Int> = userPreferences.autoLockTimeoutSec
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 30)

    val useDynamicColor: StateFlow<Boolean> = userPreferences.useDynamicColor
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val useDarkTheme: StateFlow<Boolean> = userPreferences.useDarkTheme
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val pinHint: StateFlow<String> = userPreferences.pinHint
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val hasSeenGeneratorTour: StateFlow<Boolean> = userPreferences.hasSeenGeneratorTour
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val hasSeenVaultTour: StateFlow<Boolean> = userPreferences.hasSeenVaultTour
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val changesSinceBackup: StateFlow<Int> = userPreferences.changesSinceBackup
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val isDuressPinSet: StateFlow<Boolean> = userPreferences.isDuressPinSet
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _securityStatus = MutableStateFlow(SecurityStatus())
    val securityStatus: StateFlow<SecurityStatus> = _securityStatus.asStateFlow()

    private val _updateStatus = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val updateStatus: StateFlow<UpdateStatus> = _updateStatus.asStateFlow()

    private val _backupStatus = MutableStateFlow<String?>(null)
    val backupStatus: StateFlow<String?> = _backupStatus.asStateFlow()

    private var appUpdateChecker: AppUpdateChecker? = null
    private var isLaunchCheckPerformed = false

    init {
        viewModelScope.launch(Dispatchers.IO) {
            _securityStatus.value = SecurityStatus(
                isRooted = SecurityManager.isDeviceRooted(),
                isEmulator = SecurityManager.isRunningOnEmulator(),
                isHardwareBacked = SecurityManager.isKeyHardwareBacked("KunjikaMasterSecretKey") ||
                    SecurityManager.isKeyHardwareBacked("KunjikaBiometricKey")
            )
        }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        if (VaultSession.isDecoyActive) return
        viewModelScope.launch {
            userPreferences.setBiometricEnabled(enabled)
            passwordRepository?.recordBiometricToggleBlock(enabled)
        }
    }

    fun setLockOnExit(enabled: Boolean) {
        viewModelScope.launch { userPreferences.setLockOnExit(enabled) }
    }

    fun setLockVaultOnTabSelect(enabled: Boolean) {
        viewModelScope.launch { userPreferences.setLockVaultOnTabSelect(enabled) }
    }

    fun setAutoLockTimeout(seconds: Int) {
        viewModelScope.launch { userPreferences.setAutoLockTimeout(seconds) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { userPreferences.setDynamicColor(enabled) }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch { userPreferences.setDarkTheme(enabled) }
    }

    fun setHasSeenGeneratorTour(hasSeen: Boolean = true) {
        viewModelScope.launch { userPreferences.setHasSeenGeneratorTour(hasSeen) }
    }

    fun setHasSeenVaultTour(hasSeen: Boolean = true) {
        viewModelScope.launch { userPreferences.setHasSeenVaultTour(hasSeen) }
    }

    fun resetFeatureTours() {
        viewModelScope.launch { userPreferences.resetFeatureTours() }
    }

    fun setPinHint(hint: String) {
        if (VaultSession.isDecoyActive) return
        viewModelScope.launch { userPreferences.setPinHint(hint) }
    }

    fun setDuressPin(pin: String, onResult: (Boolean, String) -> Unit) {
        if (VaultSession.isDecoyActive) {
            onResult(false, "Cannot modify Duress PIN in this session.")
            return
        }
        if (pin.length < UserPreferences.MIN_CREDENTIAL_LENGTH) {
            onResult(false, "Duress PIN must be at least ${UserPreferences.MIN_CREDENTIAL_LENGTH} characters.")
            return
        }
        viewModelScope.launch {
            val saved = userPreferences.setDuressPin(pin)
            if (saved) {
                onResult(true, "Duress PIN configured successfully.")
            } else {
                onResult(false, "Duress PIN cannot match your Master PIN/Passphrase.")
            }
        }
    }

    /**
     * Requires verification of [currentPin] before changing the Master PIN/Passphrase.
     * Re-wraps the vault key material under the new credential and clears stale biometric keys.
     */
    fun changeMasterPin(
        currentPin: String,
        newPin: String,
        onResult: (Boolean, String) -> Unit
    ) {
        if (VaultSession.isDecoyActive) {
            onResult(false, "Current Master PIN/Passphrase is incorrect.")
            return
        }
        viewModelScope.launch {
            when (val result = userPreferences.changeMasterCredential(currentPin, newPin)) {
                UserPreferences.ChangePinResult.Success -> {
                    passwordRepository?.recordPinChangeBlock()
                    _backupStatus.value = "Master credential updated. Re-enroll biometrics if enabled."
                    onResult(true, "Master credential updated successfully.")
                }
                is UserPreferences.ChangePinResult.Error -> {
                    onResult(false, result.message)
                }
            }
        }
    }

    private suspend fun collectItemsForExport(): List<DecryptedPasswordItem> {
        return exportItemsProvider?.invoke()
            ?: if (VaultSession.isDecoyActive) emptyList() else (passwordRepository?.getAllPasswords()?.first() ?: emptyList())
    }

    fun exportEncryptedBackup(passphrase: String, onComplete: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val items = collectItemsForExport()
                val exportJson = withContext(Dispatchers.Default) {
                    BackupManager.exportEncryptedBackup(items, passphrase)
                }
                if (!VaultSession.isDecoyActive) {
                    passwordRepository?.recordExportBackupBlock("JSON_STRING", items.size)
                    userPreferences.resetBackupTracker()
                }
                _backupStatus.value = "Backup generated successfully (${items.size} items)"
                onComplete(exportJson)
            } catch (e: Exception) {
                _backupStatus.value = "Export failed: ${e.localizedMessage}"
            }
        }
    }

    fun importEncryptedBackup(backupJson: String, passphrase: String) {
        if (VaultSession.isDecoyActive) {
            _backupStatus.value = "Import completed."
            return
        }
        val repo = passwordRepository ?: run {
            _backupStatus.value = "Vault must be unlocked to import backups."
            return
        }
        viewModelScope.launch {
            try {
                val items = withContext(Dispatchers.Default) {
                    BackupManager.importEncryptedBackup(backupJson, passphrase)
                }
                repo.importBackupItems(items)
                _backupStatus.value = "Imported ${items.size} passwords successfully"
            } catch (_: Exception) {
                _backupStatus.value = "Import failed. Invalid passphrase or corrupted file."
            }
        }
    }

    fun exportToFile(context: Context, uri: Uri, passphrase: String) {
        viewModelScope.launch {
            try {
                val items = collectItemsForExport()
                val exportJson = withContext(Dispatchers.Default) {
                    BackupManager.exportEncryptedBackup(items, passphrase)
                }

                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                        outputStream.write(exportJson.toByteArray(Charsets.UTF_8))
                    }
                }
                if (!VaultSession.isDecoyActive) {
                    passwordRepository?.recordExportBackupBlock("JSON_FILE", items.size)
                    userPreferences.resetBackupTracker()
                }
                _backupStatus.value = "Backup saved to file: ${items.size} items"
            } catch (e: Exception) {
                _backupStatus.value = "Export to file failed: ${e.localizedMessage}"
            }
        }
    }

    fun importFromFile(context: Context, uri: Uri, passphrase: String) {
        if (VaultSession.isDecoyActive) {
            _backupStatus.value = "Import completed."
            return
        }
        val repo = passwordRepository ?: run {
            _backupStatus.value = "Vault must be unlocked to import backups."
            return
        }
        viewModelScope.launch {
            try {
                val importJson = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { inputStream ->
                        inputStream.bufferedReader().readText()
                    }
                } ?: throw Exception("Could not read file")

                val items = withContext(Dispatchers.Default) {
                    BackupManager.importEncryptedBackup(importJson, passphrase)
                }
                repo.importBackupItems(items)
                _backupStatus.value = "Imported ${items.size} passwords from file"
            } catch (_: Exception) {
                _backupStatus.value = "Import from file failed. Check passphrase."
            }
        }
    }

    fun checkForUpdates(context: Context) {
        val checker = appUpdateChecker ?: AppUpdateChecker(context.applicationContext).also { appUpdateChecker = it }
        viewModelScope.launch {
            _updateStatus.value = UpdateStatus.Checking
            val status = checker.checkForUpdates()
            _updateStatus.value = status
        }
    }

    fun checkForUpdatesOnLaunch(context: Context) {
        if (isLaunchCheckPerformed) return
        isLaunchCheckPerformed = true
        checkForUpdates(context)
    }

    fun startAppUpdate(activity: android.app.Activity, appUpdateInfo: com.google.android.play.core.appupdate.AppUpdateInfo) {
        val checker = appUpdateChecker ?: AppUpdateChecker(activity.applicationContext).also { appUpdateChecker = it }
        checker.startUpdate(activity, appUpdateInfo)
    }

    fun openPlayStorePage(context: Context) {
        val checker = appUpdateChecker ?: AppUpdateChecker(context.applicationContext).also { appUpdateChecker = it }
        checker.openPlayStoreListing(context)
    }

    fun dismissUpdateBanner() {
        _updateStatus.value = UpdateStatus.Idle
    }

    fun clearStatus() {
        _backupStatus.value = null
    }
}
