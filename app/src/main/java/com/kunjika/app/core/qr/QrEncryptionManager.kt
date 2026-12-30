package com.kunjika.app.core.qr

import com.kunjika.app.core.security.KeyDerivation
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts QR sync payloads using a temporary random 16-digit transfer code.
 */
object QrEncryptionManager {
    private const val ALGORITHM = "AES"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_LENGTH = 128
    private const val IV_SIZE = 12
    private const val SALT_SIZE = 16
    private const val ITERATIONS = 600_000
    private const val SEPARATOR = "]"

    /**
     * Encrypts a payload string using a 16-digit random transfer code and random salt.
     */
    fun encrypt(payload: String, transferCode: String): String {
        require(transferCode.length == 16 && transferCode.all(Char::isDigit)) {
            "Transfer code must contain exactly 16 digits"
        }
        val salt = KeyDerivation.generateRandomBytes(SALT_SIZE)
        val iv = KeyDerivation.generateRandomBytes(IV_SIZE)
        val keyBytes = deriveKeyBytes(transferCode, salt, ITERATIONS)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, ALGORITHM), GCMParameterSpec(TAG_LENGTH, iv))
            val encrypted = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))

            val encoder = Base64.getEncoder()
            val ivBase64 = encoder.encodeToString(iv)
            val saltBase64 = encoder.encodeToString(salt)
            val encryptedBase64 = encoder.encodeToString(encrypted)

            "$ivBase64$SEPARATOR$saltBase64$SEPARATOR$ITERATIONS$SEPARATOR$encryptedBase64"
        } finally {
            keyBytes.fill(0)
        }
    }

    /**
     * Decrypts an encrypted payload string using the transfer code.
     */
    fun decrypt(encryptedData: String, transferCode: String): String? {
        if (transferCode.length != 16 || !transferCode.all(Char::isDigit)) return null
        return try {
            val parts = encryptedData.split(SEPARATOR)
            if (parts.size != 4) return null
            val iterations = parts[2].toIntOrNull()?.takeIf { it == ITERATIONS } ?: return null
            val decoder = Base64.getDecoder()
            val iv = decoder.decode(parts[0])
            val salt = decoder.decode(parts[1])
            val cipherText = decoder.decode(parts[3])
            if (iv.size != IV_SIZE || salt.size != SALT_SIZE || cipherText.size < TAG_LENGTH / 8) return null

            val keyBytes = deriveKeyBytes(transferCode, salt, iterations)
            try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, ALGORITHM), GCMParameterSpec(TAG_LENGTH, iv))
                val decrypted = cipher.doFinal(cipherText)
                try {
                    String(decrypted, Charsets.UTF_8)
                } finally {
                    decrypted.fill(0)
                }
            } finally {
                keyBytes.fill(0)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun deriveKeyBytes(transferCode: String, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val passwordChars = transferCode.toCharArray()
        return try {
            KeyDerivation.derivePbkdf2(passwordChars, salt, iterations)
        } finally {
            passwordChars.fill('\u0000')
        }
    }

    /**
     * Generates a random 16-digit transfer code.
     */
    fun generateTransferCode(): String {
        val random = SecureRandom()
        val code = StringBuilder(16)
        repeat(16) {
            code.append(random.nextInt(10))
        }
        return code.toString()
    }
}
