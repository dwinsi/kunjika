package com.kunjika.app.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.ui.graphics.Color
import com.kunjika.app.core.security.findActivity
import com.kunjika.app.core.update.UpdateStatus
import com.kunjika.app.ui.components.GlossyButton
import com.kunjika.app.ui.components.GlossyCard
import com.kunjika.app.ui.components.GlossyIconBox
import com.kunjika.app.ui.components.glossyBorder
import com.kunjika.app.ui.components.glossyTopShine
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.kunjika.app.core.security.ClipboardHelper
import com.kunjika.app.ui.components.CustomTextField
import com.kunjika.app.ui.viewmodel.AuthViewModel
import com.kunjika.app.ui.viewmodel.SettingsViewModel

private enum class SettingsCategory(
    val title: String,
    val subtitle: String,
    val icon: ImageVector
) {
    SECURITY("Security & Access", "Master Credential, Biometrics, Auto-Lock & Vault Gate", Icons.Default.Security),
    BACKUP_SYNC("Backup, Recovery & Sync", "Argon2id Encrypted Backup, Offline QR & Web Drop", Icons.Default.Save),
    APPEARANCE("Appearance & Theme", "Dark Mode & Material You Dynamic Color", Icons.Default.Palette),
    ABOUT("System Integrity & About", "KeyStore status, Root check & App information", Icons.Default.Settings)
}

@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel,
    authViewModel: AuthViewModel
) {
    val isBiometricEnabled by settingsViewModel.isBiometricEnabled.collectAsState()
    val lockOnExit by settingsViewModel.lockOnExit.collectAsState()
    val autoLockTimeout by settingsViewModel.autoLockTimeoutSec.collectAsState()
    val securityStatus by settingsViewModel.securityStatus.collectAsState()
    val updateStatus by settingsViewModel.updateStatus.collectAsState()
    val useDynamicColor by settingsViewModel.useDynamicColor.collectAsState()
    val useDarkTheme by settingsViewModel.useDarkTheme.collectAsState()
    val backupStatus by settingsViewModel.backupStatus.collectAsState()
    val pinHint by settingsViewModel.pinHint.collectAsState()

    val context = LocalContext.current
    val scrollState = rememberScrollState()

    var selectedCategory by remember { mutableStateOf<SettingsCategory?>(null) }

    var showChangePinDialog by remember { mutableStateOf(false) }
    var showDuressPinDialog by remember { mutableStateOf(false) }
    var duressPinInput by remember { mutableStateOf("") }
    var confirmDuressPinInput by remember { mutableStateOf("") }
    var isDuressConfirmStep by remember { mutableStateOf(false) }

    var showExportDialog by remember { mutableStateOf(false) }
    var showExportCountdownDialog by remember { mutableStateOf(false) }
    var pendingExportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingExportPayloadCallback by remember { mutableStateOf<(() -> Unit)?>(null) }

    var showImportDialog by remember { mutableStateOf(false) }

    var exportFilePassphrase by remember { mutableStateOf("") }
    var importFileUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var showImportFilePassphraseDialog by remember { mutableStateOf(false) }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { settingsViewModel.exportToFile(context, it, exportFilePassphrase) }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { 
            importFileUri = it
            showImportFilePassphraseDialog = true
        }
    }

    val autofillManager = remember { context.getSystemService(AutofillManager::class.java) }
    val isAutofillEnabled = autofillManager?.hasEnabledAutofillServices() == true

    val autofillLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        // Refresh check if needed
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(scrollState)
            .padding(16.dp)
    ) {
        if (selectedCategory == null) {
            // Main Settings Hub Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Configure security, backups, and appearance",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Offline Security Banner
            GlossyCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (securityStatus.isRooted) Icons.Default.Security else Icons.Default.CloudOff,
                        contentDescription = null,
                        tint = if (securityStatus.isRooted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = if (securityStatus.isRooted) "SECURITY WARNING: Device Rooted" else "100% Offline & Private",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (securityStatus.isRooted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (securityStatus.isRooted) 
                                "Root access detected. Your encrypted vault is at risk from other apps with root privileges."
                            else 
                                "Zero internet permissions. Your encrypted credentials never leave this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (securityStatus.isRooted) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 4 Category Cards
            SettingsCategory.entries.forEach { category ->
                GlossyCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    onClick = { selectedCategory = category }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlossyIconBox(
                                icon = category.icon,
                                size = 48.dp,
                                iconSize = 24.dp,
                                containerColor = MaterialTheme.colorScheme.primary,
                                iconColor = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(12.dp)
                            )

                            Spacer(modifier = Modifier.width(14.dp))

                            Column {
                                Text(
                                    text = category.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = category.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "Open",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
            }
        } else {
            // Sub-page Navigation Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { selectedCategory = null }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Settings",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = selectedCategory!!.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            when (selectedCategory) {
                SettingsCategory.SECURITY -> {
                    // Security & Access Section
                    SettingsSection(title = "Security & Access") {
                        // Biometrics Toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Biometric Unlock", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    Text("Use fingerprint or face recognition", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Switch(
                                checked = isBiometricEnabled,
                                onCheckedChange = { enabled ->
                                    settingsViewModel.setBiometricEnabled(enabled)
                                    if (enabled) {
                                        authViewModel.requestBiometricEnrollmentPrompt()
                                    }
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary)
                            )
                        }

                        // Lock on Exit Toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Lock on Exit", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    Text("Require unlock every time you leave app", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Switch(
                                checked = lockOnExit,
                                onCheckedChange = { settingsViewModel.setLockOnExit(it) },
                                colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary)
                            )
                        }

                        // Re-authenticate on Vault Access Toggle
                        val lockVaultOnTabSelect by settingsViewModel.lockVaultOnTabSelect.collectAsState()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Re-authenticate on Vault Access", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    Text("Prompt for PIN or Fingerprint when opening Vault", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Switch(
                                checked = lockVaultOnTabSelect,
                                onCheckedChange = { settingsViewModel.setLockVaultOnTabSelect(it) },
                                colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary)
                            )
                        }

                        // Anti-Coercion Duress PIN (Decoy Vault)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showDuressPinDialog = true }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Anti-Coercion Duress PIN", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    Text("Opens decoy vault with dummy accounts if forced to unlock", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Enable Autofill Button
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                try {
                                    autofillLauncher.launch(intent)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Please enable Kunjika in System Autofill settings", Toast.LENGTH_LONG).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            border = if (isAutofillEnabled)
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                            else 
                                androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Icon(
                                imageVector = if (isAutofillEnabled) Icons.Default.CheckCircle else Icons.Default.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (isAutofillEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isAutofillEnabled) "Autofill: Enabled" else "Enable Autofill Service",
                                color = if (isAutofillEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Auto-lock options
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text("Auto-Lock Timeout", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0 to "Instant", 30 to "30s", 60 to "1m", 300 to "5m").forEach { (sec, label) ->
                                    FilterChip(
                                        selected = autoLockTimeout == sec,
                                        onClick = { settingsViewModel.setAutoLockTimeout(sec) },
                                        label = { Text(label) }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Change Master PIN
                        OutlinedButton(
                            onClick = { showChangePinDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Change Master PIN")
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Lock Vault Now
                        Button(
                            onClick = { authViewModel.lock() },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Lock Vault Now")
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Emergency Recovery Section
                    SettingsSection(title = "Security & Recovery") {
                        Text(
                            text = "Set an optional hint for your Master PIN/Passphrase. For safe device migration and recovery, use an Argon2id + AES-256-GCM Encrypted Offline Backup in the Backup & Sync section—Kunjika never writes unencrypted database keys to disk.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        CustomTextField(
                            value = pinHint,
                            onValueChange = { settingsViewModel.setPinHint(it) },
                            label = "Master PIN / Passphrase Hint",
                            placeholder = "e.g. Favorite city + book"
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        OutlinedButton(
                            onClick = { selectedCategory = SettingsCategory.BACKUP_SYNC },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Go to Encrypted Offline Backup")
                        }
                    }
                }

                SettingsCategory.BACKUP_SYNC -> {
                    // Encrypted Offline Backup
                    SettingsSection(title = "Encrypted Offline Backup") {
                        Text(
                            text = "Export and import your encrypted database securely. All backups are encrypted with AES-256-GCM using your custom passphrase.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Clipboard", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.height(4.dp))
                                OutlinedButton(
                                    onClick = { showExportDialog = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Export")
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text("File (.json)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.height(4.dp))
                                OutlinedButton(
                                    onClick = { 
                                        showExportDialog = true 
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Save File")
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showImportDialog = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Import Text")
                            }

                            OutlinedButton(
                                onClick = { openDocumentLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*")) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Load File")
                            }
                        }

                        AnimatedVisibility(visible = backupStatus != null) {
                            Text(
                                text = backupStatus ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Direct PC Sync (Web Drop) Section
                    SettingsSection(title = "Direct PC Sync (Web Drop)") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bluetooth,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("Kunjika Web Drop", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                Text("Zero-Internet transfer to PC browser", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = "Transfer a selected password to a trusted desktop browser over Bluetooth. Both screens show a pairing code that must match before sending.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://dwinsi.github.io/kunjika/web-companion/"))
                                context.startActivity(intent)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Devices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Open Web Companion Page")
                        }
                    }
                }

                SettingsCategory.APPEARANCE -> {
                    // UI & Personalization Settings
                    SettingsSection(title = "UI & Personalization") {
                        // Dark Theme Toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Dark Theme", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    Text("Force dark mode for privacy", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Switch(
                                checked = useDarkTheme,
                                onCheckedChange = { settingsViewModel.setDarkTheme(it) },
                                colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary)
                            )
                        }

                        // Dynamic Color Toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Material You", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    Text("Use system colors (Android 12+)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Switch(
                                checked = useDynamicColor,
                                onCheckedChange = { settingsViewModel.setDynamicColor(it) },
                                colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary)
                            )
                        }

                        // Replay Feature Tours Option
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    settingsViewModel.resetFeatureTours()
                                    Toast.makeText(context, "Feature tours reset! Visit Generator or Vault screen to start.", Toast.LENGTH_SHORT).show()
                                }
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Replay Feature Tours", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    Text("Reset flyout guide overlays on main screens", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
                        }
                    }
                }

                SettingsCategory.ABOUT -> {
                    // Security Architecture Info
                    SettingsSection(title = "Security Architecture") {
                        SecurityInfoRow(
                            label = "KeyStore Storage",
                            value = if (securityStatus.isHardwareBacked) "Hardware (TEE/HSM)" else "Software Bound",
                            isGood = securityStatus.isHardwareBacked
                        )
                        SecurityInfoRow(
                            label = "Device Integrity",
                            value = if (securityStatus.isRooted) "Compromised (Rooted)" else "Official / Secure",
                            isGood = !securityStatus.isRooted
                        )
                        SecurityInfoRow(
                            label = "Execution Environment",
                            value = if (securityStatus.isEmulator) "Virtual (Emulator)" else "Physical Device",
                            isGood = !securityStatus.isEmulator
                        )
                        
                        Spacer(modifier = Modifier.height(12.dp))
                        
                        Text(text = "• Vault Encryption: SQLCipher + AES-GCM", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(text = "• Screen Security: FLAG_SECURE Active", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(text = "• Internet Permission: None", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // About Section
                    SettingsSection(title = "About Kunjika") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column {
                                Text("Kunjika", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Version ${com.kunjika.app.BuildConfig.VERSION_NAME} (Build ${com.kunjika.app.BuildConfig.VERSION_CODE})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Check for Updates Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (updateStatus is UpdateStatus.UpdateAvailable) {
                                        val status = updateStatus as UpdateStatus.UpdateAvailable
                                        val activity = context.findActivity()
                                        if (activity != null) {
                                            settingsViewModel.startAppUpdate(activity, status.appUpdateInfo)
                                        } else {
                                            settingsViewModel.openPlayStorePage(context)
                                        }
                                    } else {
                                        settingsViewModel.checkForUpdates(context)
                                    }
                                }
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Check for Updates", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    when (val status = updateStatus) {
                                        is UpdateStatus.Checking -> Text("Checking Google Play...", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                        is UpdateStatus.UpdateAvailable -> Text("⚡ Update Available! Tap to install", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                        is UpdateStatus.UpToDate -> Text("Kunjika is up to date", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        is UpdateStatus.Error -> Text("Tap to retry update check", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        else -> Text("Check Google Play for new version", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            if (updateStatus is UpdateStatus.Checking) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        Text(
                            text = "Kunjika stores vault data locally and uses Android Keystore where available. Trust the device and any computer that receives a password.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Developed by", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text("Ashwin Singh", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("License", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text("MIT License", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://dwinsi.github.io/kunjika/web-companion/"))
                                    context.startActivity(intent)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Web Drop", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://dwinsi.github.io/kunjika/PRIVACY_POLICY.html"))
                                    context.startActivity(intent)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Privacy", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://dwinsi.github.io/kunjika/docs/"))
                                    context.startActivity(intent)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Docs", fontSize = 12.sp)
                            }
                        }
                    }
                }
                null -> {}
            }

            Spacer(modifier = Modifier.height(80.dp))
        }

    // Change Master PIN / Passphrase Dialog (requires current credential)
    if (showChangePinDialog) {
        var currentPin by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        var isUpdating by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isUpdating) showChangePinDialog = false },
            title = { Text("Change Master Credential") },
            text = {
                Column {
                    Text(
                        text = "Verify your current Master PIN/Passphrase before setting a new one (6+ chars, PIN or alphanumeric passphrase).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    CustomTextField(
                        value = currentPin,
                        onValueChange = {
                            currentPin = it
                            error = null
                        },
                        label = "Current Master PIN / Passphrase",
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    CustomTextField(
                        value = newPin,
                        onValueChange = {
                            newPin = it
                            error = null
                        },
                        label = "New Master PIN / Passphrase",
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    CustomTextField(
                        value = confirmPin,
                        onValueChange = {
                            confirmPin = it
                            error = null
                        },
                        label = "Confirm New Credential",
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isUpdating,
                    onClick = {
                        if (currentPin.isEmpty()) {
                            error = "Please enter your current Master PIN/Passphrase"
                        } else if (newPin.length < 6) {
                            error = "New credential must be at least 6 characters"
                        } else if (newPin != confirmPin) {
                            error = "New credentials do not match"
                        } else {
                            isUpdating = true
                            settingsViewModel.changeMasterPin(currentPin, newPin) { success, message ->
                                isUpdating = false
                                if (success) {
                                    showChangePinDialog = false
                                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                    if (isBiometricEnabled) {
                                        authViewModel.requestBiometricEnrollmentPrompt()
                                    }
                                } else {
                                    error = message
                                }
                            }
                        }
                    }
                ) {
                    Text(if (isUpdating) "Updating…" else "Update")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isUpdating,
                    onClick = { showChangePinDialog = false }
                ) { Text("Cancel") }
            }
        )
    }

    // Export Dialog
    if (showExportDialog) {
        var exportPassphrase by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("Export Encrypted Backup") },
            text = {
                Column {
                    Text("Choose a unique passphrase of at least 12 characters. You will need it to restore this encrypted export on any device.")
                    Spacer(modifier = Modifier.height(10.dp))
                    CustomTextField(
                        value = exportPassphrase,
                        onValueChange = { exportPassphrase = it },
                        label = "Backup Passphrase",
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
            },
            confirmButton = {
                Row {
                    TextButton(
                        onClick = {
                            if (exportPassphrase.isNotBlank()) {
                                pendingExportPayloadCallback = {
                                    settingsViewModel.exportEncryptedBackup(exportPassphrase) { payload ->
                                        ClipboardHelper.copyToClipboard(context, "Encrypted Backup", payload, isSensitive = true)
                                        Toast.makeText(context, "Encrypted backup copied to clipboard!", Toast.LENGTH_LONG).show()
                                    }
                                }
                                showExportDialog = false
                                showExportCountdownDialog = true
                            }
                        },
                        enabled = exportPassphrase.length >= 12
                    ) {
                        Text("To Clipboard")
                    }
                    Button(
                        onClick = {
                            if (exportPassphrase.isNotBlank()) {
                                exportFilePassphrase = exportPassphrase
                                pendingExportPayloadCallback = null
                                showExportDialog = false
                                showExportCountdownDialog = true
                            }
                        },
                        enabled = exportPassphrase.length >= 12
                    ) {
                        Text("To File")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showExportCountdownDialog) {
        var secondsLeft by remember { mutableIntStateOf(5) }
        LaunchedEffect(Unit) {
            while (secondsLeft > 0) {
                delay(1000)
                secondsLeft--
            }
            showExportCountdownDialog = false
            if (pendingExportPayloadCallback != null) {
                pendingExportPayloadCallback?.invoke()
                pendingExportPayloadCallback = null
            } else {
                createDocumentLauncher.launch("kunjika_backup_${System.currentTimeMillis()}.json")
            }
        }

        AlertDialog(
            onDismissRequest = {
                showExportCountdownDialog = false
                pendingExportPayloadCallback = null
            },
            title = { Text("Export Safety Delay") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Exporting encrypted vault in $secondsLeft seconds. Tap cancel if this export was triggered by mistake.",
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    CircularProgressIndicator(
                        progress = { secondsLeft / 5f },
                        strokeWidth = 4.dp
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = {
                        showExportCountdownDialog = false
                        pendingExportPayloadCallback = null
                    }
                ) {
                    Text("Cancel Export")
                }
            }
        )
    }

    if (showDuressPinDialog) {
        AlertDialog(
            onDismissRequest = {
                showDuressPinDialog = false
                duressPinInput = ""
                confirmDuressPinInput = ""
                isDuressConfirmStep = false
            },
            title = { Text("Anti-Coercion Duress PIN") },
            text = {
                Column {
                    Text(
                        text = if (!isDuressConfirmStep) "Create a secret Duress PIN of at least 6 digits. If forced to unlock Kunjika, entering this PIN opens a Decoy Vault with dummy accounts." else "Confirm your Duress PIN",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    CustomTextField(
                        value = if (!isDuressConfirmStep) duressPinInput else confirmDuressPinInput,
                        onValueChange = { input ->
                            if (input.all { it.isDigit() }) {
                                if (!isDuressConfirmStep) duressPinInput = input else confirmDuressPinInput = input
                            }
                        },
                        label = if (!isDuressConfirmStep) "Duress PIN" else "Confirm Duress PIN",
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!isDuressConfirmStep) {
                            if (duressPinInput.length >= 6) isDuressConfirmStep = true
                        } else {
                            if (duressPinInput == confirmDuressPinInput) {
                                settingsViewModel.setDuressPin(duressPinInput) { ok, msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    if (ok) {
                                        showDuressPinDialog = false
                                        duressPinInput = ""
                                        confirmDuressPinInput = ""
                                        isDuressConfirmStep = false
                                    }
                                }
                            } else {
                                Toast.makeText(context, "PINs do not match", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = (!isDuressConfirmStep && duressPinInput.length >= 6) || (isDuressConfirmStep && confirmDuressPinInput.length >= 6)
                ) {
                    Text(if (!isDuressConfirmStep) "Next" else "Save Duress PIN")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDuressPinDialog = false
                        duressPinInput = ""
                        confirmDuressPinInput = ""
                        isDuressConfirmStep = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // Import from File Passphrase Dialog
    if (showImportFilePassphraseDialog) {
        var passphrase by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showImportFilePassphraseDialog = false },
            title = { Text("Import from File") },
            text = {
                Column {
                    Text("Enter the passphrase used to encrypt this backup file:")
                    Spacer(modifier = Modifier.height(10.dp))
                    CustomTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = "Backup Passphrase",
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        importFileUri?.let { uri ->
                            settingsViewModel.importFromFile(context, uri, passphrase)
                        }
                        showImportFilePassphraseDialog = false
                    },
                    enabled = passphrase.isNotBlank()
                ) {
                    Text("Restore File")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportFilePassphraseDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Import Dialog
    if (showImportDialog) {
        var importPayload by remember { mutableStateOf("") }
        var importPassphrase by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Encrypted Backup") },
            text = {
                Column {
                    CustomTextField(
                        value = importPayload,
                        onValueChange = { importPayload = it },
                        label = "Paste Backup JSON Payload",
                        singleLine = false,
                        maxLines = 4
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    CustomTextField(
                        value = importPassphrase,
                        onValueChange = { importPassphrase = it },
                        label = "Backup Passphrase",
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (importPayload.isNotBlank() && importPassphrase.isNotBlank()) {
                            settingsViewModel.importEncryptedBackup(importPayload, importPassphrase)
                            showImportDialog = false
                        }
                    },
                    enabled = importPayload.isNotBlank() && importPassphrase.isNotBlank()
                ) {
                    Text("Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            }
        )
    }
}
}

@Composable
private fun SecurityInfoRow(
    label: String,
    value: String,
    isGood: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = if (isGood) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    GlossyCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}
