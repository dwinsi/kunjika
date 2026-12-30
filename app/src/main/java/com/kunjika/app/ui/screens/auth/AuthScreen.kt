package com.kunjika.app.ui.screens.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kunjika.app.core.security.BiometricAuthManager
import com.kunjika.app.core.security.findActivity
import com.kunjika.app.data.preferences.UserPreferences
import com.kunjika.app.ui.components.AntiMoireBackground
import com.kunjika.app.ui.components.CustomTextField
import com.kunjika.app.ui.components.GlossyButton
import com.kunjika.app.ui.components.GlossyCard
import com.kunjika.app.ui.components.GlossyIconBox
import com.kunjika.app.ui.components.glossyBorder
import com.kunjika.app.ui.components.glossyTopShine
import com.kunjika.app.ui.viewmodel.AuthState
import com.kunjika.app.ui.viewmodel.AuthViewModel

@Composable
fun AuthScreen(authViewModel: AuthViewModel, isRooted: Boolean) {
    val authState by authViewModel.authState.collectAsState()
    val errorMessage by authViewModel.errorMessage.collectAsState()
    val isAuthenticating by authViewModel.isAuthenticating.collectAsState()
    val isBiometricEnabled by authViewModel.isBiometricEnabled.collectAsState()
    val hasBiometricWrappedKey by authViewModel.hasBiometricWrappedKey.collectAsState()

    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var isConfirmStep by remember { mutableStateOf(false) }
    var usePassphraseMode by remember { mutableStateOf(false) }
    val isSetup = authState == AuthState.SetupRequired

    val canUseBiometrics = !isSetup &&
        isBiometricEnabled &&
        hasBiometricWrappedKey &&
        BiometricAuthManager.canAuthenticate(context)

    fun triggerBiometric() {
        val activity = context.findActivity()
        if (canUseBiometrics && activity != null) {
            authViewModel.prepareBiometricUnlockCryptoObject { cryptoObject ->
                if (cryptoObject != null) {
                    BiometricAuthManager.promptBiometric(
                        activity = activity,
                        cryptoObject = cryptoObject,
                        onSuccess = { result -> authViewModel.unlockWithBiometrics(result) },
                        onError = { /* User cancelled or fell back to Master PIN */ }
                    )
                }
            }
        }
    }

    fun submitPrimaryAction() {
        keyboardController?.hide()
        if (isSetup) {
            if (!isConfirmStep) {
                if (pin.length < UserPreferences.MIN_CREDENTIAL_LENGTH) {
                    authViewModel.setValidationError(
                        "Master ${if (usePassphraseMode) "Passphrase" else "PIN"} must be at least ${UserPreferences.MIN_CREDENTIAL_LENGTH} characters"
                    )
                } else {
                    authViewModel.clearError()
                    isConfirmStep = true
                }
            } else {
                if (pin != confirmPin) {
                    authViewModel.setValidationError("Confirmation does not match. Please re-enter.")
                } else {
                    authViewModel.setupMasterPin(pin)
                }
            }
        } else {
            authViewModel.unlockWithPin(pin)
        }
    }

    LaunchedEffect(authState, canUseBiometrics) {
        if (authState == AuthState.Locked && canUseBiometrics) {
            triggerBiometric()
        }
    }

    AntiMoireBackground(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            GlossyCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    GlossyIconBox(
                        icon = Icons.Default.Lock,
                        size = 72.dp,
                        iconSize = 36.dp,
                        containerColor = MaterialTheme.colorScheme.primary,
                        iconColor = MaterialTheme.colorScheme.primary
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    if (isRooted) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f))
                                .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Root detected: System environment risk",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    Text(
                        text = "Kunjika",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Text(
                        text = if (isSetup) {
                            if (!isConfirmStep) {
                                "Create a Master PIN or Passphrase (6+ chars) to encrypt your vault"
                            } else {
                                "Confirm your Master ${if (usePassphraseMode) "Passphrase" else "PIN"}"
                            }
                        } else {
                            "Enter Master PIN/Passphrase to decrypt your vault"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp, bottom = 14.dp)
                    )

                    // Allow switching between Numeric PIN and Alphanumeric Passphrase
                    if (!isConfirmStep) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                        ) {
                            FilterChip(
                                selected = !usePassphraseMode,
                                onClick = {
                                    usePassphraseMode = false
                                    pin = pin.filter(Char::isDigit)
                                    authViewModel.clearError()
                                },
                                label = { Text("Numeric PIN") }
                            )
                            FilterChip(
                                selected = usePassphraseMode,
                                onClick = {
                                    usePassphraseMode = true
                                    authViewModel.clearError()
                                },
                                label = { Text("Passphrase") }
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    CustomTextField(
                        value = if (isSetup && isConfirmStep) confirmPin else pin,
                        onValueChange = { input ->
                            val filtered = if (usePassphraseMode) input else input.filter(Char::isDigit)
                            if (isSetup && isConfirmStep) confirmPin = filtered else pin = filtered
                            authViewModel.clearError()
                        },
                        label = when {
                            isSetup && isConfirmStep -> "Confirm ${if (usePassphraseMode) "Passphrase" else "PIN"}"
                            usePassphraseMode -> "Master Passphrase"
                            else -> "Master PIN"
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (usePassphraseMode) KeyboardType.Password else KeyboardType.NumberPassword,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { submitPrimaryAction() }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    AnimatedVisibility(visible = errorMessage != null) {
                        Text(
                            text = errorMessage ?: "",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }

                    if (isSetup && isConfirmStep) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Back to edit",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable {
                                isConfirmStep = false
                                confirmPin = ""
                                authViewModel.clearError()
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    GlossyButton(
                        onClick = { submitPrimaryAction() },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isAuthenticating
                    ) {
                        if (isAuthenticating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFF0F172A)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = if (isSetup) "Securing your vault…" else "Deriving vault key…",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = Color(0xFF0F172A)
                            )
                        } else {
                            Text(
                                text = if (isSetup) {
                                    if (!isConfirmStep) "Next" else "Set Master Credential"
                                } else {
                                    "Unlock Vault"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = Color(0xFF0F172A)
                            )
                        }
                    }

                    val activity = context.findActivity()
                    if (canUseBiometrics && activity != null) {
                        Spacer(modifier = Modifier.height(16.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.20f),
                                            Color(0xFF1E293B),
                                            Color(0xFF0F172A)
                                        )
                                    )
                                )
                                .glossyBorder(shape = RoundedCornerShape(14.dp), highlightColor = Color.White.copy(alpha = 0.5f))
                                .glossyTopShine(alpha = 0.3f)
                                .clickable(enabled = !isAuthenticating) { triggerBiometric() }
                                .padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Fingerprint,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Unlock with Biometrics",
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    } else if (!isSetup && isBiometricEnabled && !hasBiometricWrappedKey && BiometricAuthManager.canAuthenticate(context)) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Unlock once with your Master credential to bind hardware biometrics.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
