package com.kunjika.app.ui.screens.vault

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.fragment.app.FragmentActivity
import com.kunjika.app.core.generator.PasswordStrengthEvaluator
import com.kunjika.app.core.qr.QrSyncPayload
import com.kunjika.app.core.security.BiometricAuthManager
import com.kunjika.app.core.security.findActivity
import com.kunjika.app.core.security.ClipboardHelper
import com.kunjika.app.core.totp.TotpManager
import com.kunjika.app.core.update.UpdateStatus
import com.kunjika.app.data.repository.DecryptedPasswordItem
import com.kunjika.app.ui.components.AntiMoireBackground
import com.kunjika.app.ui.components.CategoryChip
import com.kunjika.app.ui.components.CustomTextField
import com.kunjika.app.ui.components.glossyBorder
import com.kunjika.app.ui.components.glossyTopShine
import com.kunjika.app.ui.components.qr.BarcodeScannerView
import com.kunjika.app.ui.theme.StrengthFair
import com.kunjika.app.ui.theme.StrengthStrong
import com.kunjika.app.ui.theme.StrengthVeryStrong
import com.kunjika.app.ui.theme.StrengthVeryWeak
import com.kunjika.app.ui.theme.StrengthWeak
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.kunjika.app.ui.components.tour.SpotlightOverlay
import com.kunjika.app.ui.components.tour.TourStep
import com.kunjika.app.ui.components.tour.rememberSpotlightState
import com.kunjika.app.ui.components.tour.spotlightTarget
import com.kunjika.app.ui.viewmodel.AuthViewModel
import com.kunjika.app.ui.viewmodel.SettingsViewModel
import com.kunjika.app.ui.viewmodel.VaultViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun VaultScreen(
    vaultViewModel: VaultViewModel,
    settingsViewModel: SettingsViewModel? = null,
    authViewModel: AuthViewModel? = null
) {
    val lockVaultOnTabSelect by (settingsViewModel?.lockVaultOnTabSelect?.collectAsState() ?: remember { mutableStateOf(true) })
    val isVaultUnlocked by vaultViewModel.isVaultUnlocked.collectAsState()
    val updateStatus by (settingsViewModel?.updateStatus?.collectAsState() ?: remember { mutableStateOf(UpdateStatus.Idle) })

    val filteredPasswords by vaultViewModel.filteredPasswords.collectAsState()
    val selectedCategory by vaultViewModel.selectedCategory.collectAsState()
    val searchQuery by vaultViewModel.searchQuery.collectAsState()

    var showPinModal by remember { mutableStateOf(false) }
    var vaultPinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var isVerifyingPin by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun submitVaultPin() {
        if (isVerifyingPin) return
        isVerifyingPin = true
        scope.launch {
            try {
                if (authViewModel?.verifyVaultTabCredential(vaultPinInput) == true) {
                    vaultViewModel.unlockVault()
                    showPinModal = false
                    vaultPinInput = ""
                    pinError = null
                } else {
                    pinError = "Incorrect Master PIN or Passphrase"
                }
            } finally {
                isVerifyingPin = false
            }
        }
    }

    val spotlightState = rememberSpotlightState()
    val hasSeenVaultTour by (settingsViewModel?.hasSeenVaultTour?.collectAsState() ?: remember { mutableStateOf(true) })

    LaunchedEffect(hasSeenVaultTour, isVaultUnlocked) {
        if (!hasSeenVaultTour && isVaultUnlocked) {
            delay(400)
            spotlightState.startTour(
                steps = listOf(
                    TourStep(
                        id = "vault_search",
                        targetKey = "vault_search_filter",
                        title = "Search & Categories",
                        description = "Quickly search through your accounts or filter by Logins, Cards, Notes, or TOTP."
                    ),
                    TourStep(
                        id = "vault_sync",
                        targetKey = "vault_sync_fab",
                        title = "Offline QR Sync",
                        description = "Import or transfer vault entries using encrypted offline QR payloads."
                    ),
                    TourStep(
                        id = "vault_add",
                        targetKey = "vault_add_fab",
                        title = "Add Vault Entry",
                        description = "Tap to securely store a new password or sensitive secret in your encrypted vault."
                    )
                ),
                onDismissed = {
                    settingsViewModel?.setHasSeenVaultTour(true)
                }
            )
        }
    }

    val context = LocalContext.current

    LaunchedEffect(Unit) {
        settingsViewModel?.checkForUpdatesOnLaunch(context)
    }

    DisposableEffect(Unit) {
        onDispose {
            if (lockVaultOnTabSelect) {
                vaultViewModel.lockVault()
            }
        }
    }

    if (lockVaultOnTabSelect && !isVaultUnlocked) {
        val activity = context.findActivity()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
            ) {
                Column(
                    modifier = Modifier.padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "Vault Locked",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = "Dual-Factor Required: Fingerprint + Master PIN",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = {
                            if (activity != null && BiometricAuthManager.canAuthenticate(context)) {
                                BiometricAuthManager.promptBiometric(
                                    activity = activity,
                                    title = "Step 1: Fingerprint Scan",
                                    subtitle = "Scan fingerprint to proceed to Master PIN",
                                    onSuccess = {
                                        showPinModal = true
                                    },
                                    onError = { err ->
                                        Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                    }
                                )
                            } else {
                                showPinModal = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fingerprint,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Unlock Vault (PIN + Fingerprint)", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (showPinModal) {
            AlertDialog(
                onDismissRequest = {
                    showPinModal = false
                    vaultPinInput = ""
                    pinError = null
                },
                title = {
                    Text(
                        text = "Step 2: Enter Master PIN",
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column {
                        Text(
                            text = "Fingerprint verified! Enter Master PIN to complete dual-factor vault unlock.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        CustomTextField(
                            value = vaultPinInput,
                            onValueChange = { input ->
                                vaultPinInput = input
                                pinError = null
                            },
                            label = "Master PIN / Passphrase",
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    submitVaultPin()
                                }
                            )
                        )
                        if (pinError != null) {
                            Text(
                                text = pinError!!,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { submitVaultPin() },
                        enabled = !isVerifyingPin
                    ) {
                        if (isVerifyingPin) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Checking PIN…")
                        } else {
                            Text("Unlock Vault")
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            showPinModal = false
                            vaultPinInput = ""
                            pinError = null
                        }
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }
        return
    }
    var showAddDialog by remember { mutableStateOf(value = false) }
    var showScanScreen by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            showScanScreen = true
        } else {
            Toast.makeText(context, "Camera permission is required to scan QR codes", Toast.LENGTH_SHORT).show()
        }
    }

    var scannedEncryptedData by remember { mutableStateOf<String?>(null) }
    var transferCodeInput by remember { mutableStateOf("") }
    var showCodeDialog by remember { mutableStateOf(false) }

    var selectedItemForDetail by remember { mutableStateOf<DecryptedPasswordItem?>(null) }
    var selectedItemForEdit by remember { mutableStateOf<DecryptedPasswordItem?>(null) }

    AntiMoireBackground(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            floatingActionButton = {
                Column(horizontalAlignment = Alignment.End) {
                    FloatingActionButton(
                        onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                        shape = CircleShape,
                        modifier = Modifier.spotlightTarget("vault_sync_fab", spotlightState)
                    ) {
                        Icon(
                            imageVector = Icons.Default.QrCodeScanner,
                            contentDescription = "Scan QR code to import password"
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    FloatingActionButton(
                        onClick = { showAddDialog = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = CircleShape,
                        modifier = Modifier.spotlightTarget("vault_add_fab", spotlightState)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add new password to vault"
                        )
                    }
                }
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp)
            ) {
                Spacer(modifier = Modifier.height(12.dp))

                if (updateStatus is UpdateStatus.UpdateAvailable) {
                    val status = updateStatus as UpdateStatus.UpdateAvailable
                    val activity = context.findActivity()
                    UpdateAvailableBanner(
                        updateStatus = status,
                        onUpdateClick = {
                            if (activity != null) {
                                settingsViewModel?.startAppUpdate(activity, status.appUpdateInfo)
                            } else {
                                settingsViewModel?.openPlayStorePage(context)
                            }
                        },
                        onDismissClick = {
                            settingsViewModel?.dismissUpdateBanner()
                        }
                    )
                }

                // Search Bar & Categories Container
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .spotlightTarget("vault_search_filter", spotlightState)
                ) {
                    CustomTextField(
                        value = searchQuery,
                        onValueChange = { vaultViewModel.onSearchQueryChanged(it) },
                        label = "Search vault",
                        placeholder = "Search accounts, sites, emails...",
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = "Search", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { vaultViewModel.onSearchQueryChanged("") }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Horizontal Category Selector
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        vaultViewModel.categories.forEach { category ->
                            CategoryChip(
                                label = category,
                                isSelected = selectedCategory == category,
                                onClick = { vaultViewModel.selectCategory(category) }
                            )
                        }
                    }
                }

            Spacer(modifier = Modifier.height(16.dp))

            // Password List or Empty State
            if (filteredPasswords.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 60.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = if (searchQuery.isNotEmpty()) "No results found" else "Vault is empty",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (searchQuery.isNotEmpty()) "Try a different search keyword" else "Tap '+' below to add your first password",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredPasswords, key = { it.id }) { item ->
                        PasswordCardItem(
                            item = item,
                            onClick = { selectedItemForDetail = item },
                            onToggleFavorite = { vaultViewModel.toggleFavorite(item) }
                        ) {
                            if (item.isHighSecurity) {
                                Toast.makeText(
                                    context,
                                    "High-security entry requires step-up authentication.",
                                    Toast.LENGTH_SHORT
                                ).show()
                                selectedItemForDetail = item
                            } else {
                                ClipboardHelper.copyToClipboard(
                                    context = context,
                                    label = item.title,
                                    text = item.plaintextPassword,
                                    isSensitive = true,
                                )
                                Toast.makeText(context, "${item.title} password copied. Clipboard history may retain it.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(80.dp)) }
                }
            }
        }
    }

    // Dialogs
    if (showAddDialog) {
        AddEditPasswordDialog(
            vaultViewModel = vaultViewModel,
            onDismiss = { showAddDialog = false }
        )
    }

    selectedItemForDetail?.let { item ->
        PasswordDetailDialog(
            item = item,
            authViewModel = authViewModel,
            onEdit = {
                selectedItemForDetail = null
                selectedItemForEdit = item
            },
            onDelete = { vaultViewModel.deletePassword(item.id) },
            onToggleFavorite = { vaultViewModel.toggleFavorite(item) },
            onDismiss = { selectedItemForDetail = null },
            onRecordAudit = { action, itemId, title ->
                vaultViewModel.recordExportBlock(action, itemId, title)
            }
        )
    }

    selectedItemForEdit?.let { item ->
        AddEditPasswordDialog(
            existingItem = item,
            vaultViewModel = vaultViewModel,
            onDismiss = { selectedItemForEdit = null }
        )
    }

    if (showScanScreen) {
        Dialog(onDismissRequest = { showScanScreen = false }) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(450.dp),
                shape = RoundedCornerShape(24.dp)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    BarcodeScannerView(onBarcodeDetected = { data ->
                        scannedEncryptedData = data
                        showScanScreen = false
                        showCodeDialog = true
                    })
                    
                    Text(
                        text = "Scan QR to Import",
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(16.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }

    if (showCodeDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showCodeDialog = false },
            title = { Text("Enter Transfer Code") },
            text = {
                Column {
                    Text("Enter the sender's 16-digit transfer code to decrypt the entry. Keep it separate from the QR image.", style = MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.height(16.dp))
                    CustomTextField(
                        value = transferCodeInput,
                        onValueChange = { if (it.length <= 16 && it.all { c -> c.isDigit() }) transferCodeInput = it },
                        label = "16-Digit Code",
                        placeholder = "0000000000000000",
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val data = scannedEncryptedData
                        if (data != null) {
                            vaultViewModel.importEncryptedQr(data, transferCodeInput) { success ->
                                if (success) {
                                    Toast.makeText(context, "Entry imported successfully", Toast.LENGTH_SHORT).show()
                                    showCodeDialog = false
                                    scannedEncryptedData = null
                                    transferCodeInput = ""
                                } else {
                                    Toast.makeText(context, "Invalid code or corrupted data", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    enabled = transferCodeInput.length == 16
                ) {
                    Text("Decrypt & Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { 
                    showCodeDialog = false
                    scannedEncryptedData = null
                    transferCodeInput = ""
                }) {
                    Text("Cancel")
                }
            }
        )
    }

        SpotlightOverlay(state = spotlightState)
    }
}
}

@Composable
private fun PasswordCardItem(
    item: DecryptedPasswordItem,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onCopyPassword: () -> Unit
) {
    val context = LocalContext.current
    val strength = remember(item.plaintextPassword) {
        PasswordStrengthEvaluator.evaluate(item.plaintextPassword)
    }

    val totpCode by produceState(initialValue = "", key1 = item.totpSecret) {
        if (!item.totpSecret.isNullOrEmpty()) {
            while (true) {
                value = TotpManager.generateTotp(item.totpSecret) ?: ""
                kotlinx.coroutines.delay(1000)
            }
        }
    }

    val totpProgress by produceState(initialValue = 0f) {
        if (!item.totpSecret.isNullOrEmpty()) {
            while (true) {
                value = TotpManager.getProgress()
                kotlinx.coroutines.delay(1000)
            }
        }
    }

    val strengthColor = when (strength.score) {
        com.kunjika.app.core.generator.PasswordStrength.VERY_WEAK -> StrengthVeryWeak
        com.kunjika.app.core.generator.PasswordStrength.WEAK -> StrengthWeak
        com.kunjika.app.core.generator.PasswordStrength.FAIR -> StrengthFair
        com.kunjika.app.core.generator.PasswordStrength.STRONG -> StrengthStrong
        com.kunjika.app.core.generator.PasswordStrength.VERY_STRONG -> StrengthVeryStrong
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .glossyBorder(shape = RoundedCornerShape(16.dp))
            .glossyTopShine(alpha = 0.28f, shineRatio = 0.4f)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Category Icon Badge & Info
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.25f),
                                        MaterialTheme.colorScheme.primaryContainer,
                                        MaterialTheme.colorScheme.primaryContainer
                                    )
                                )
                            )
                            .border(
                                width = 1.dp,
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.4f),
                                        Color.Transparent
                                    )
                                ),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = item.title.take(1).uppercase(),
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (item.username.isNotEmpty()) {
                            Text(
                                text = item.username,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(strengthColor)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = item.category,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Action icons
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (item.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Favorite",
                            tint = if (item.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(onClick = {
                        val activity = context.findActivity()
                        if (activity != null && BiometricAuthManager.canAuthenticate(context)) {
                            BiometricAuthManager.promptBiometric(
                                activity = activity,
                                title = "Biometric Re-Verification",
                                subtitle = "Authenticate to copy password for ${item.title}",
                                onSuccess = { onCopyPassword() },
                                onError = { err -> Toast.makeText(context, err, Toast.LENGTH_SHORT).show() }
                            )
                        } else {
                            onCopyPassword()
                        }
                    }) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy Password",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (totpCode.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                        .clickable {
                            ClipboardHelper.copyToClipboard(context, item.title + " 2FA", totpCode)
                            Toast
                                .makeText(context, "TOTP Code copied", Toast.LENGTH_SHORT)
                                .show()
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "2FA Code:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = totpCode.chunked(3).joinToString(" "),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                            letterSpacing = 2.sp
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.material3.CircularProgressIndicator(
                            progress = { 1f - totpProgress },
                            modifier = Modifier.fillMaxSize(),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun UpdateAvailableBanner(
    updateStatus: UpdateStatus.UpdateAvailable,
    onUpdateClick: () -> Unit,
    onDismissClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .padding(14.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "New Version Available",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = "Kunjika update is ready on Google Play.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onUpdateClick,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Update", style = MaterialTheme.typography.labelMedium)
            }
            IconButton(onClick = onDismissClick, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Dismiss update banner",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}
