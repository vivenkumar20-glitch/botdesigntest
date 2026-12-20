package com.vaultguard.applocker.core.crypto

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Pure-JCA versioned credential hasher using PBKDF2WithHmacSHA256.
 * Encoded format: pbkdf2-sha256$<iterations>$<base64Salt>$<base64Hash>
 * Comparisons strictly use MessageDigest.isEqual() for constant-time evaluation.
 */
object CredentialHasher {

    private const val ALGORITHM_ID = "pbkdf2-sha256"
    private const val JCA_ALGORITHM = "PBKDF2WithHmacSHA256"
    const val DEFAULT_ITERATIONS = 150_000
    private const val SALT_BYTES = 32
    private const val KEY_LENGTH_BITS = 256

    private val secureRandom = SecureRandom()

    fun hashPin(pin: CharArray, iterations: Int = DEFAULT_ITERATIONS): String {
        require(pin.size in 4..6 && pin.all { it.isDigit() }) {
            "PIN must be 4 to 6 numeric digits"
        }
        return hashChars(pin, iterations)
    }

    fun verifyPin(pin: CharArray, encodedRecord: String): Boolean {
        if (pin.size !in 4..6 || encodedRecord.isBlank()) return false
        return verifyChars(pin, encodedRecord)
    }

    fun hashPattern(nodes: List<Int>, iterations: Int = DEFAULT_ITERATIONS): String {
        val canonical = serializePattern(nodes)
        val chars = canonical.toCharArray()
        return try {
            hashChars(chars, iterations)
        } finally {
            chars.fill('\u0000')
        }
    }

    fun verifyPattern(nodes: List<Int>, encodedRecord: String): Boolean {
        if (nodes.size < 4 || encodedRecord.isBlank()) return false
        val chars = serializePattern(nodes).toCharArray()
        return try {
            verifyChars(chars, encodedRecord)
        } finally {
            chars.fill('\u0000')
        }
    }

    fun serializePattern(nodes: List<Int>): String {
        require(nodes.size >= 4 && nodes.distinct().size == nodes.size && nodes.all { it in 0..8 }) {
            "Pattern must contain at least 4 unique nodes in range 0..8"
        }
        return nodes.joinToString(separator = "-")
    }

    fun deriveAesKey(passphrase: CharArray, salt: ByteArray, iterations: Int = DEFAULT_ITERATIONS): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(JCA_ALGORITHM)
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun generateSalt(sizeBytes: Int = SALT_BYTES): ByteArray {
        return ByteArray(sizeBytes).also { secureRandom.nextBytes(it) }
    }

    private fun hashChars(secret: CharArray, iterations: Int): String {
        val salt = generateSalt(SALT_BYTES)
        val spec = PBEKeySpec(secret, salt, iterations, KEY_LENGTH_BITS)
        var derived: ByteArray? = null
        return try {
            val factory = SecretKeyFactory.getInstance(JCA_ALGORITHM)
            derived = factory.generateSecret(spec).encoded
            val saltB64 = Base64.getEncoder().encodeToString(salt)
            val hashB64 = Base64.getEncoder().encodeToString(derived)
            "$ALGORITHM_ID$$iterations$$saltB64$$hashB64"
        } finally {
            spec.clearPassword()
            derived?.fill(0)
            salt.fill(0)
        }
    }

    private fun verifyChars(secret: CharArray, encodedRecord: String): Boolean {
        val parts = encodedRecord.split('$')
        if (parts.size != 4 || parts[0] != ALGORITHM_ID) return false
        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations < 10_000 || iterations > 2_000_000) return false
        val salt = try {
            Base64.getDecoder().decode(parts[2])
        } catch (_: IllegalArgumentException) {
            return false
        }
        val expectedHash = try {
            Base64.getDecoder().decode(parts[3])
        } catch (_: IllegalArgumentException) {
            salt.fill(0)
            return false
        }

        val spec = PBEKeySpec(secret, salt, iterations, expectedHash.size * 8)
        var actualHash: ByteArray? = null
        return try {
            val factory = SecretKeyFactory.getInstance(JCA_ALGORITHM)
            actualHash = factory.generateSecret(spec).encoded
            MessageDigest.isEqual(actualHash, expectedHash)
        } catch (_: Exception) {
            false
        } finally {
            spec.clearPassword()
            actualHash?.fill(0)
            expectedHash.fill(0)
            salt.fill(0)
        }
    }
}
