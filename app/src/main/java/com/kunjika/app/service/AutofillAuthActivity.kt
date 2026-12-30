package com.kunjika.app.service

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.kunjika.app.core.security.BiometricAuthManager
import com.kunjika.app.core.security.BiometricKeyManager
import com.kunjika.app.core.security.VaultSession
import com.kunjika.app.data.preferences.UserPreferences
import com.kunjika.app.ui.components.CustomTextField
import com.kunjika.app.ui.theme.KunjikaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dedicated authentication trampoline for Android Autofill locked-vault unlock requests.
 * Unwraps [com.kunjika.app.core.security.VaultKeyMaterial] via Biometric CryptoObject or
 * Master credential, then returns the authenticated [android.service.autofill.FillResponse].
 */
class AutofillAuthActivity : FragmentActivity() {

    private lateinit var userPreferences: UserPreferences
    private lateinit var parsed: KunjikaAutofillService.ParsedStructure

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.decorView.filterTouchesWhenObscured = true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            window.decorView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
        }

        userPreferences = UserPreferences(applicationContext)
        parsed = KunjikaAutofillService.ParsedStructure().apply {
            domain = intent.getStringExtra(EXTRA_WEB_DOMAIN)
            packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME)
            usernameId = getParcelableCompat(intent, EXTRA_USERNAME_ID)
            passwordId = getParcelableCompat(intent, EXTRA_PASSWORD_ID)
        }

        setContent {
            val scope = rememberCoroutineScope()
            var credential by remember { mutableStateOf("") }
            var errorMessage by remember { mutableStateOf<String?>(null) }
            var isUnlocking by remember { mutableStateOf(false) }
            var canBiometric by remember { mutableStateOf(false) }

            fun triggerBiometricUnlock() {
                scope.launch {
                    val cryptoObject = withContext(Dispatchers.IO) {
                        val iv = userPreferences.getBiometricIv() ?: return@withContext null
                        runCatching {
                            androidx.biometric.BiometricPrompt.CryptoObject(
                                BiometricKeyManager.getDecryptionCipher(iv)
                            )
                        }.getOrNull()
                    } ?: return@launch

                    BiometricAuthManager.promptBiometric(
                        activity = this@AutofillAuthActivity,
                        title = "Unlock Kunjika Autofill",
                        subtitle = "Authenticate to fill credentials",
                        negativeButtonText = "Use Master PIN",
                        cryptoObject = cryptoObject,
                        onSuccess = { authResult ->
                            val cipher = authResult.cryptoObject?.cipher ?: return@promptBiometric
                            isUnlocking = true
                            lifecycleScope.launch {
                                val material = withContext(Dispatchers.IO) {
                                    userPreferences.unwrapVaultKeyWithBiometric(cipher)
                                }
                                if (material != null) {
                                    VaultSession.unlockMaster(material)
                                    finishWithAutofillResult()
                                } else {
                                    isUnlocking = false
                                    errorMessage = "Biometric decryption failed. Use your Master PIN."
                                }
                            }
                        },
                        onError = { /* User stays on PIN prompt */ }
                    )
                }
            }

            LaunchedEffect(Unit) {
                val bioEnabled = userPreferences.isBiometricEnabled.first()
                val hasWrapped = userPreferences.hasBiometricWrappedKey.first()
                canBiometric = bioEnabled && hasWrapped && BiometricAuthManager.canAuthenticate(this@AutofillAuthActivity)
                if (canBiometric) {
                    triggerBiometricUnlock()
                }
            }

            fun submitCredential() {
                if (isUnlocking || credential.isEmpty()) return
                isUnlocking = true
                errorMessage = null
                lifecycleScope.launch {
                    when (val result = userPreferences.unlockWithCredential(credential)) {
                        is UserPreferences.UnlockResult.Master -> {
                            VaultSession.unlockMaster(result.keyMaterial)
                            finishWithAutofillResult()
                        }
                        UserPreferences.UnlockResult.Duress -> {
                            // Never serve real credentials in Duress mode
                            VaultSession.unlockDecoy()
                            setResult(Activity.RESULT_CANCELED)
                            finish()
                        }
                        is UserPreferences.UnlockResult.LockedOut -> {
                            isUnlocking = false
                            errorMessage = "Locked out for ${result.remainingSeconds}s."
                        }
                        UserPreferences.UnlockResult.Invalid -> {
                            isUnlocking = false
                            errorMessage = "Incorrect Master PIN or Passphrase"
                        }
                    }
                }
            }

            KunjikaTheme(darkTheme = true, dynamicColor = false) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Unlock Kunjika Autofill",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = parsed.domain ?: parsed.packageName ?: "Confirm identity to autofill",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
                                )

                                CustomTextField(
                                    value = credential,
                                    onValueChange = {
                                        credential = it
                                        errorMessage = null
                                    },
                                    label = "Master PIN / Passphrase",
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { submitCredential() }),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (errorMessage != null) {
                                    Text(
                                        text = errorMessage!!,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                Button(
                                    onClick = { submitCredential() },
                                    enabled = !isUnlocking && credential.isNotEmpty(),
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    if (isUnlocking) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Unlocking…")
                                    } else {
                                        Text("Unlock & Autofill")
                                    }
                                }

                                if (canBiometric) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { triggerBiometricUnlock() },
                                        enabled = !isUnlocking,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Use Biometrics")
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = {
                                        setResult(Activity.RESULT_CANCELED)
                                        finish()
                                    }) {
                                        Text("Cancel")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun finishWithAutofillResult() {
        val response = withContext(Dispatchers.IO) {
            KunjikaAutofillService.buildUnlockedFillResponse(
                context = applicationContext,
                parsed = parsed,
                includeHighSecurity = true
            )
        }
        val resultIntent = Intent().apply {
            if (response != null) {
                putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, response)
            }
        }
        setResult(if (response != null) Activity.RESULT_OK else Activity.RESULT_CANCELED, resultIntent)
        finish()
    }

    @Suppress("DEPRECATION")
    private fun getParcelableCompat(intent: Intent, key: String): AutofillId? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(key, AutofillId::class.java)
        } else {
            intent.getParcelableExtra(key)
        }
    }

    companion object {
        const val EXTRA_WEB_DOMAIN = "extra_web_domain"
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_USERNAME_ID = "extra_username_id"
        const val EXTRA_PASSWORD_ID = "extra_password_id"
    }
}
