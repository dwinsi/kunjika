package com.kunjika.app.data.repository

import com.kunjika.app.data.local.AppDatabase
import com.kunjika.app.data.local.PasswordEntity
import com.kunjika.app.ui.viewmodel.VaultViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutofillMatchingAndAuditTest {

    private val entities = listOf(
        PasswordEntity(id = 1, title = "Netflix", username = "a@b.com", encryptedPassword = "enc", websiteUrl = "https://www.netflix.com"),
        PasswordEntity(id = 2, title = "GitHub", username = "dev", encryptedPassword = "enc", websiteUrl = "https://github.com/login"),
        PasswordEntity(id = 3, title = "Slack Native", username = "work@co.com", encryptedPassword = "enc", websiteUrl = "androidapp://com.slack"),
        PasswordEntity(id = 4, title = "Discord", username = "gamer", encryptedPassword = "enc", websiteUrl = "")
    )

    @Test
    fun `autofill matches web domains including subdomains and www`() {
        val netflixMatches = PasswordRepository.matchAutofillEntities(entities, webDomain = "netflix.com", packageName = "com.android.chrome")
        assertEquals(listOf(1L), netflixMatches.map { it.id })

        val githubSubdomain = PasswordRepository.matchAutofillEntities(entities, webDomain = "gist.github.com", packageName = "com.android.chrome")
        assertEquals(listOf(2L), githubSubdomain.map { it.id })
    }

    @Test
    fun `autofill matches native android packages via exact androidapp uri and normalized tokens`() {
        val exactNative = PasswordRepository.matchAutofillEntities(entities, webDomain = null, packageName = "com.slack")
        assertEquals(listOf(3L), exactNative.map { it.id })

        val tokenHostMatch = PasswordRepository.matchAutofillEntities(entities, webDomain = null, packageName = "com.netflix.mediaclient")
        assertEquals(listOf(1L), tokenHostMatch.map { it.id })

        val tokenTitleMatch = PasswordRepository.matchAutofillEntities(entities, webDomain = null, packageName = "com.discord")
        assertEquals(listOf(4L), tokenTitleMatch.map { it.id })

        val noMatch = PasswordRepository.matchAutofillEntities(entities, webDomain = null, packageName = "com.unknown.bankapp")
        assertTrue(noMatch.isEmpty())
    }

    @Test
    fun `vault security audit flags weak reused old and expired passwords accurately`() {
        val now = System.currentTimeMillis()
        val oldTimestamp = now - (120L * 24 * 60 * 60 * 1000L)
        val items = listOf(
            DecryptedPasswordItem(1, "A", "u1", "123456", "", "Personal", "", now, now, false, 0, null, false),
            DecryptedPasswordItem(2, "B", "u2", "Reused#Pass2026!", "", "Work", "", oldTimestamp, oldTimestamp, false, 30, "SECRET", true),
            DecryptedPasswordItem(3, "C", "u3", "Reused#Pass2026!", "", "Work", "", now, now, false, 0, null, false)
        )

        val summary = VaultViewModel.computeAudit(items)
        assertEquals(3, summary.totalPasswords)
        assertEquals(1, summary.weakPasswords.size)
        assertEquals(2, summary.reusedPasswords.size)
        assertEquals(1, summary.oldPasswords.size)
        assertEquals(1, summary.expiredPasswords.size)
        assertEquals(1, summary.totpCount)
        assertEquals(2, summary.noTotpPasswords.size)
        // 100 - 15(weak) - 20(2 reused) - 5(old) - 20(expired) = 40
        assertEquals(40, summary.securityScore)
    }

    @Test
    fun `room migrations form a contiguous chain from v1 to v6`() {
        val migrations = AppDatabase.ALL_MIGRATIONS
        assertEquals(5, migrations.size)
        for (i in migrations.indices) {
            assertEquals(i + 1, migrations[i].startVersion)
            assertEquals(i + 2, migrations[i].endVersion)
        }
    }
}
