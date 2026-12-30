package com.kunjika.app.service

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.Field
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.Presentations
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import com.kunjika.app.R
import com.kunjika.app.core.security.VaultSession
import com.kunjika.app.data.local.AppDatabase
import com.kunjika.app.data.preferences.UserPreferences
import com.kunjika.app.data.repository.DecryptedPasswordItem
import com.kunjika.app.data.repository.PasswordRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class KunjikaAutofillService : AutofillService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
        serviceScope.launch {
            if (cancellationSignal.isCanceled) return@launch

            val contexts = request.fillContexts
            if (contexts.isEmpty()) {
                callback.onSuccess(null)
                return@launch
            }
            val structure = contexts.last().structure
            val parsed = parseStructure(structure)

            // Never autofill Kunjika's own screens
            if (parsed.packageName == packageName) {
                callback.onSuccess(null)
                return@launch
            }

            if (parsed.usernameId == null && parsed.passwordId == null) {
                callback.onSuccess(null)
                return@launch
            }

            // In Duress/Decoy mode, never expose real credentials or unlock prompt
            if (VaultSession.isDecoyActive) {
                callback.onSuccess(null)
                return@launch
            }

            val preferences = UserPreferences(applicationContext)
            val isUnlocked = VaultSession.isMasterFresh(preferences.autoLockTimeoutSec.first())

            if (!isUnlocked) {
                // Only offer unlock prompt if a Master credential has been configured
                if (!preferences.isMasterPinSet.first()) {
                    callback.onSuccess(null)
                    return@launch
                }
                val authResponse = buildLockedAuthResponse(applicationContext, parsed)
                if (!cancellationSignal.isCanceled) {
                    callback.onSuccess(authResponse)
                }
                return@launch
            }

            val response = buildUnlockedFillResponse(
                context = applicationContext,
                parsed = parsed,
                includeHighSecurity = false
            )
            if (!cancellationSignal.isCanceled) {
                callback.onSuccess(response)
            }
        }
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        serviceScope.launch {
            try {
                // Strictly require an active Master session — never save in Locked or Duress mode
                if (!VaultSession.isMasterUnlocked || VaultSession.isDecoyActive) {
                    callback.onSuccess()
                    return@launch
                }

                val contexts = request.fillContexts
                if (contexts.isEmpty()) {
                    callback.onSuccess()
                    return@launch
                }

                val parsed = parseStructure(contexts.last().structure)
                val password = parsed.passwordValue?.trim().orEmpty()
                val username = parsed.usernameValue?.trim().orEmpty()
                if (password.isEmpty()) {
                    callback.onSuccess()
                    return@launch
                }

                val domain = parsed.domain?.trim()?.takeIf { it.isNotEmpty() }
                val pkg = parsed.packageName?.trim()?.takeIf { it.isNotEmpty() && it != packageName }
                val websiteUrl = when {
                    domain != null -> if (domain.contains("://")) domain else "https://$domain"
                    pkg != null -> "androidapp://$pkg"
                    else -> ""
                }
                val title = domain
                    ?: pkg?.substringAfterLast('.')?.replaceFirstChar { it.uppercase() }
                    ?: "Saved Login"

                val database = AppDatabase.getUnlockedDatabase(applicationContext)
                val repository = PasswordRepository(database.passwordDao(), database.blockDao())

                // Avoid creating exact duplicates
                val existing = repository.getPasswordsForAutofill(domain, pkg)
                val match = existing.firstOrNull { it.username.equals(username, ignoreCase = true) }
                repository.savePassword(
                    id = match?.id ?: 0L,
                    title = match?.title ?: title,
                    username = username,
                    plainPassword = password,
                    websiteUrl = match?.websiteUrl?.ifEmpty { websiteUrl } ?: websiteUrl,
                    category = match?.category ?: "Personal",
                    notes = match?.notes ?: "",
                    isFavorite = match?.isFavorite ?: false,
                    expiryDays = match?.expiryDays ?: 0,
                    totpSecret = match?.totpSecret,
                    isHighSecurity = match?.isHighSecurity ?: false
                )
                callback.onSuccess()
            } catch (_: Exception) {
                callback.onSuccess()
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    class ParsedStructure {
        var usernameId: AutofillId? = null
        var passwordId: AutofillId? = null
        var usernameValue: String? = null
        var passwordValue: String? = null
        var domain: String? = null
        var packageName: String? = null

        fun autofillIds(): Array<AutofillId> = listOfNotNull(usernameId, passwordId).toTypedArray()
    }

    companion object {
        fun parseStructure(structure: AssistStructure): ParsedStructure {
            val parsed = ParsedStructure()
            parsed.packageName = structure.activityComponent?.packageName
            val nodes = structure.windowNodeCount
            for (i in 0 until nodes) {
                val node = structure.getWindowNodeAt(i).rootViewNode
                traverseNode(node, parsed)
            }
            return parsed
        }

        private fun traverseNode(node: AssistStructure.ViewNode?, parsed: ParsedStructure) {
            if (node == null) return

            if (parsed.domain == null) {
                node.webDomain?.takeIf { it.isNotBlank() }?.let { parsed.domain = it }
            }

            val textVal = node.autofillValue?.takeIf { it.isText }?.textValue?.toString()
                ?: node.text?.toString()

            val hints = node.autofillHints
            if (hints != null) {
                for (hint in hints) {
                    when {
                        hint.contains("username", ignoreCase = true) ||
                            hint.contains("email", ignoreCase = true) -> {
                            parsed.usernameId = node.autofillId
                            if (!textVal.isNullOrEmpty()) parsed.usernameValue = textVal
                        }
                        hint.contains("password", ignoreCase = true) -> {
                            parsed.passwordId = node.autofillId
                            if (!textVal.isNullOrEmpty()) parsed.passwordValue = textVal
                        }
                    }
                }
            }

            if (parsed.usernameId == null && (node.className?.contains("EditText") == true)) {
                val idEntry = node.idEntry
                if (idEntry != null && (
                        idEntry.contains("username", ignoreCase = true) ||
                            idEntry.contains("email", ignoreCase = true) ||
                            idEntry.contains("login", ignoreCase = true)
                        )
                ) {
                    parsed.usernameId = node.autofillId
                    if (!textVal.isNullOrEmpty()) parsed.usernameValue = textVal
                }
            }

            if (parsed.passwordId == null && (node.className?.contains("EditText") == true)) {
                val idEntry = node.idEntry
                if (idEntry != null && (
                        idEntry.contains("password", ignoreCase = true) ||
                            idEntry.contains("pwd", ignoreCase = true)
                        )
                ) {
                    parsed.passwordId = node.autofillId
                    if (!textVal.isNullOrEmpty()) parsed.passwordValue = textVal
                }
            }

            for (i in 0 until node.childCount) {
                traverseNode(node.getChildAt(i), parsed)
            }
        }

        fun buildLockedAuthResponse(context: Context, parsed: ParsedStructure): FillResponse? {
            val ids = parsed.autofillIds()
            if (ids.isEmpty()) return null

            val authIntent = Intent(context, AutofillAuthActivity::class.java).apply {
                putExtra(AutofillAuthActivity.EXTRA_WEB_DOMAIN, parsed.domain)
                putExtra(AutofillAuthActivity.EXTRA_PACKAGE_NAME, parsed.packageName)
                parsed.usernameId?.let { putExtra(AutofillAuthActivity.EXTRA_USERNAME_ID, it) }
                parsed.passwordId?.let { putExtra(AutofillAuthActivity.EXTRA_PASSWORD_ID, it) }
            }

            val pendingIntent = PendingIntent.getActivity(
                context,
                (parsed.domain ?: parsed.packageName ?: "kunjika").hashCode(),
                authIntent,
                PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE
            )

            val presentation = RemoteViews(context.packageName, R.layout.autofill_dataset_item).apply {
                setTextViewText(R.id.title, "Unlock Kunjika Vault")
                setTextViewText(R.id.username, "Tap to authenticate and autofill")
            }

            return FillResponse.Builder()
                .setAuthentication(ids, pendingIntent.intentSender, presentation)
                .build()
        }

        suspend fun buildUnlockedFillResponse(
            context: Context,
            parsed: ParsedStructure,
            includeHighSecurity: Boolean
        ): FillResponse? {
            val database = AppDatabase.getUnlockedDatabase(context)
            val repository = PasswordRepository(database.passwordDao(), database.blockDao())
            val allMatches = repository.getPasswordsForAutofill(parsed.domain, parsed.packageName)
            val matches = if (includeHighSecurity) allMatches else allMatches.filterNot { it.isHighSecurity }

            val responseBuilder = FillResponse.Builder()
            var hasDatasets = false

            matches.forEach { item ->
                buildDataset(context, parsed, item)?.let { dataset ->
                    responseBuilder.addDataset(dataset)
                    hasDatasets = true
                }
            }

            // Attach SaveInfo whenever a password field is present so new logins can be saved
            val saveIds = parsed.autofillIds()
            if (parsed.passwordId != null && saveIds.isNotEmpty()) {
                val saveType = if (parsed.usernameId != null) {
                    SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD
                } else {
                    SaveInfo.SAVE_DATA_TYPE_PASSWORD
                }
                responseBuilder.setSaveInfo(SaveInfo.Builder(saveType, saveIds).build())
                return responseBuilder.build()
            }

            return if (hasDatasets) responseBuilder.build() else null
        }

        private fun buildDataset(
            context: Context,
            parsed: ParsedStructure,
            item: DecryptedPasswordItem
        ): Dataset? {
            if (parsed.usernameId == null && parsed.passwordId == null) return null

            val presentation = RemoteViews(context.packageName, R.layout.autofill_dataset_item).apply {
                setTextViewText(R.id.title, item.title)
                setTextViewText(R.id.username, item.username)
            }

            val datasetBuilder = Dataset.Builder()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val presentations = Presentations.Builder()
                    .setMenuPresentation(presentation)
                    .build()

                parsed.usernameId?.let { id ->
                    val field = Field.Builder()
                        .setValue(AutofillValue.forText(item.username))
                        .setPresentations(presentations)
                        .build()
                    datasetBuilder.setField(id, field)
                }

                parsed.passwordId?.let { id ->
                    val field = Field.Builder()
                        .setValue(AutofillValue.forText(item.plaintextPassword))
                        .setPresentations(presentations)
                        .build()
                    datasetBuilder.setField(id, field)
                }
            } else {
                @Suppress("DEPRECATION")
                parsed.usernameId?.let { id ->
                    datasetBuilder.setValue(id, AutofillValue.forText(item.username), presentation)
                }

                @Suppress("DEPRECATION")
                parsed.passwordId?.let { id ->
                    datasetBuilder.setValue(id, AutofillValue.forText(item.plaintextPassword), presentation)
                }
            }

            return datasetBuilder.build()
        }
    }
}
