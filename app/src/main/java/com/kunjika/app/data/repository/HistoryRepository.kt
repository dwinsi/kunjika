package com.kunjika.app.data.repository

import com.kunjika.app.core.security.KeystoreManager
import com.kunjika.app.core.security.VaultCrypto
import com.kunjika.app.core.security.VaultSession
import com.kunjika.app.data.local.history.PasswordHistoryDao
import com.kunjika.app.data.local.history.PasswordHistoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class DecryptedHistoryItem(
    val id: Long,
    val plaintextPassword: String,
    val type: String,
    val timestamp: Long
)

/**
 * Stores generated password history encrypted with the unlocked Vault field key.
 * When [historyDao] is null (e.g. Duress/Decoy session where the real DB is never opened),
 * history is kept strictly in ephemeral session memory.
 */
class HistoryRepository(private val historyDao: PasswordHistoryDao?) {

    private val decoyHistory = MutableStateFlow<List<DecryptedHistoryItem>>(emptyList())
    private var nextDecoyId = 1L

    val recentHistory: Flow<List<DecryptedHistoryItem>> = if (historyDao != null) {
        historyDao.getRecentHistory()
            .map { list ->
                list.mapNotNull { entity ->
                    val plaintext = decryptHistoryValue(entity.encryptedPassword) ?: return@mapNotNull null
                    DecryptedHistoryItem(
                        id = entity.id,
                        plaintextPassword = plaintext,
                        type = entity.type,
                        timestamp = entity.timestamp
                    )
                }
            }
            .flowOn(Dispatchers.IO)
    } else {
        decoyHistory
    }

    suspend fun addHistory(password: String, type: String) = withContext(Dispatchers.IO) {
        if (historyDao == null) {
            val item = DecryptedHistoryItem(
                id = nextDecoyId++,
                plaintextPassword = password,
                type = type,
                timestamp = System.currentTimeMillis()
            )
            decoyHistory.value = (listOf(item) + decoyHistory.value).take(20)
            return@withContext
        }

        val fieldKey = VaultSession.copyFieldKey() ?: return@withContext
        val encrypted = try {
            VaultCrypto.encryptField(password, fieldKey, CONTEXT_HISTORY)
        } finally {
            fieldKey.fill(0)
        }

        historyDao.insertHistory(
            PasswordHistoryEntity(
                encryptedPassword = encrypted,
                type = type
            )
        )
        historyDao.pruneHistory()
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        if (historyDao == null) {
            decoyHistory.value = emptyList()
            return@withContext
        }
        historyDao.clearHistory()
    }

    private fun decryptHistoryValue(stored: String): String? {
        return try {
            if (VaultCrypto.isV2FieldCiphertext(stored)) {
                val fieldKey = VaultSession.copyFieldKey() ?: return null
                try {
                    VaultCrypto.decryptField(stored, fieldKey, CONTEXT_HISTORY)
                } finally {
                    fieldKey.fill(0)
                }
            } else {
                KeystoreManager.decrypt(stored)
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val CONTEXT_HISTORY = "history"
    }
}
