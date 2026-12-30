package com.kunjika.app.core.security

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Unlocked cryptographic key material for an active Master Vault session.
 *
 * - [dbPassphrase] opens the local SQLCipher database.
 * - [fieldKey] encrypts sensitive fields (passwords, TOTP secrets, notes, generator history)
 *   with AES-256-GCM before they are written to SQLite.
 *
 * Both byte arrays are zeroized when the vault locks.
 */
class VaultKeyMaterial(
    dbPassphrase: ByteArray,
    fieldKey: ByteArray
) {
    private val _dbPassphrase: ByteArray = dbPassphrase.copyOf()
    private val _fieldKey: ByteArray = fieldKey.copyOf()
    @Volatile
    private var wiped: Boolean = false

    val isWiped: Boolean get() = wiped

    fun copyDbPassphrase(): ByteArray {
        check(!wiped) { "Vault key material has been wiped" }
        return _dbPassphrase.copyOf()
    }

    fun copyFieldKey(): ByteArray {
        check(!wiped) { "Vault key material has been wiped" }
        return _fieldKey.copyOf()
    }

    fun serialize(): ByteArray {
        check(!wiped) { "Vault key material has been wiped" }
        val encoder = Base64.getEncoder()
        val payload = "v3|${encoder.encodeToString(_dbPassphrase)}|${encoder.encodeToString(_fieldKey)}"
        return payload.toByteArray(Charsets.UTF_8)
    }

    fun wipe() {
        wiped = true
        _dbPassphrase.fill(0)
        _fieldKey.fill(0)
    }

    companion object {
        fun generateFresh(): VaultKeyMaterial {
            val rawDbBytes = KeyDerivation.generateRandomBytes(32)
            val dbPassphrase = Base64.getEncoder().encodeToString(rawDbBytes).toByteArray(Charsets.UTF_8)
            rawDbBytes.fill(0)
            val fieldKey = KeyDerivation.generateRandomBytes(32)
            return VaultKeyMaterial(dbPassphrase, fieldKey)
        }

        fun fromLegacyDatabasePassphrase(existingDbPassphrase: ByteArray): VaultKeyMaterial {
            val fieldKey = KeyDerivation.generateRandomBytes(32)
            return VaultKeyMaterial(existingDbPassphrase, fieldKey)
        }

        fun deserialize(bytes: ByteArray): VaultKeyMaterial {
            val text = String(bytes, Charsets.UTF_8)
            val parts = text.split("|")
            require(parts.size == 3 && parts[0] == "v3") { "Invalid vault key bundle format" }
            val decoder = Base64.getDecoder()
            val dbPass = decoder.decode(parts[1])
            val fieldKey = decoder.decode(parts[2])
            require(dbPass.isNotEmpty() && fieldKey.size == 32) { "Corrupted vault key bundle" }
            return try {
                VaultKeyMaterial(dbPass, fieldKey)
            } finally {
                dbPass.fill(0)
                fieldKey.fill(0)
            }
        }
    }
}

/**
 * Pure AES-256-GCM encryption for PIN-wrapped vault keys and field-level secrets.
 * Uses java.util.Base64 (API 26+) so all operations are identical on Android and JVM tests.
 */
object VaultCrypto {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_SIZE = 12

    const val FIELD_PREFIX = "v2:"
    private const val FIELD_SEPARATOR = "]"
    private const val WRAP_PREFIX = "v3"
    private const val WRAP_SEPARATOR = "$"

    fun wrapKeyMaterialWithPassphrase(
        keyMaterial: VaultKeyMaterial,
        passphrase: String,
        memoryKb: Int = KeyDerivation.ARGON2_MEMORY_KB,
        iterations: Int = KeyDerivation.ARGON2_ITERATIONS,
        parallelism: Int = KeyDerivation.ARGON2_PARALLELISM
    ): String {
        val salt = KeyDerivation.generateSalt()
        val iv = KeyDerivation.generateRandomBytes(IV_SIZE)
        val passChars = passphrase.toCharArray()
        val kek = try {
            KeyDerivation.deriveArgon2id(passChars, salt, memoryKb, iterations, parallelism)
        } finally {
            passChars.fill('\u0000')
        }
        val plaintext = keyMaterial.serialize()
        return try {
            val encoder = Base64.getEncoder()
            val saltB64 = encoder.encodeToString(salt)
            val ivB64 = encoder.encodeToString(iv)
            val aad = wrapAad(memoryKb, iterations, parallelism, saltB64, ivB64)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(aad)
            val cipherText = cipher.doFinal(plaintext)

            listOf(
                WRAP_PREFIX,
                memoryKb.toString(),
                iterations.toString(),
                parallelism.toString(),
                saltB64,
                ivB64,
                encoder.encodeToString(cipherText)
            ).joinToString(WRAP_SEPARATOR)
        } finally {
            kek.fill(0)
            plaintext.fill(0)
        }
    }

    fun unwrapKeyMaterialWithPassphrase(
        wrappedEnvelope: String,
        passphrase: String
    ): VaultKeyMaterial? {
        val parts = wrappedEnvelope.split(WRAP_SEPARATOR)
        if (parts.size != 7 || parts[0] != WRAP_PREFIX) return null

        val memoryKb = parts[1].toIntOrNull() ?: return null
        val iterations = parts[2].toIntOrNull() ?: return null
        val parallelism = parts[3].toIntOrNull() ?: return null
        val saltB64 = parts[4]
        val ivB64 = parts[5]
        val cipherB64 = parts[6]

        val decoder = Base64.getDecoder()
        val salt = runCatching { decoder.decode(saltB64) }.getOrNull() ?: return null
        val iv = runCatching { decoder.decode(ivB64) }.getOrNull() ?: return null
        val cipherBytes = runCatching { decoder.decode(cipherB64) }.getOrNull() ?: return null
        if (iv.size != IV_SIZE) return null

        val passChars = passphrase.toCharArray()
        val kek = try {
            KeyDerivation.deriveArgon2id(passChars, salt, memoryKb, iterations, parallelism)
        } catch (_: Exception) {
            return null
        } finally {
            passChars.fill('\u0000')
        }

        var decrypted: ByteArray? = null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(wrapAad(memoryKb, iterations, parallelism, saltB64, ivB64))
            decrypted = cipher.doFinal(cipherBytes)
            VaultKeyMaterial.deserialize(decrypted)
        } catch (_: Exception) {
            null
        } finally {
            kek.fill(0)
            decrypted?.fill(0)
        }
    }

    fun encryptField(plainText: String, fieldKey: ByteArray, context: String): String {
        if (plainText.isEmpty()) return ""
        require(fieldKey.size == 32) { "Field key must be 256 bits" }

        val iv = KeyDerivation.generateRandomBytes(IV_SIZE)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(fieldKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD("KunjikaFieldV2|$context".toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

        val encoder = Base64.getEncoder()
        return "$FIELD_PREFIX${encoder.encodeToString(iv)}$FIELD_SEPARATOR${encoder.encodeToString(encrypted)}"
    }

    fun decryptField(encryptedText: String, fieldKey: ByteArray, context: String): String {
        if (encryptedText.isEmpty()) return ""
        require(fieldKey.size == 32) { "Field key must be 256 bits" }
        require(encryptedText.startsWith(FIELD_PREFIX)) { "Not a v2 field ciphertext" }

        val body = encryptedText.removePrefix(FIELD_PREFIX)
        val parts = body.split(FIELD_SEPARATOR)
        require(parts.size == 2) { "Malformed v2 field ciphertext" }

        val decoder = Base64.getDecoder()
        val iv = decoder.decode(parts[0])
        val cipherBytes = decoder.decode(parts[1])

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(fieldKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD("KunjikaFieldV2|$context".toByteArray(Charsets.UTF_8))
        val plainBytes = cipher.doFinal(cipherBytes)
        return try {
            String(plainBytes, Charsets.UTF_8)
        } finally {
            plainBytes.fill(0)
        }
    }

    fun isV2FieldCiphertext(value: String?): Boolean = !value.isNullOrEmpty() && value.startsWith(FIELD_PREFIX)

    private fun wrapAad(
        memoryKb: Int,
        iterations: Int,
        parallelism: Int,
        saltB64: String,
        ivB64: String
    ): ByteArray = "KunjikaVaultKeyV3|$memoryKb|$iterations|$parallelism|$saltB64|$ivB64".toByteArray(Charsets.UTF_8)
}
