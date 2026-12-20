package com.vaultguard.applocker.core.crypto

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CredentialHasherTest {

    @Test
    fun pinHash_usesUniqueSaltAndVerifiesConstantTime() {
        val h1 = CredentialHasher.hashPin("4829".toCharArray(), iterations = 15_000)
        val h2 = CredentialHasher.hashPin("4829".toCharArray(), iterations = 15_000)

        assertNotEquals(h1, h2)
        assertTrue(h1.startsWith("pbkdf2-sha256$15000$"))
        assertTrue(CredentialHasher.verifyPin("4829".toCharArray(), h1))
        assertFalse(CredentialHasher.verifyPin("4820".toCharArray(), h1))
        assertFalse(CredentialHasher.verifyPin("4829".toCharArray(), "corrupted-record"))
    }

    @Test
    fun patternHash_verifiesOrderSensitiveSequence() {
        val pattern = listOf(0, 1, 2, 5, 8)
        val hash = CredentialHasher.hashPattern(pattern, iterations = 15_000)

        assertTrue(CredentialHasher.verifyPattern(listOf(0, 1, 2, 5, 8), hash))
        assertFalse(CredentialHasher.verifyPattern(listOf(8, 5, 2, 1, 0), hash))
        assertFalse(CredentialHasher.verifyPattern(listOf(0, 1, 2), hash))
    }
}
