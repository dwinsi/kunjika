package com.kunjika.app.ui.screens.vault

import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.kunjika.app.ui.components.CustomTextField
import com.kunjika.app.ui.viewmodel.AuthViewModel
import kotlinx.coroutines.launch
import com.kunjika.app.core.generator.PasswordStrengthEvaluator
import com.kunjika.app.ui.components.AntiMoireBackground
import com.kunjika.app.ui.components.AntiMoireText
import com.kunjika.app.ui.components.CardStealthBrightnessEffect
import com.kunjika.app.ui.components.rememberPrivacyAngleState
import com.kunjika.app.core.qr.QrEncryptionManager
import com.kunjika.app.core.qr.QrManager
import com.kunjika.app.core.qr.QrSyncPayload
import com.kunjika.app.core.security.BiometricAuthManager
import com.kunjika.app.core.security.findActivity
import com.kunjika.app.core.security.ClipboardHelper
import com.kunjika.app.core.totp.TotpManager
import com.kunjika.app.data.repository.DecryptedPasswordItem
import com.kunjika.app.ui.components.StrengthIndicator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PasswordDetailDialog(
    item: DecryptedPasswordItem,
    authViewModel: AuthViewModel? = null,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDismiss: () -> Unit,
    onRecordAudit: ((action: String, itemId: Long, title: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isPasswordVisible by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var showWebDropDialog by remember { mutableStateOf(false) }
    var pendingStepUpAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var stepUpPinInput by remember { mutableStateOf("") }
    var stepUpPinError by remember { mutableStateOf<String?>(null) }
    var isVerifyingStepUp by remember { mutableStateOf(false) }

    val privacyAngle = rememberPrivacyAngleState(isActive = isPasswordVisible)

    CardStealthBrightnessEffect(
        isRevealed = isPasswordVisible,
        onFocusLost = { isPasswordVisible = false }
    )

    val strengthResult = remember(item.plaintextPassword) {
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

    val dateFormatter = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())

    fun requestBiometricToReveal(onSuccess: () -> Unit) {
        if (!item.isHighSecurity) {
            onSuccess()
            return
        }
        val activity = context.findActivity()
        if (activity != null && BiometricAuthManager.canAuthenticate(context)) {
            BiometricAuthManager.promptBiometric(
                activity = activity,
                title = "High-Security Verification",
                subtitle = "Authenticate to reveal or copy secret for ${item.title}",
                negativeButtonText = "Use Master PIN",
                onSuccess = { onSuccess() },
                onError = {
                    // Fall back to Master PIN/Passphrase verification rather than bypassing
                    stepUpPinInput = ""
                    stepUpPinError = null
                    pendingStepUpAction = onSuccess
                }
            )
        } else {
            // Require Master PIN/Passphrase step-up when biometrics are unavailable
            stepUpPinInput = ""
            stepUpPinError = null
            pendingStepUpAction = onSuccess
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            AntiMoireBackground(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp)
                ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (item.isHighSecurity) "${item.category} • High Security" else item.category,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (item.isHighSecurity) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (item.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = if (item.isFavorite) "Remove from favorites" else "Add to favorites",
                            tint = if (item.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(onClick = { showQrDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.QrCode2,
                            contentDescription = "Show encrypted QR code for offline sync",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Username Card
                if (item.username.isNotEmpty()) {
                    DetailField(
                        label = "Username / Email",
                        value = item.username,
                        onCopy = {
                            ClipboardHelper.copyToClipboard(context, "Username", item.username, isSensitive = false)
                            Toast.makeText(context, "Username copied", Toast.LENGTH_SHORT).show()
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Password Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.18f))
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Password",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row {
                            IconButton(
                                onClick = {
                                    if (!isPasswordVisible) {
                                        requestBiometricToReveal {
                                            isPasswordVisible = true
                                        }
                                    } else {
                                        isPasswordVisible = false
                                    }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = if (isPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle Visibility",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            IconButton(
                                onClick = {
                                    requestBiometricToReveal {
                                        ClipboardHelper.copyToClipboard(context, "Password", item.plaintextPassword, isSensitive = true)
                                        Toast.makeText(context, "Password copied. Clipboard history may retain it.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy Password",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    val isAngleLegible = privacyAngle.isWithinPrivacyCone

                    if (isPasswordVisible) {
                        if (isAngleLegible) {
                            AntiMoireText(
                                text = item.plaintextPassword,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp
                                )
                            )
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "•".repeat(item.plaintextPassword.length.coerceAtLeast(8)),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.tertiaryContainer)
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "📐 Tilt phone toward you",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "•".repeat(item.plaintextPassword.length.coerceAtLeast(8)),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    StrengthIndicator(strengthResult = strengthResult)

                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { showWebDropDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bluetooth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Send to PC (Web Drop)", color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
                    }
                }

                if (totpCode.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                            .padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "2FA Authenticator (TOTP)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(
                                onClick = {
                                    requestBiometricToReveal {
                                        ClipboardHelper.copyToClipboard(context, "TOTP", totpCode)
                                        Toast.makeText(context, "2FA code copied", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = totpCode.chunked(3).joinToString(" "),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface,
                                letterSpacing = 4.sp
                            )
                            
                            Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    progress = { 1f - totpProgress },
                                    modifier = Modifier.fillMaxSize(),
                                    strokeWidth = 3.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                                )
                            }
                        }
                    }
                }

                if (item.websiteUrl.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    DetailField(
                        label = "Website / App",
                        value = item.websiteUrl,
                        onCopy = {
                            ClipboardHelper.copyToClipboard(context, "URL", item.websiteUrl, isSensitive = false)
                            Toast.makeText(context, "URL copied", Toast.LENGTH_SHORT).show()
                        }
                    )
                }

                if (item.notes.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(14.dp)
                    ) {
                        Text(text = "Notes", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(text = item.notes, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Last updated: ${dateFormatter.format(Date(item.updatedAt))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { showDeleteConfirm = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Delete")
                    }

                    Button(
                        onClick = onEdit,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Edit")
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Password") },
            text = { Text("Are you sure you want to permanently delete '${item.title}'?") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showQrDialog) {
        QrCodeDisplayDialog(
            item = item,
            onDismiss = { showQrDialog = false }
        )
    }

    if (showWebDropDialog) {
        WebDropScannerDialog(
            item = item,
            onDismiss = { showWebDropDialog = false },
            onRecordAudit = { action, itemId, title ->
                onRecordAudit?.invoke(action, itemId, title)
            }
        )
    }

    if (pendingStepUpAction != null) {
        fun verifyStepUp() {
            if (isVerifyingStepUp) return
            isVerifyingStepUp = true
            scope.launch {
                try {
                    val verified = authViewModel?.verifyVaultTabCredential(stepUpPinInput) == true
                    if (verified) {
                        val action = pendingStepUpAction
                        pendingStepUpAction = null
                        stepUpPinInput = ""
                        stepUpPinError = null
                        action?.invoke()
                    } else {
                        stepUpPinError = "Incorrect Master PIN or Passphrase"
                    }
                } finally {
                    isVerifyingStepUp = false
                }
            }
        }

        AlertDialog(
            onDismissRequest = {
                pendingStepUpAction = null
                stepUpPinInput = ""
                stepUpPinError = null
            },
            title = { Text("High-Security Verification", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        text = "Enter your Master PIN or Passphrase to access '${item.title}'.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    CustomTextField(
                        value = stepUpPinInput,
                        onValueChange = {
                            stepUpPinInput = it
                            stepUpPinError = null
                        },
                        label = "Master PIN / Passphrase",
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { verifyStepUp() })
                    )
                    if (stepUpPinError != null) {
                        Text(
                            text = stepUpPinError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { verifyStepUp() },
                    enabled = !isVerifyingStepUp && stepUpPinInput.isNotEmpty()
                ) {
                    Text(if (isVerifyingStepUp) "Verifying…" else "Verify")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingStepUpAction = null
                        stepUpPinInput = ""
                        stepUpPinError = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
}

@Composable
fun QrCodeDisplayDialog(
    item: DecryptedPasswordItem,
    onDismiss: () -> Unit
) {
    var showTransferCode by remember { mutableStateOf(false) }
    val transferCode = remember { QrEncryptionManager.generateTransferCode() }
    val qrBitmap by produceState<android.graphics.Bitmap?>(null, item, transferCode) {
        value = withContext(Dispatchers.Default) {
            val json = QrSyncPayload.fromDecryptedItem(item).toJson()
            val payload = QrEncryptionManager.encrypt(json, transferCode)
            QrManager.generateQrCode(payload)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Encrypted Sync",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Scan from another Kunjika device",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(20.dp))

                if (showTransferCode) {
                    Text("Transfer Code", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = transferCode.chunked(4).joinToString(" "),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 2.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Text(
                        text = "Enter this 16-digit code on the receiving device. Keep it separate from the QR image.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    TextButton(onClick = { showTransferCode = false }) { Text("Back to QR") }
                } else {
                    if (qrBitmap == null) {
                        androidx.compose.material3.CircularProgressIndicator()
                    } else qrBitmap?.let {
                        androidx.compose.foundation.Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = "Encrypted transfer QR code",
                            modifier = Modifier
                                .size(220.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(androidx.compose.ui.graphics.Color.White)
                                .padding(8.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    TextButton(onClick = { showTransferCode = true }) { Text("Hide QR and reveal transfer code") }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Done")
                }
            }
        }
    }
}

@Composable
private fun DetailField(
    label: String,
    value: String,
    onCopy: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = onCopy, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
    }
}
