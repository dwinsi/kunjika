package com.kunjika.app.core.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrEncryptionManagerTest {

    @Test
    fun `generateTransferCode returns 16 numeric digits`() {
        val code = QrEncryptionManager.generateTransferCode()
        assertEquals(16, code.length)
        assertTrue(code.all(Char::isDigit))
    }

    @Test
    fun `encrypt and decrypt round-trip succeeds and wrong code fails`() {
        val code = QrEncryptionManager.generateTransferCode()
        val payload = """{"title":"Proton","password":"Strong!Password42"}"""

        val encrypted = QrEncryptionManager.encrypt(payload, code)
        assertEquals(payload, QrEncryptionManager.decrypt(encrypted, code))

        val wrongCode = if (code.startsWith("0")) "1${code.drop(1)}" else "0${code.drop(1)}"
        assertNull(QrEncryptionManager.decrypt(encrypted, wrongCode))
        assertNull(QrEncryptionManager.decrypt(encrypted, "123456"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `encrypt rejects short transfer codes`() {
        QrEncryptionManager.encrypt("payload", "123456")
    }
}
