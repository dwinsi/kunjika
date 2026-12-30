package com.kunjika.app.core.generator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordGeneratorTest {

    @Test
    fun `generated password matches length and excludes ambiguous chars`() {
        val config = PasswordGeneratorConfig(
            length = 24,
            includeUppercase = true,
            includeLowercase = true,
            includeNumbers = true,
            includeSymbols = true,
            excludeAmbiguous = true
        )
        repeat(20) {
            val pwd = PasswordGenerator.generate(config)
            assertEquals(24, pwd.length)
            assertTrue(pwd.any { it.isUpperCase() })
            assertTrue(pwd.any { it.isLowerCase() })
            assertTrue(pwd.any { it.isDigit() })
            assertTrue(pwd.any { it in config.customSymbols })
            assertFalse("Ambiguous chars must be excluded", pwd.any { it in "0O1lI" })
        }
    }

    @Test
    fun `generatePin returns numeric string of exact length`() {
        val pin = PasswordGenerator.generatePin(8)
        assertEquals(8, pin.length)
        assertTrue(pin.all(Char::isDigit))
    }

    @Test
    fun `passphrase generator respects word count separator and capitalization`() {
        val passphrase = PassphraseGenerator.generate(
            PassphraseConfig(wordCount = 5, separator = "-", capitalize = true, includeNumber = true)
        )
        val parts = passphrase.split("-")
        assertEquals(5, parts.size)
        assertTrue(parts.all { it.first().isUpperCase() })
        assertTrue(passphrase.any(Char::isDigit))
    }

    @Test
    fun `strength evaluator scores weak vs strong passwords accurately`() {
        val weak = PasswordStrengthEvaluator.evaluate("123456")
        val strong = PasswordStrengthEvaluator.evaluate("X9#kL2!mP8\$vR4@qT7&nW5")

        assertTrue(weak.score == PasswordStrength.VERY_WEAK || weak.score == PasswordStrength.WEAK)
        assertTrue(strong.score == PasswordStrength.STRONG || strong.score == PasswordStrength.VERY_STRONG)
    }
}
