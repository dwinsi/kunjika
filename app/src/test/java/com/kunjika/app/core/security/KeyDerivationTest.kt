package com.kunjika.app.core.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyDerivationTest {

    @Test
    fun `argon2id produces deterministic 256-bit key for same secret and salt`() {
        val salt = ByteArray(16) { it.toByte() }
        val key1 = KeyDerivation.deriveArgon2id(
            secret = "CorrectHorseBatteryStaple!".toCharArray(),
            salt = salt,
            memoryKb = 4096,
            iterations = 2,
            parallelism = 1
        )
        val key2 = KeyDerivation.deriveArgon2id(
            secret = "CorrectHorseBatteryStaple!".toCharArray(),
            salt = salt,
            memoryKb = 4096,
            iterations = 2,
            parallelism = 1
        )

        assertEquals(32, key1.size)
        assertArrayEquals(key1, key2)
    }

    @Test
    fun `argon2id produces different keys for different salts or secrets`() {
        val saltA = ByteArray(16) { 1 }
        val saltB = ByteArray(16) { 2 }

        val keyA = KeyDerivation.deriveArgon2id("my-secret-pin".toCharArray(), saltA, memoryKb = 4096, iterations = 2)
        val keyB = KeyDerivation.deriveArgon2id("my-secret-pin".toCharArray(), saltB, memoryKb = 4096, iterations = 2)
        val keyC = KeyDerivation.deriveArgon2id("other-secret!".toCharArray(), saltA, memoryKb = 4096, iterations = 2)

        assertFalse(keyA.contentEquals(keyB))
        assertFalse(keyA.contentEquals(keyC))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `argon2id rejects out-of-bounds memory parameters`() {
        KeyDerivation.deriveArgon2id("secret123".toCharArray(), ByteArray(16), memoryKb = 128)
    }

    @Test
    fun `pbkdf2 legacy derivation works and constantTimeEquals compares safely`() {
        val salt = ByteArray(16) { (it + 7).toByte() }
        val k1 = KeyDerivation.derivePbkdf2("123456".toCharArray(), salt, iterations = 10_000)
        val k2 = KeyDerivation.derivePbkdf2("123456".toCharArray(), salt, iterations = 10_000)
        val k3 = KeyDerivation.derivePbkdf2("654321".toCharArray(), salt, iterations = 10_000)

        assertTrue(KeyDerivation.constantTimeEquals(k1, k2))
        assertFalse(KeyDerivation.constantTimeEquals(k1, k3))
        assertTrue(KeyDerivation.constantTimeEquals("abc123", "abc123"))
        assertFalse(KeyDerivation.constantTimeEquals("abc123", "abc124"))
    }
}
