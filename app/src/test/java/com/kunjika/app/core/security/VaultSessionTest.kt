package com.kunjika.app.core.security

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VaultSessionTest {

    private var fakeNowMillis = 10_000L

    @Before
    fun setup() {
        VaultSession.lock()
        fakeNowMillis = 10_000L
        VaultSession.clockMillis = { fakeNowMillis }
    }

    @After
    fun tearDown() {
        VaultSession.lock()
    }

    @Test
    fun `master unlock exposes key copies and lock wipes key material`() {
        val material = VaultKeyMaterial.generateFresh()
        VaultSession.unlockMaster(material)

        assertTrue(VaultSession.isMasterUnlocked)
        assertFalse(VaultSession.isDecoyActive)
        assertNotNull(VaultSession.copyDbPassphrase())
        assertNotNull(VaultSession.copyFieldKey())
        assertTrue(VaultSession.isMasterFresh(30))

        VaultSession.lock()

        assertFalse(VaultSession.isMasterUnlocked)
        assertFalse(VaultSession.isUnlocked)
        assertTrue(material.isWiped)
        assertNull(VaultSession.copyDbPassphrase())
        assertNull(VaultSession.copyFieldKey())
    }

    @Test
    fun `duress mode never reports master unlocked or exposes real keys`() {
        val realMaterial = VaultKeyMaterial.generateFresh()
        VaultSession.unlockMaster(realMaterial)

        VaultSession.unlockDecoy()

        assertTrue(realMaterial.isWiped)
        assertTrue(VaultSession.isUnlocked)
        assertTrue(VaultSession.isDecoyActive)
        assertFalse(VaultSession.isMasterUnlocked)
        assertFalse(VaultSession.isMasterFresh(30))
        assertNull(VaultSession.copyDbPassphrase())
        assertNull(VaultSession.copyFieldKey())
        assertEquals(VaultSession.SessionMode.DURESS, VaultSession.mode)
    }

    @Test
    fun `auto-lock timeout expires master session and wipes keys`() {
        val material = VaultKeyMaterial.generateFresh()
        VaultSession.unlockMaster(material)
        VaultSession.markBackgrounded()

        fakeNowMillis += 29_000L
        assertTrue(VaultSession.isMasterFresh(30))

        fakeNowMillis += 2_000L
        assertFalse(VaultSession.isMasterFresh(30))
        assertTrue(material.isWiped)
        assertEquals(VaultSession.SessionMode.LOCKED, VaultSession.mode)
    }
}
