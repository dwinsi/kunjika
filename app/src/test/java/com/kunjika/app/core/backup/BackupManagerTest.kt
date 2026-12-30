package com.kunjika.app.core.backup

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kunjika.app.core.security.KeyDerivation
import com.kunjika.app.data.repository.DecryptedPasswordItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class BackupManagerTest {

    private val sampleItems = listOf(
        DecryptedPasswordItem(
            id = 1L,
            title = "GitHub",
            username = "ashwin@example.com",
            plaintextPassword = "G!tHub#2026StrongPass",
            websiteUrl = "https://github.com",
            category = "Work",
            notes = "SSH recovery codes stored safely",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_100_000L,
            isFavorite = true,
            expiryDays = 90,
            totpSecret = "JBSWY3DPEHPK3PXP",
            isHighSecurity = true
        ),
        DecryptedPasswordItem(
            id = 2L,
            title = "Bank",
            username = "user99",
            plaintextPassword = "B@nk!Secure998877",
            websiteUrl = "https://bank.example",
            category = "Finance",
            notes = "",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_200_000L,
            isFavorite = false,
            expiryDays = 0,
            totpSecret = null,
            isHighSecurity = false
        )
    )

    @Test
    fun `argon2id v3 export and import preserves all credential fields`() {
        val backupJson = BackupManager.exportEncryptedBackup(
            passwords = sampleItems,
            backupPassphrase = "StrongBackupPassphrase#2026",
            argon2MemoryKb = 4096,
            argon2Iterations = 2,
            argon2Parallelism = 1
        )

        val root = JsonParser.parseString(backupJson).asJsonObject
        assertEquals(3, root.get("formatVersion").asInt)
        assertEquals("argon2id", root.get("kdf").asString)

        val restored = BackupManager.importEncryptedBackup(backupJson, "StrongBackupPassphrase#2026")
        assertEquals(sampleItems.size, restored.size)
        assertEquals(sampleItems[0], restored[0])
        assertEquals(sampleItems[1], restored[1])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `export rejects passphrases shorter than 12 characters`() {
        BackupManager.exportEncryptedBackup(sampleItems, "short123456")
    }

    @Test
    fun `import fails on wrong passphrase or tampered AAD parameters`() {
        val backupJson = BackupManager.exportEncryptedBackup(
            passwords = sampleItems,
            backupPassphrase = "CorrectBackupPassphrase#2026",
            argon2MemoryKb = 4096,
            argon2Iterations = 2,
            argon2Parallelism = 1
        )

        var wrongPassFailed = false
        try {
            BackupManager.importEncryptedBackup(backupJson, "WrongBackupPassphrase#2026")
        } catch (_: Exception) {
            wrongPassFailed = true
        }
        assertTrue(wrongPassFailed)

        // Tamper with argon2Iterations in JSON header (must break GCM AAD)
        val tampered = JsonParser.parseString(backupJson).asJsonObject.apply {
            addProperty("argon2Iterations", 3)
        }.toString()
        var tamperFailed = false
        try {
            BackupManager.importEncryptedBackup(tampered, "CorrectBackupPassphrase#2026")
        } catch (_: Exception) {
            tamperFailed = true
        }
        assertTrue(tamperFailed)
    }

    @Test
    fun `import remains backward compatible with legacy v2 PBKDF2 backups`() {
        val passphrase = "LegacyBackupPassphrase123!"
        val salt = KeyDerivation.generateRandomBytes(16)
        val iv = KeyDerivation.generateRandomBytes(12)
        val iterations = 65_536
        val saltB64 = Base64.getEncoder().encodeToString(salt)
        val ivB64 = Base64.getEncoder().encodeToString(iv)

        val payload = JsonObject().apply {
            addProperty("version", 2)
            add("items", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("id", 7L)
                    addProperty("title", "Legacy Entry")
                    addProperty("username", "legacy@example.com")
                    addProperty("plaintextPassword", "LegacyPass#99")
                    addProperty("websiteUrl", "https://legacy.example")
                    addProperty("category", "Personal")
                    addProperty("notes", "migrated note")
                    addProperty("isHighSecurity", true)
                })
            })
        }.toString()

        val key = KeyDerivation.derivePbkdf2(passphrase.toCharArray(), salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD("KunjikaBackupV2|$iterations|$saltB64|$ivB64".toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))

        val legacyBackupJson = JsonObject().apply {
            addProperty("kdfIterations", iterations)
            addProperty("salt", saltB64)
            addProperty("iv", ivB64)
            addProperty("data", Base64.getEncoder().encodeToString(encrypted))
        }.toString()

        val restored = BackupManager.importEncryptedBackup(legacyBackupJson, passphrase)
        assertEquals(1, restored.size)
        assertEquals("Legacy Entry", restored[0].title)
        assertEquals("LegacyPass#99", restored[0].plaintextPassword)
        assertEquals("migrated note", restored[0].notes)
        assertTrue(restored[0].isHighSecurity)
    }
}
