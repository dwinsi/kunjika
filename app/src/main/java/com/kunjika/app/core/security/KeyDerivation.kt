package com.kunjika.app.core.security

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Cryptographic key derivation utilities.
 *
 * Uses Argon2id (OWASP-recommended memory-hard KDF) for all new PINs, passphrases,
 * vault key wrapping, and encrypted backups, while retaining PBKDF2-HMAC-SHA-256
 * verification for transparent migration of legacy data.
 */
object KeyDerivation {
    const val ARGON2_MEMORY_KB = 19_456 // 19 MiB (OWASP interactive baseline)
    const val ARGON2_ITERATIONS = 3
    const val ARGON2_PARALLELISM = 1
    const val KEY_LENGTH_BYTES = 32
    const val SALT_LENGTH_BYTES = 16

    const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    const val PBKDF2_CURRENT_ITERATIONS = 600_000
    const val PBKDF2_LEGACY_PIN_ITERATIONS = 100_000
    const val PBKDF2_LEGACY_BACKUP_ITERATIONS = 65_536

    private val secureRandom = SecureRandom()

    fun generateRandomBytes(length: Int): ByteArray {
        return ByteArray(length).also { secureRandom.nextBytes(it) }
    }

    fun generateSalt(): ByteArray = generateRandomBytes(SALT_LENGTH_BYTES)

    /**
     * Derives a 256-bit key using Argon2id (version 1.3).
     */
    fun deriveArgon2id(
        secret: CharArray,
        salt: ByteArray,
        memoryKb: Int = ARGON2_MEMORY_KB,
        iterations: Int = ARGON2_ITERATIONS,
        parallelism: Int = ARGON2_PARALLELISM,
        outputLength: Int = KEY_LENGTH_BYTES
    ): ByteArray {
        require(salt.size >= 8) { "Salt must be at least 8 bytes" }
        require(memoryKb in 1024..262_144) { "Argon2 memory out of safe bounds" }
        require(iterations in 1..20) { "Argon2 iterations out of safe bounds" }
        require(parallelism in 1..8) { "Argon2 parallelism out of safe bounds" }

        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withSalt(salt)
            .withMemoryAsKB(memoryKb)
            .withIterations(iterations)
            .withParallelism(parallelism)
            .build()

        val generator = Argon2BytesGenerator()
        generator.init(params)

        val secretCopy = secret.copyOf()
        val output = ByteArray(outputLength)
        return try {
            generator.generateBytes(secretCopy, output)
            output
        } finally {
            secretCopy.fill('\u0000')
        }
    }

    /**
     * Legacy PBKDF2-HMAC-SHA-256 key derivation for migrating existing hashes and backups.
     */
    fun derivePbkdf2(
        secret: CharArray,
        salt: ByteArray,
        iterations: Int = PBKDF2_CURRENT_ITERATIONS,
        outputLengthBytes: Int = KEY_LENGTH_BYTES
    ): ByteArray {
        val secretCopy = secret.copyOf()
        val spec = PBEKeySpec(secretCopy, salt, iterations, outputLengthBytes * 8)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            secretCopy.fill('\u0000')
        }
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
