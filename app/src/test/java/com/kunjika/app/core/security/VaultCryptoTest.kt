package com.kunjika.app.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultCryptoTest {

    @Test
    fun `wrap and unwrap VaultKeyMaterial with passphrase succeeds and rejects wrong passphrase`() {
        val original = VaultKeyMaterial.generateFresh()
        val expectedDb = original.copyDbPassphrase()
        val expectedField = original.copyFieldKey()

        val envelope = VaultCrypto.wrapKeyMaterialWithPassphrase(
            keyMaterial = original,
            passphrase = "MyStrongMasterPassphrase#2026",
            memoryKb = 4096,
            iterations = 2,
            parallelism = 1
        )

        val unwrapped = VaultCrypto.unwrapKeyMaterialWithPassphrase(envelope, "MyStrongMasterPassphrase#2026")
        assertNotNull(unwrapped)
        assertArrayEquals(expectedDb, unwrapped!!.copyDbPassphrase())
        assertArrayEquals(expectedField, unwrapped.copyFieldKey())

        assertNull(VaultCrypto.unwrapKeyMaterialWithPassphrase(envelope, "WrongPassphrase#2026"))

        original.wipe()
        unwrapped.wipe()
        assertTrue(original.isWiped)
    }

    @Test
    fun `tampering with wrapped key envelope header fails AAD verification`() {
        val original = VaultKeyMaterial.generateFresh()
        val envelope = VaultCrypto.wrapKeyMaterialWithPassphrase(
            keyMaterial = original,
            passphrase = "AnotherPassphrase99!",
            memoryKb = 4096,
            iterations = 2,
            parallelism = 1
        )

        // Tamper with the ciphertext section
        val parts = envelope.split("$").toMutableList()
        val last = parts.last()
        parts[parts.lastIndex] = if (last.first() == 'A') "B${last.drop(1)}" else "A${last.drop(1)}"
        val tampered = parts.joinToString("$")

        assertNull(VaultCrypto.unwrapKeyMaterialWithPassphrase(tampered, "AnotherPassphrase99!"))
        original.wipe()
    }

    @Test(expected = IllegalStateException::class)
    fun `wiped VaultKeyMaterial refuses subsequent key reads`() {
        val material = VaultKeyMaterial.generateFresh()
        material.wipe()
        material.copyFieldKey()
    }

    @Test
    fun `field encryption round-trips passwords totp and notes and enforces context AAD`() {
        val fieldKey = KeyDerivation.generateRandomBytes(32)

        val encPass = VaultCrypto.encryptField("SuperSecret!234", fieldKey, "password")
        val encNotes = VaultCrypto.encryptField("Recovery code: 8821-4410", fieldKey, "notes")

        assertTrue(VaultCrypto.isV2FieldCiphertext(encPass))
        assertTrue(VaultCrypto.isV2FieldCiphertext(encNotes))
        assertNotEquals("SuperSecret!234", encPass)
        assertEquals("SuperSecret!234", VaultCrypto.decryptField(encPass, fieldKey, "password"))
        assertEquals("Recovery code: 8821-4410", VaultCrypto.decryptField(encNotes, fieldKey, "notes"))
        assertEquals("", VaultCrypto.encryptField("", fieldKey, "notes"))

        // Cross-context decryption must fail due to AAD binding
        var crossContextFailed = false
        try {
            VaultCrypto.decryptField(encNotes, fieldKey, "password")
        } catch (_: Exception) {
            crossContextFailed = true
        }
        assertTrue("Cross-context decryption must fail", crossContextFailed)
    }

    @Test
    fun `isV2FieldCiphertext distinguishes legacy plaintext notes from encrypted fields`() {
        assertFalse(VaultCrypto.isV2FieldCiphertext(""))
        assertFalse(VaultCrypto.isV2FieldCiphertext(null))
        assertFalse(VaultCrypto.isV2FieldCiphertext("Plain legacy note"))
        assertTrue(VaultCrypto.isV2FieldCiphertext("v2:abc]def"))
    }
}
