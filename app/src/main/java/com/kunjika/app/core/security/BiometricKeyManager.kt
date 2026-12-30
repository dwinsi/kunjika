package com.kunjika.app.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Manages a KeyStore AES-256-GCM key bound to strong biometric authentication.
 *
 * The key wraps/unwraps the serialized [VaultKeyMaterial] so biometric unlock
 * performs genuine hardware-verified cryptographic decryption.
 */
object BiometricKeyManager {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val BIOMETRIC_KEY_ALIAS = "KunjikaBiometricKey"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun ensureBiometricKey() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!keyStore.containsAlias(BIOMETRIC_KEY_ALIAS)) {
            generateBiometricKey()
        }
    }

    private fun generateBiometricKey() {
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val keyGenParameterSpec = KeyGenParameterSpec.Builder(
            BIOMETRIC_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .build()

        keyGenerator.init(keyGenParameterSpec)
        keyGenerator.generateKey()
    }

    fun resetBiometricKey() {
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(BIOMETRIC_KEY_ALIAS)) {
                keyStore.deleteEntry(BIOMETRIC_KEY_ALIAS)
            }
            generateBiometricKey()
        }
    }

    private fun getSecretKey(): SecretKey {
        ensureBiometricKey()
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val entry = keyStore.getEntry(BIOMETRIC_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            ?: throw IllegalStateException("Biometric key not found in AndroidKeyStore")
        return entry.secretKey
    }

    /**
     * Returns an encryption [Cipher] for wrapping [VaultKeyMaterial] via BiometricPrompt.CryptoObject.
     * Automatically regenerates the key if previous biometrics were invalidated.
     */
    fun getEncryptionCipher(): Cipher {
        return try {
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, getSecretKey())
            }
        } catch (_: KeyPermanentlyInvalidatedException) {
            resetBiometricKey()
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, getSecretKey())
            }
        }
    }

    /**
     * Returns a decryption [Cipher] for unwrapping [VaultKeyMaterial] via BiometricPrompt.CryptoObject.
     * Throws [KeyPermanentlyInvalidatedException] if new biometrics were enrolled since wrapping.
     */
    fun getDecryptionCipher(iv: ByteArray): Cipher {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(128, iv)
        cipher.init(Cipher.DECRYPT_MODE, getSecretKey(), spec)
        return cipher
    }
}
