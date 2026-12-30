package com.kunjika.app.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kunjika.app.core.security.BiometricAuthManager
import com.kunjika.app.core.security.findActivity
import com.kunjika.app.ui.screens.auth.AuthScreen
import com.kunjika.app.ui.screens.generator.GeneratorScreen
import com.kunjika.app.ui.screens.health.AuditLogScreen
import com.kunjika.app.ui.screens.health.SecurityAuditScreen
import com.kunjika.app.ui.screens.onboarding.OnboardingScreen
import com.kunjika.app.ui.screens.settings.SettingsScreen
import com.kunjika.app.ui.screens.vault.VaultScreen
import com.kunjika.app.ui.viewmodel.AuthState
import com.kunjika.app.ui.viewmodel.AuthViewModel
import com.kunjika.app.ui.viewmodel.GeneratorViewModel
import com.kunjika.app.ui.viewmodel.SettingsViewModel
import com.kunjika.app.ui.viewmodel.VaultViewModel

enum class NavigationTab(val title: String, val icon: ImageVector) {
    GENERATOR("Generator", Icons.Default.Autorenew),
    VAULT("Vault", Icons.Default.Lock),
    AUDIT("Security", Icons.Default.HealthAndSafety),
    SETTINGS("Settings", Icons.Default.Settings)
}

@Composable
fun MainNavigation(
    authViewModel: AuthViewModel,
    generatorViewModel: GeneratorViewModel,
    vaultViewModel: VaultViewModel,
    settingsViewModel: SettingsViewModel,
    initialTab: NavigationTab = NavigationTab.GENERATOR
) {
    val authState by authViewModel.authState.collectAsState()
    val shouldPromptBiometricEnrollment by authViewModel.shouldPromptBiometricEnrollment.collectAsState()
    val securityStatus by settingsViewModel.securityStatus.collectAsState()
    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    var showAuditLog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    when (authState) {
        AuthState.Loading -> {
            // Splash screen covers brief preference read
        }
        AuthState.Onboarding -> {
            OnboardingScreen(onFinished = { authViewModel.completeOnboarding() })
        }
        AuthState.SetupRequired, AuthState.Locked -> {
            AuthScreen(authViewModel = authViewModel, isRooted = securityStatus.isRooted)
        }
        AuthState.Authenticated -> {
            Scaffold(
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.15f),
                                    Color.Transparent
                                )
                            ),
                            shape = RectangleShape
                        )
                    ) {
                        NavigationTab.entries.forEach { tab ->
                            val isSelected = selectedTab == tab
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { selectedTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.title) },
                                label = {
                                    Text(
                                        text = tab.title,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                )
                            )
                        }
                    }
                }
            ) { paddingValues ->
                AnimatedContent(
                    targetState = selectedTab,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    label = "tab_transition"
                ) { targetTab ->
                    when (targetTab) {
                        NavigationTab.GENERATOR -> GeneratorScreen(
                            generatorViewModel = generatorViewModel,
                            vaultViewModel = vaultViewModel,
                            settingsViewModel = settingsViewModel
                        )
                        NavigationTab.VAULT -> VaultScreen(
                            vaultViewModel = vaultViewModel,
                            settingsViewModel = settingsViewModel,
                            authViewModel = authViewModel
                        )
                        NavigationTab.AUDIT -> {
                            if (showAuditLog) {
                                AuditLogScreen(
                                    vaultViewModel = vaultViewModel,
                                    onBack = { showAuditLog = false }
                                )
                            } else {
                                SecurityAuditScreen(
                                    vaultViewModel = vaultViewModel,
                                    securityStatus = securityStatus,
                                    onViewAuditLog = { showAuditLog = true }
                                )
                            }
                        }
                        NavigationTab.SETTINGS -> SettingsScreen(
                            settingsViewModel = settingsViewModel,
                            authViewModel = authViewModel
                        )
                    }
                }
            }

            // Hardware-bound Biometric CryptoObject Enrollment Dialog
            val activity = context.findActivity()
            if (shouldPromptBiometricEnrollment && activity != null && BiometricAuthManager.canAuthenticate(context)) {
                AlertDialog(
                    onDismissRequest = { authViewModel.dismissBiometricEnrollmentPrompt() },
                    title = { Text("Enable Hardware Biometric Unlock", fontWeight = FontWeight.Bold) },
                    text = {
                        Text(
                            "Bind your vault key to Android KeyStore biometrics so future unlocks verify your fingerprint cryptographically."
                        )
                    },
                    confirmButton = {
                        Button(onClick = {
                            authViewModel.prepareBiometricEnrollmentCryptoObject { cryptoObject ->
                                if (cryptoObject != null) {
                                    BiometricAuthManager.promptBiometric(
                                        activity = activity,
                                        title = "Bind Vault Key to Biometrics",
                                        subtitle = "Authenticate to wrap your vault key in Android Keystore",
                                        negativeButtonText = "Not Now",
                                        cryptoObject = cryptoObject,
                                        onSuccess = { result ->
                                            authViewModel.completeBiometricEnrollment(result) { saved ->
                                                Toast.makeText(
                                                    context,
                                                    if (saved) "Hardware biometric unlock enabled" else "Could not bind biometric key",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        },
                                        onError = {
                                            authViewModel.dismissBiometricEnrollmentPrompt()
                                        }
                                    )
                                } else {
                                    authViewModel.dismissBiometricEnrollmentPrompt()
                                }
                            }
                        }) {
                            Text("Enable")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { authViewModel.dismissBiometricEnrollmentPrompt() }) {
                            Text("Not Now")
                        }
                    }
                )
            }
        }
    }
}
