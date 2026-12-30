package com.kunjika.app.data.repository

import com.kunjika.app.core.blockchain.BlockchainManager
import com.kunjika.app.core.security.KeystoreManager
import com.kunjika.app.core.security.VaultCrypto
import com.kunjika.app.core.security.VaultSession
import com.kunjika.app.core.util.KLog
import com.kunjika.app.data.local.PasswordDao
import com.kunjika.app.data.local.PasswordEntity
import com.kunjika.app.data.local.blockchain.BlockDao
import com.kunjika.app.data.local.blockchain.BlockEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Base64

data class DecryptedPasswordItem(
    val id: Long,
    val title: String,
    val username: String,
    val plaintextPassword: String,
    val websiteUrl: String,
    val category: String,
    val notes: String,
    val createdAt: Long,
    val updatedAt: Long,
    val isFavorite: Boolean,
    val expiryDays: Int,
    val totpSecret: String? = null,
    val isHighSecurity: Boolean = false
)

class PasswordRepository(
    private val passwordDao: PasswordDao,
    private val blockDao: BlockDao
) {

    fun getAllBlocks(): Flow<List<BlockEntity>> = blockDao.getAllBlocks()

    suspend fun verifyIntegrity(): Boolean = withContext(Dispatchers.IO) {
        val blocks = blockDao.getAllBlocks().first()
        BlockchainManager.verifyChain(blocks)
    }

    private fun computeHmacMetadata(data: String): String {
        val mac = KeystoreManager.hmacVaultMetadata(data.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(mac)
    }

    private suspend fun appendSignedBlock(action: String, metadata: String) {
        val latestBlock = blockDao.getLatestBlock()
        val previousHash = latestBlock?.let { BlockchainManager.computeBlockLinkHash(it) } ?: "0"
        val contentHash = computeHmacMetadata(metadata)
        val timestamp = System.currentTimeMillis()
        val signature = BlockchainManager.signBlock(previousHash, contentHash, action, timestamp)

        blockDao.insertBlock(
            BlockEntity(
                previousHash = previousHash,
                contentHash = contentHash,
                action = action,
                timestamp = timestamp,
                signature = signature
            )
        )
    }

    private suspend fun recordBlock(action: String, entity: PasswordEntity) {
        appendSignedBlock(action, entity.toString())
    }

    suspend fun recordExportBlock(action: String, itemId: Long, title: String) = withContext(Dispatchers.IO) {
        appendSignedBlock(action, "ITEM_ID:$itemId|TITLE:$title|TIMESTAMP:${System.currentTimeMillis()}")
    }

    suspend fun recordPinChangeBlock() = withContext(Dispatchers.IO) {
        appendSignedBlock("PIN_CHANGE", "ACTION:PIN_CHANGE|TIMESTAMP:${System.currentTimeMillis()}")
    }

    suspend fun recordImportBlock(source: String, itemCount: Int) = withContext(Dispatchers.IO) {
        appendSignedBlock("VAULT_IMPORT", "ACTION:VAULT_IMPORT|SOURCE:$source|ITEMS:$itemCount|TIMESTAMP:${System.currentTimeMillis()}")
    }

    suspend fun recordExportBackupBlock(format: String, itemCount: Int) = withContext(Dispatchers.IO) {
        appendSignedBlock("VAULT_EXPORT", "ACTION:VAULT_EXPORT|FORMAT:$format|ITEMS:$itemCount|TIMESTAMP:${System.currentTimeMillis()}")
    }

    suspend fun recordBiometricToggleBlock(enabled: Boolean) = withContext(Dispatchers.IO) {
        appendSignedBlock("BIOMETRIC_TOGGLE", "ACTION:BIOMETRIC_TOGGLE|ENABLED:$enabled|TIMESTAMP:${System.currentTimeMillis()}")
    }

    suspend fun recordPinCreateBlock() = withContext(Dispatchers.IO) {
        appendSignedBlock("PIN_CREATE", "ACTION:PIN_CREATE|GENESIS_SETUP|TIMESTAMP:${System.currentTimeMillis()}")
    }

    fun getAllPasswords(): Flow<List<DecryptedPasswordItem>> {
        return passwordDao.getAllPasswords().map { list ->
            list.map { entity -> entity.toDecrypted() }
        }.flowOn(Dispatchers.IO)
    }

    fun getPasswordsByCategory(category: String): Flow<List<DecryptedPasswordItem>> {
        return if (category == "All") {
            getAllPasswords()
        } else {
            passwordDao.getPasswordsByCategory(category).map { list ->
                list.map { entity -> entity.toDecrypted() }
            }.flowOn(Dispatchers.IO)
        }
    }

    fun searchPasswords(query: String): Flow<List<DecryptedPasswordItem>> {
        return passwordDao.searchPasswords(query).map { list ->
            list.map { entity -> entity.toDecrypted() }
        }.flowOn(Dispatchers.IO)
    }

    suspend fun getPasswordById(id: Long): DecryptedPasswordItem? = withContext(Dispatchers.IO) {
        passwordDao.getPasswordById(id)?.toDecrypted()
    }

    suspend fun getPasswordsByDomain(domain: String): List<DecryptedPasswordItem> = withContext(Dispatchers.IO) {
        val requestedHost = canonicalHost(domain) ?: return@withContext emptyList()
        passwordDao.getAllPasswordsSync()
            .filter { matchDomainHost(it.websiteUrl, requestedHost) }
            .map { it.toDecrypted() }
    }

    suspend fun getPasswordsForAutofill(
        webDomain: String?,
        packageName: String?
    ): List<DecryptedPasswordItem> = withContext(Dispatchers.IO) {
        val all = passwordDao.getAllPasswordsSync()
        val matched = matchAutofillEntities(all, webDomain, packageName)
        matched.map { it.toDecrypted() }
    }

    suspend fun savePassword(
        id: Long = 0L,
        title: String,
        username: String,
        plainPassword: String,
        websiteUrl: String,
        category: String,
        notes: String,
        isFavorite: Boolean = false,
        expiryDays: Int = 0,
        totpSecret: String? = null,
        isHighSecurity: Boolean = false
    ): Long = withContext(Dispatchers.IO) {
        val encryptedPassword = encryptSecret(plainPassword, CONTEXT_PASSWORD)
        val encryptedTotp = if (totpSecret.isNullOrEmpty()) null else encryptSecret(totpSecret, CONTEXT_TOTP)
        val encryptedNotes = if (notes.isEmpty()) "" else encryptSecret(notes, CONTEXT_NOTES)

        val entity = PasswordEntity(
            id = id,
            title = title,
            username = username,
            encryptedPassword = encryptedPassword,
            websiteUrl = websiteUrl,
            category = category,
            notes = encryptedNotes,
            createdAt = if (id == 0L) System.currentTimeMillis() else (passwordDao.getPasswordById(id)?.createdAt ?: System.currentTimeMillis()),
            updatedAt = System.currentTimeMillis(),
            isFavorite = isFavorite,
            expiryDays = expiryDays,
            totpSecret = encryptedTotp,
            isHighSecurity = isHighSecurity
        )
        val rowId = passwordDao.insertPassword(entity)
        val finalId = if (id == 0L) rowId else id
        val savedEntity = passwordDao.getPasswordById(finalId)
        if (savedEntity != null) {
            recordBlock(if (id == 0L) "CREATE" else "UPDATE", savedEntity)
        }
        rowId
    }

    suspend fun toggleFavorite(item: DecryptedPasswordItem) = withContext(Dispatchers.IO) {
        val entity = passwordDao.getPasswordById(item.id) ?: return@withContext
        val updated = entity.copy(isFavorite = !entity.isFavorite, updatedAt = System.currentTimeMillis())
        passwordDao.updatePassword(updated)
        recordBlock("UPDATE", updated)
    }

    suspend fun deletePassword(id: Long) = withContext(Dispatchers.IO) {
        val entity = passwordDao.getPasswordById(id)
        if (entity != null) {
            passwordDao.deletePasswordById(id)
            recordBlock("DELETE", entity)
        }
    }

    suspend fun importBackupItems(items: List<DecryptedPasswordItem>) = withContext(Dispatchers.IO) {
        val entities = items.map { item ->
            val encryptedPassword = encryptSecret(item.plaintextPassword, CONTEXT_PASSWORD)
            val encryptedTotp = if (item.totpSecret.isNullOrEmpty()) null else encryptSecret(item.totpSecret, CONTEXT_TOTP)
            val encryptedNotes = if (item.notes.isEmpty()) "" else encryptSecret(item.notes, CONTEXT_NOTES)
            PasswordEntity(
                id = 0L,
                title = item.title,
                username = item.username,
                encryptedPassword = encryptedPassword,
                websiteUrl = item.websiteUrl,
                category = item.category,
                notes = encryptedNotes,
                createdAt = item.createdAt,
                updatedAt = System.currentTimeMillis(),
                isFavorite = item.isFavorite,
                expiryDays = item.expiryDays,
                totpSecret = encryptedTotp,
                isHighSecurity = item.isHighSecurity
            )
        }
        passwordDao.insertPasswords(entities)
        recordImportBlock("PORTABLE_BACKUP", entities.size)
    }

    private fun encryptSecret(plainText: String, context: String): String {
        if (plainText.isEmpty()) return ""
        val fieldKey = VaultSession.copyFieldKey()
        return if (fieldKey != null) {
            try {
                VaultCrypto.encryptField(plainText, fieldKey, context)
            } finally {
                fieldKey.fill(0)
            }
        } else {
            throw IllegalStateException("Cannot encrypt secret without an unlocked Master vault session")
        }
    }

    private fun decryptSecret(stored: String, context: String, allowLegacyPlaintext: Boolean): String {
        if (stored.isEmpty()) return ""
        if (VaultCrypto.isV2FieldCiphertext(stored)) {
            val fieldKey = VaultSession.copyFieldKey()
                ?: throw IllegalStateException("Vault field key unavailable")
            return try {
                VaultCrypto.decryptField(stored, fieldKey, context)
            } finally {
                fieldKey.fill(0)
            }
        }
        // Legacy v1/v1.9 Keystore-encrypted format ("iv]ciphertext")
        if (stored.contains("]")) {
            return KeystoreManager.decrypt(stored)
        }
        return if (allowLegacyPlaintext) stored else throw IllegalArgumentException("Unrecognized ciphertext format")
    }

    private fun PasswordEntity.toDecrypted(): DecryptedPasswordItem {
        val decryptedTotp = try {
            if (totpSecret.isNullOrEmpty()) null
            else decryptSecret(totpSecret, CONTEXT_TOTP, allowLegacyPlaintext = true)
        } catch (e: Exception) {
            KLog.w("Failed to decrypt TOTP secret for password ID $id: ${e.message}")
            null
        }

        val decryptedPassword = try {
            decryptSecret(encryptedPassword, CONTEXT_PASSWORD, allowLegacyPlaintext = false)
        } catch (e: Exception) {
            KLog.e("Failed to decrypt password for ID $id", e)
            "[Decryption Error]"
        }

        val decryptedNotes = try {
            if (notes.isEmpty()) ""
            else decryptSecret(notes, CONTEXT_NOTES, allowLegacyPlaintext = true)
        } catch (e: Exception) {
            KLog.w("Failed to decrypt notes for password ID $id: ${e.message}")
            ""
        }

        return DecryptedPasswordItem(
            id = id,
            title = title,
            username = username,
            plaintextPassword = decryptedPassword,
            websiteUrl = websiteUrl,
            category = category,
            notes = decryptedNotes,
            createdAt = createdAt,
            updatedAt = updatedAt,
            isFavorite = isFavorite,
            expiryDays = expiryDays,
            totpSecret = decryptedTotp,
            isHighSecurity = isHighSecurity
        )
    }

    companion object {
        private const val CONTEXT_PASSWORD = "password"
        private const val CONTEXT_TOTP = "totp"
        private const val CONTEXT_NOTES = "notes"

        private val GENERIC_PACKAGE_SEGMENTS = setOf(
            "com", "org", "net", "io", "co", "app", "android", "mobile", "client",
            "mediaclient", "lite", "pro", "free", "beta", "dev", "www", "m", "in", "uk", "us"
        )

        internal fun canonicalHost(value: String): String? {
            if (value.isBlank()) return null
            if (value.startsWith("androidapp://", ignoreCase = true)) return null
            return try {
                val candidate = if (value.contains("://")) value else "https://$value"
                val host = java.net.URI(candidate).host?.trimEnd('.')?.lowercase(java.util.Locale.ROOT) ?: return null
                java.net.IDN.toASCII(host).removePrefix("www.")
            } catch (_: Exception) {
                null
            }
        }

        internal fun matchDomainHost(storedUrl: String, requestedHost: String): Boolean {
            val storedHost = canonicalHost(storedUrl) ?: return false
            return storedHost == requestedHost ||
                storedHost.endsWith(".$requestedHost") ||
                requestedHost.endsWith(".$storedHost")
        }

        internal fun extractPackageTokens(packageName: String): Set<String> {
            return packageName.lowercase(java.util.Locale.ROOT)
                .split(".")
                .filter { it.length >= 3 && it !in GENERIC_PACKAGE_SEGMENTS }
                .toSet()
        }

        internal fun matchAutofillEntities(
            entities: List<PasswordEntity>,
            webDomain: String?,
            packageName: String?
        ): List<PasswordEntity> {
            val requestedHost = webDomain?.let { canonicalHost(it) }
            if (requestedHost != null) {
                return entities.filter { matchDomainHost(it.websiteUrl, requestedHost) }
            }

            val pkg = packageName?.trim()?.lowercase(java.util.Locale.ROOT)?.takeIf { it.isNotEmpty() }
                ?: return emptyList()
            val androidAppUri = "androidapp://$pkg"
            val exactPackageMatches = entities.filter {
                it.websiteUrl.equals(androidAppUri, ignoreCase = true) ||
                    it.websiteUrl.equals(pkg, ignoreCase = true)
            }
            if (exactPackageMatches.isNotEmpty()) return exactPackageMatches

            val tokens = extractPackageTokens(pkg)
            if (tokens.isEmpty()) return emptyList()

            return entities.filter { entity ->
                val storedHost = canonicalHost(entity.websiteUrl)
                val hostLabels = storedHost?.split(".")?.filter { it.length >= 3 && it !in GENERIC_PACKAGE_SEGMENTS }?.toSet() ?: emptySet()
                val titleNormalized = entity.title.lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
                tokens.any { token ->
                    token in hostLabels || titleNormalized == token
                }
            }
        }
    }
}
