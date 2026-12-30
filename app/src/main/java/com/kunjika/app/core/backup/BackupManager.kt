package com.kunjika.app.core.backup

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kunjika.app.core.security.KeyDerivation
import com.kunjika.app.data.repository.DecryptedPasswordItem
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object BackupManager {
    private const val KDF_ARGON2ID = "argon2id"
    private const val PBKDF2_ITERATIONS = KeyDerivation.PBKDF2_CURRENT_ITERATIONS
    private const val LEGACY_PBKDF2_ITERATIONS = KeyDerivation.PBKDF2_LEGACY_BACKUP_ITERATIONS
    private const val SALT_LENGTH = 16
    private const val IV_LENGTH = 12
    private const val GCM_TAG_LENGTH = 128

    fun exportEncryptedBackup(
        passwords: List<DecryptedPasswordItem>,
        backupPassphrase: String,
        argon2MemoryKb: Int = KeyDerivation.ARGON2_MEMORY_KB,
        argon2Iterations: Int = KeyDerivation.ARGON2_ITERATIONS,
        argon2Parallelism: Int = KeyDerivation.ARGON2_PARALLELISM
    ): String {
        require(backupPassphrase.length >= 12) { "Backup passphrase must be at least 12 characters" }
        val rootJson = JsonObject().apply {
            addProperty("version", 3)
            addProperty("exportedAt", System.currentTimeMillis())
        }

        val array = JsonArray()
        for (item in passwords) {
            val obj = JsonObject().apply {
                addProperty("id", item.id)
                addProperty("title", item.title)
                addProperty("username", item.username)
                addProperty("plaintextPassword", item.plaintextPassword)
                addProperty("websiteUrl", item.websiteUrl)
                addProperty("category", item.category)
                addProperty("notes", item.notes)
                addProperty("createdAt", item.createdAt)
                addProperty("updatedAt", item.updatedAt)
                addProperty("isFavorite", item.isFavorite)
                addProperty("expiryDays", item.expiryDays)
                addProperty("totpSecret", item.totpSecret ?: "")
                addProperty("isHighSecurity", item.isHighSecurity)
            }
            array.add(obj)
        }
        rootJson.add("items", array)

        val plainBytes = rootJson.toString().toByteArray(Charsets.UTF_8)
        val salt = KeyDerivation.generateRandomBytes(SALT_LENGTH)
        val iv = KeyDerivation.generateRandomBytes(IV_LENGTH)

        val passwordChars = backupPassphrase.toCharArray()
        val keyBytes = try {
            KeyDerivation.deriveArgon2id(
                secret = passwordChars,
                salt = salt,
                memoryKb = argon2MemoryKb,
                iterations = argon2Iterations,
                parallelism = argon2Parallelism
            )
        } finally {
            passwordChars.fill('\u0000')
        }

        return try {
            val encoder = Base64.getEncoder()
            val saltB64 = encoder.encodeToString(salt)
            val ivB64 = encoder.encodeToString(iv)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_LENGTH, iv))
            cipher.updateAAD(backupAadV3(argon2MemoryKb, argon2Iterations, argon2Parallelism, saltB64, ivB64))
            val cipherBytes = cipher.doFinal(plainBytes)

            JsonObject().apply {
                addProperty("formatVersion", 3)
                addProperty("kdf", KDF_ARGON2ID)
                addProperty("argon2MemoryKb", argon2MemoryKb)
                addProperty("argon2Iterations", argon2Iterations)
                addProperty("argon2Parallelism", argon2Parallelism)
                addProperty("salt", saltB64)
                addProperty("iv", ivB64)
                addProperty("data", encoder.encodeToString(cipherBytes))
            }.toString()
        } finally {
            keyBytes.fill(0)
            plainBytes.fill(0)
        }
    }

    fun importEncryptedBackup(encryptedBackupJson: String, backupPassphrase: String): List<DecryptedPasswordItem> {
        val root = JsonParser.parseString(encryptedBackupJson).asJsonObject
        val decoder = Base64.getDecoder()
        val saltB64 = root.get("salt").asString
        val ivB64 = root.get("iv").asString
        val salt = decoder.decode(saltB64)
        val iv = decoder.decode(ivB64)
        val cipherBytes = decoder.decode(root.get("data").asString)

        val kdf = root.optString("kdf", "pbkdf2")
        val passwordChars = backupPassphrase.toCharArray()
        val keyBytes: ByteArray
        val aad: ByteArray?

        try {
            if (kdf == KDF_ARGON2ID) {
                val memoryKb = root.get("argon2MemoryKb").asInt
                val iterations = root.get("argon2Iterations").asInt
                val parallelism = root.get("argon2Parallelism").asInt
                keyBytes = KeyDerivation.deriveArgon2id(
                    secret = passwordChars,
                    salt = salt,
                    memoryKb = memoryKb,
                    iterations = iterations,
                    parallelism = parallelism
                )
                aad = backupAadV3(memoryKb, iterations, parallelism, saltB64, ivB64)
            } else {
                val hasKdfIterations = root.has("kdfIterations")
                val iterations = if (hasKdfIterations) root.get("kdfIterations").asInt else LEGACY_PBKDF2_ITERATIONS
                require(iterations in LEGACY_PBKDF2_ITERATIONS..PBKDF2_ITERATIONS) { "Unsupported KDF work factor" }
                keyBytes = KeyDerivation.derivePbkdf2(passwordChars, salt, iterations)
                aad = if (hasKdfIterations) backupAadV2(iterations, saltB64, ivB64) else null
            }
        } finally {
            passwordChars.fill('\u0000')
        }

        val decryptedBytes = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_LENGTH, iv))
            if (aad != null) cipher.updateAAD(aad)
            cipher.doFinal(cipherBytes)
        } finally {
            keyBytes.fill(0)
        }

        val decryptedJson = try {
            String(decryptedBytes, Charsets.UTF_8)
        } finally {
            decryptedBytes.fill(0)
        }

        val dataRoot = JsonParser.parseString(decryptedJson).asJsonObject
        val itemsArray = dataRoot.getAsJsonArray("items")
        val list = mutableListOf<DecryptedPasswordItem>()

        for (element in itemsArray) {
            val obj = element.asJsonObject
            val passwordText = if (obj.has("plaintextPassword")) {
                obj.optString("plaintextPassword", "")
            } else {
                obj.optString("encryptedPassword", "")
            }
            list.add(
                DecryptedPasswordItem(
                    id = obj.optLong("id", 0L),
                    title = obj.get("title").asString,
                    username = obj.optString("username", ""),
                    plaintextPassword = passwordText,
                    websiteUrl = obj.optString("websiteUrl", ""),
                    category = obj.optString("category", "Personal"),
                    notes = obj.optString("notes", ""),
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                    isFavorite = obj.optBoolean("isFavorite", false),
                    expiryDays = obj.optInt("expiryDays", 0),
                    totpSecret = obj.optString("totpSecret", "").ifEmpty { null },
                    isHighSecurity = obj.optBoolean("isHighSecurity", false)
                )
            )
        }

        return list
    }

    private fun JsonObject.optString(key: String, default: String): String =
        if (has(key) && !get(key).isJsonNull) get(key).asString else default

    private fun JsonObject.optLong(key: String, default: Long): Long =
        if (has(key) && !get(key).isJsonNull) get(key).asLong else default

    private fun JsonObject.optInt(key: String, default: Int): Int =
        if (has(key) && !get(key).isJsonNull) get(key).asInt else default

    private fun JsonObject.optBoolean(key: String, default: Boolean): Boolean =
        if (has(key) && !get(key).isJsonNull) get(key).asBoolean else default

    private fun backupAadV2(iterations: Int, saltB64: String, ivB64: String): ByteArray =
        "KunjikaBackupV2|$iterations|$saltB64|$ivB64".toByteArray(Charsets.UTF_8)

    private fun backupAadV3(
        memoryKb: Int,
        iterations: Int,
        parallelism: Int,
        saltB64: String,
        ivB64: String
    ): ByteArray = "KunjikaBackupV3|$memoryKb|$iterations|$parallelism|$saltB64|$ivB64".toByteArray(Charsets.UTF_8)
}
