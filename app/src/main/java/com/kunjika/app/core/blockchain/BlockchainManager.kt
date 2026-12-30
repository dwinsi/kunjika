package com.kunjika.app.core.blockchain

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.kunjika.app.data.local.blockchain.BlockEntity
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * Manages the local signed audit chain, including hashing, signing, and verification.
 */
object BlockchainManager {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "KunjikaIdentityKey"
    private const val SIGN_ALGORITHM = "SHA256withECDSA"

    private fun ensureIdentityKey() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            val keyPairGenerator = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC,
                ANDROID_KEYSTORE
            )
            val parameterSpec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(false) // Audit log should be non-interactive
                .build()

            keyPairGenerator.initialize(parameterSpec)
            keyPairGenerator.generateKeyPair()
        }
    }

    /**
     * Computes the SHA-256 hash of a string, encoded as Base64 without line wraps.
     */
    fun computeHash(data: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(data.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(hashBytes)
    }

    fun computeBlockLinkHash(block: BlockEntity): String {
        return computeHash("${block.previousHash}|${block.contentHash}|${block.action}|${block.timestamp}|${block.signature}")
    }

    /**
     * Signs the block data using the device Android Keystore private key.
     */
    fun signBlock(previousHash: String, contentHash: String, action: String, timestamp: Long): String {
        ensureIdentityKey()
        val dataToSign = "$previousHash|$contentHash|$action|$timestamp"
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val privateKey = (keyStore.getEntry(KEY_ALIAS, null) as KeyStore.PrivateKeyEntry).privateKey

        return Signature.getInstance(SIGN_ALGORITHM).run {
            initSign(privateKey)
            update(dataToSign.toByteArray(Charsets.UTF_8))
            Base64.getEncoder().encodeToString(sign())
        }
    }

    /**
     * Verifies the signature of a block.
     */
    fun verifyBlock(block: BlockEntity): Boolean {
        return try {
            ensureIdentityKey()
            val dataToVerify = "${block.previousHash}|${block.contentHash}|${block.action}|${block.timestamp}"
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val publicKey = keyStore.getCertificate(KEY_ALIAS)?.publicKey ?: return false

            Signature.getInstance(SIGN_ALGORITHM).run {
                initVerify(publicKey)
                update(dataToVerify.toByteArray(Charsets.UTF_8))
                verify(Base64.getDecoder().decode(block.signature))
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Verifies the entire chain integrity using Android Keystore signatures.
     */
    fun verifyChain(blocks: List<BlockEntity>): Boolean {
        return verifyChainWithVerifier(blocks) { verifyBlock(it) }
    }

    /**
     * Pure, JVM-testable chain verification that validates hash linkage and delegates
     * signature verification to [signatureVerifier].
     */
    fun verifyChainWithVerifier(
        blocks: List<BlockEntity>,
        signatureVerifier: (BlockEntity) -> Boolean
    ): Boolean {
        if (blocks.isEmpty()) return true

        var lastHash = "0" // Genesis previous hash
        for (block in blocks) {
            if (block.previousHash != lastHash) return false
            if (!signatureVerifier(block)) return false
            lastHash = computeBlockLinkHash(block)
        }
        return true
    }
}
