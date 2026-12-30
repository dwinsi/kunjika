package com.kunjika.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kunjika.app.core.generator.PasswordStrength
import com.kunjika.app.core.generator.PasswordStrengthEvaluator
import com.kunjika.app.core.qr.QrEncryptionManager
import com.kunjika.app.core.qr.QrSyncPayload
import com.kunjika.app.data.local.blockchain.BlockEntity
import com.kunjika.app.data.repository.DecryptedPasswordItem
import com.kunjika.app.data.repository.PasswordRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SecurityAuditSummary(
    val totalPasswords: Int = 0,
    val securityScore: Int = 100,
    val weakPasswords: List<DecryptedPasswordItem> = emptyList(),
    val reusedPasswords: List<DecryptedPasswordItem> = emptyList(),
    val oldPasswords: List<DecryptedPasswordItem> = emptyList(),
    val expiredPasswords: List<DecryptedPasswordItem> = emptyList(),
    val totpCount: Int = 0,
    val noTotpPasswords: List<DecryptedPasswordItem> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class VaultViewModel(initialRepository: PasswordRepository? = null) : ViewModel() {

    val categories = listOf("All", "Personal", "Work", "Finance", "Social", "Streaming", "Other")

    private val repositoryFlow = MutableStateFlow<PasswordRepository?>(initialRepository)

    private val _selectedCategory = MutableStateFlow("All")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isVaultUnlocked = MutableStateFlow(false)
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

    private val _isDecoyVault = MutableStateFlow(false)
    val isDecoyVault: StateFlow<Boolean> = _isDecoyVault.asStateFlow()

    private var nextDecoyItemId = 9100L
    private val _decoyItems = MutableStateFlow(defaultDecoyPasswords())

    private val decoyGenesisBlocks: List<BlockEntity> = listOf(
        BlockEntity(
            id = 1L,
            previousHash = "0",
            contentHash = "ZG9jX2dlbmVzaXNfYXVkaXRfaGFzaF9rdW5qaWth",
            action = "PIN_CREATE",
            timestamp = System.currentTimeMillis() - 864_000_000L,
            signature = "MEUCIQDDecoyLedgerSignatureVerifiedLocally"
        )
    )

    private val realPasswords: StateFlow<List<DecryptedPasswordItem>> = repositoryFlow
        .flatMapLatest { repo -> repo?.getAllPasswords() ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Active visible passwords for the current session.
     * In Duress/Decoy mode, strictly returns only decoy items — never real vault records.
     */
    val allPasswords: StateFlow<List<DecryptedPasswordItem>> = combine(
        realPasswords,
        _decoyItems,
        _isDecoyVault
    ) { real, decoy, isDecoy ->
        if (isDecoy) decoy else real
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredPasswords: StateFlow<List<DecryptedPasswordItem>> = combine(
        allPasswords,
        _selectedCategory,
        _searchQuery
    ) { list, category, query ->
        list.filter { item ->
            val matchesCategory = (category == "All" || item.category.equals(category, ignoreCase = true))
            val matchesQuery = query.isEmpty() ||
                item.title.contains(query, ignoreCase = true) ||
                item.username.contains(query, ignoreCase = true) ||
                item.websiteUrl.contains(query, ignoreCase = true) ||
                item.notes.contains(query, ignoreCase = true)
            matchesCategory && matchesQuery
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Security audit summary computed strictly from the active session's passwords
     * (never leaks real vault statistics during Duress/Decoy mode).
     */
    val auditSummary: StateFlow<SecurityAuditSummary> = allPasswords
        .combine(MutableStateFlow(Unit)) { list, _ -> computeAudit(list) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SecurityAuditSummary())

    private val _isChainValid = MutableStateFlow(true)
    val isChainValid: StateFlow<Boolean> = _isChainValid.asStateFlow()

    private val realBlocks: StateFlow<List<BlockEntity>> = repositoryFlow
        .flatMapLatest { repo -> repo?.getAllBlocks() ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Audit ledger for the current session. Never leaks real ledger blocks in Duress mode.
     */
    val blockchainLedger: StateFlow<List<BlockEntity>> = combine(
        realBlocks,
        _isDecoyVault
    ) { blocks, isDecoy ->
        if (isDecoy) decoyGenesisBlocks else blocks
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun attachMasterRepository(repository: PasswordRepository) {
        _isDecoyVault.value = false
        repositoryFlow.value = repository
        verifyIntegrity()
    }

    fun enableDecoyVault(enabled: Boolean = true) {
        _isDecoyVault.value = enabled
        if (enabled) {
            repositoryFlow.value = null
            _decoyItems.value = defaultDecoyPasswords()
            _isChainValid.value = true
        }
    }

    fun onSessionLocked() {
        repositoryFlow.value = null
        _isVaultUnlocked.value = false
        _isDecoyVault.value = false
        _searchQuery.value = ""
        _selectedCategory.value = "All"
    }

    fun unlockVault() {
        _isVaultUnlocked.value = true
    }

    fun lockVault() {
        _isVaultUnlocked.value = false
    }

    fun verifyIntegrity() {
        if (_isDecoyVault.value) {
            _isChainValid.value = true
            return
        }
        val repo = repositoryFlow.value ?: return
        viewModelScope.launch {
            _isChainValid.value = repo.verifyIntegrity()
        }
    }

    fun selectCategory(category: String) {
        _selectedCategory.value = category
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    suspend fun getExportablePasswords(): List<DecryptedPasswordItem> {
        return if (_isDecoyVault.value) {
            _decoyItems.value
        } else {
            repositoryFlow.value?.getAllPasswords()?.first() ?: emptyList()
        }
    }

    fun toggleFavorite(item: DecryptedPasswordItem) {
        if (_isDecoyVault.value) {
            _decoyItems.value = _decoyItems.value.map {
                if (it.id == item.id) it.copy(isFavorite = !it.isFavorite, updatedAt = System.currentTimeMillis()) else it
            }
            return
        }
        val repo = repositoryFlow.value ?: return
        viewModelScope.launch {
            repo.toggleFavorite(item)
        }
    }

    fun savePassword(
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
    ) {
        if (_isDecoyVault.value) {
            val now = System.currentTimeMillis()
            if (id == 0L) {
                val newItem = DecryptedPasswordItem(
                    id = nextDecoyItemId++,
                    title = title,
                    username = username,
                    plaintextPassword = plainPassword,
                    websiteUrl = websiteUrl,
                    category = category,
                    notes = notes,
                    createdAt = now,
                    updatedAt = now,
                    isFavorite = isFavorite,
                    expiryDays = expiryDays,
                    totpSecret = totpSecret,
                    isHighSecurity = isHighSecurity
                )
                _decoyItems.value = listOf(newItem) + _decoyItems.value
            } else {
                _decoyItems.value = _decoyItems.value.map {
                    if (it.id == id) {
                        it.copy(
                            title = title,
                            username = username,
                            plaintextPassword = plainPassword,
                            websiteUrl = websiteUrl,
                            category = category,
                            notes = notes,
                            updatedAt = now,
                            isFavorite = isFavorite,
                            expiryDays = expiryDays,
                            totpSecret = totpSecret,
                            isHighSecurity = isHighSecurity
                        )
                    } else {
                        it
                    }
                }
            }
            return
        }

        val repo = repositoryFlow.value ?: return
        viewModelScope.launch {
            repo.savePassword(
                id = id,
                title = title,
                username = username,
                plainPassword = plainPassword,
                websiteUrl = websiteUrl,
                category = category,
                notes = notes,
                isFavorite = isFavorite,
                expiryDays = expiryDays,
                totpSecret = totpSecret,
                isHighSecurity = isHighSecurity
            )
        }
    }

    fun deletePassword(id: Long) {
        if (_isDecoyVault.value) {
            _decoyItems.value = _decoyItems.value.filterNot { it.id == id }
            return
        }
        val repo = repositoryFlow.value ?: return
        viewModelScope.launch {
            repo.deletePassword(id)
        }
    }

    fun importEncryptedQr(encryptedData: String, transferCode: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val decryptedJson = QrEncryptionManager.decrypt(encryptedData, transferCode)
            if (decryptedJson != null) {
                val payload = QrSyncPayload.fromJson(decryptedJson)
                if (payload != null) {
                    savePassword(
                        title = "${payload.title} (Synced)",
                        username = payload.username,
                        plainPassword = payload.password,
                        websiteUrl = payload.websiteUrl,
                        category = payload.category,
                        notes = payload.notes,
                        totpSecret = payload.totpSecret
                    )
                    if (!_isDecoyVault.value) {
                        repositoryFlow.value?.recordImportBlock("QR_SYNC", 1)
                    }
                    onResult(true)
                    return@launch
                }
            }
            onResult(false)
        }
    }

    fun recordExportBlock(action: String, itemId: Long, title: String) {
        if (_isDecoyVault.value) return
        val repo = repositoryFlow.value ?: return
        viewModelScope.launch {
            repo.recordExportBlock(action, itemId, title)
        }
    }

    companion object {
        fun computeAudit(list: List<DecryptedPasswordItem>): SecurityAuditSummary {
            if (list.isEmpty()) return SecurityAuditSummary()

            val weak = mutableListOf<DecryptedPasswordItem>()
            val passwordCountMap = mutableMapOf<String, Int>()
            val ninetyDaysMillis = 90L * 24 * 60 * 60 * 1000L
            val now = System.currentTimeMillis()
            val old = mutableListOf<DecryptedPasswordItem>()
            val expired = mutableListOf<DecryptedPasswordItem>()

            for (item in list) {
                val strength = PasswordStrengthEvaluator.evaluate(item.plaintextPassword)
                if (strength.score == PasswordStrength.VERY_WEAK || strength.score == PasswordStrength.WEAK) {
                    weak.add(item)
                }

                if (item.plaintextPassword.isNotEmpty()) {
                    passwordCountMap[item.plaintextPassword] = (passwordCountMap[item.plaintextPassword] ?: 0) + 1
                }

                if (now - item.updatedAt > ninetyDaysMillis) {
                    old.add(item)
                }

                if (item.expiryDays > 0) {
                    val expiryMillis = item.expiryDays.toLong() * 24 * 60 * 60 * 1000L
                    if (now - item.updatedAt > expiryMillis) {
                        expired.add(item)
                    }
                }
            }

            val reused = list.filter { (passwordCountMap[it.plaintextPassword] ?: 0) > 1 }
            val totpProtected = list.filter { !it.totpSecret.isNullOrEmpty() }
            val noTotp = list.filter { it.totpSecret.isNullOrEmpty() }

            var score = 100
            score -= (weak.size * 15)
            score -= (reused.size * 10)
            score -= (old.size * 5)
            score -= (expired.size * 20)
            score = score.coerceIn(0, 100)

            return SecurityAuditSummary(
                totalPasswords = list.size,
                securityScore = score,
                weakPasswords = weak,
                reusedPasswords = reused,
                oldPasswords = old,
                expiredPasswords = expired,
                totpCount = totpProtected.size,
                noTotpPasswords = noTotp
            )
        }

        private fun defaultDecoyPasswords(): List<DecryptedPasswordItem> {
            val now = System.currentTimeMillis()
            return listOf(
                DecryptedPasswordItem(
                    id = 9001L,
                    title = "Netflix",
                    username = "personal.account@gmail.com",
                    plaintextPassword = "N3tfl!xStreaming2026$",
                    websiteUrl = "https://netflix.com",
                    category = "Streaming",
                    notes = "Family Subscription",
                    createdAt = now - 864_000_000L,
                    updatedAt = now - 864_000_000L,
                    isFavorite = true,
                    expiryDays = 0,
                    totpSecret = null,
                    isHighSecurity = false
                ),
                DecryptedPasswordItem(
                    id = 9002L,
                    title = "Spotify",
                    username = "music.fan@gmail.com",
                    plaintextPassword = "Sp0t!fyP4ss#2026",
                    websiteUrl = "https://spotify.com",
                    category = "Streaming",
                    notes = "Premium Plan",
                    createdAt = now - 720_000_000L,
                    updatedAt = now - 720_000_000L,
                    isFavorite = false,
                    expiryDays = 0,
                    totpSecret = null,
                    isHighSecurity = false
                ),
                DecryptedPasswordItem(
                    id = 9003L,
                    title = "Public Library Portal",
                    username = "card_num_883921",
                    plaintextPassword = "L!br4ry#Access99",
                    websiteUrl = "https://library.org",
                    category = "Personal",
                    notes = "eBook Access Account",
                    createdAt = now - 500_000_000L,
                    updatedAt = now - 500_000_000L,
                    isFavorite = false,
                    expiryDays = 0,
                    totpSecret = null,
                    isHighSecurity = false
                )
            )
        }
    }
}
