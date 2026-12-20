package com.vaultguard.applocker.core.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Base64
import com.vaultguard.applocker.domain.model.AttestationReport
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

class KeystoreCryptoManager {

    private val keyStore: KeyStore by lazy {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    }

    private val masterLock = Any()
    private val secureRandom = SecureRandom()

    fun encryptString(plaintext: String): String {
        val plainBytes = plaintext.toByteArray(Charsets.UTF_8)
        return try {
            val encrypted = encryptBytes(plainBytes)
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
        } finally {
            plainBytes.fill(0)
        }
    }

    fun decryptString(encodedCiphertext: String): String? {
        return try {
            val payload = Base64.decode(encodedCiphertext, Base64.NO_WRAP)
            val plain = decryptBytes(payload)
            val result = String(plain, Charsets.UTF_8)
            plain.fill(0)
            result
        } catch (_: Exception) {
            null
        }
    }

    fun encryptBytes(plaintext: ByteArray): ByteArray {
        val key = getOrCreateMasterKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(1 + 1 + iv.size + ciphertext.size).apply {
            this[0] = FORMAT_VERSION
            this[1] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 2, iv.size)
            System.arraycopy(ciphertext, 0, this, 2 + iv.size, ciphertext.size)
        }
    }

    fun decryptBytes(payload: ByteArray): ByteArray {
        require(payload.size > 2 + GCM_TAG_BYTES) { "Encrypted payload too short" }
        require(payload[0] == FORMAT_VERSION) { "Unsupported ciphertext version" }
        val ivSize = payload[1].toInt() and 0xFF
        require(ivSize in 12..16 && payload.size > 2 + ivSize) { "Invalid IV length" }
        val iv = payload.copyOfRange(2, 2 + ivSize)
        val ciphertext = payload.copyOfRange(2 + ivSize, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    fun writeEncryptedFile(targetFile: File, plaintext: ByteArray) {
        targetFile.parentFile?.mkdirs()
        val encrypted = encryptBytes(plaintext)
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        try {
            tempFile.writeBytes(encrypted)
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
        } finally {
            encrypted.fill(0)
            if (tempFile.exists()) tempFile.delete()
        }
    }

    fun readEncryptedFile(sourceFile: File): ByteArray? {
        if (!sourceFile.exists() || !sourceFile.isFile) return null
        return try {
            val payload = sourceFile.readBytes()
            decryptBytes(payload)
        } catch (_: Exception) {
            null
        }
    }

    fun secureDeleteFile(file: File) {
        if (!file.exists()) return
        try {
            val length = file.length().coerceAtMost(2 * 1024 * 1024L).toInt()
            if (length > 0) {
                val overwrite = ByteArray(length)
                secureRandom.nextBytes(overwrite)
                file.writeBytes(overwrite)
                overwrite.fill(0)
            }
        } catch (_: Exception) {
            // Continue to delete even if overwrite fails on flash wear-leveled storage.
        } finally {
            file.delete()
        }
    }

    fun createBiometricEncryptCipher(): Cipher? {
        return try {
            val key = getOrCreateBiometricKey()
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, key)
            }
        } catch (_: KeyPermanentlyInvalidatedException) {
            deleteKeyIfExists(BIOMETRIC_KEY_ALIAS)
            null
        } catch (_: Exception) {
            null
        }
    }

    fun isBiometricKeyValid(): Boolean {
        return try {
            if (!keyStore.containsAlias(BIOMETRIC_KEY_ALIAS)) {
                getOrCreateBiometricKey()
            }
            val key = keyStore.getKey(BIOMETRIC_KEY_ALIAS, null) as? SecretKey ?: return false
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            true
        } catch (_: KeyPermanentlyInvalidatedException) {
            deleteKeyIfExists(BIOMETRIC_KEY_ALIAS)
            false
        } catch (_: Exception) {
            false
        }
    }

    fun rotateBiometricKey() {
        synchronized(masterLock) {
            deleteKeyIfExists(BIOMETRIC_KEY_ALIAS)
            try {
                createBiometricKey()
            } catch (_: Exception) {
                // Device may have no strong biometrics enrolled yet; handled gracefully on prompt.
            }
        }
    }

    fun inspectMasterKeyAttestation(): AttestationReport {
        return try {
            val key = getOrCreateMasterKey()
            val factory = SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE)
            val keyInfo = factory.getKeySpec(key, KeyInfo::class.java) as KeyInfo
            val (securityLevelLabel, inSecureHardware) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                when (keyInfo.securityLevel) {
                    KeyProperties.SECURITY_LEVEL_STRONGBOX -> "StrongBox HSM" to true
                    KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "TEE Hardware" to true
                    KeyProperties.SECURITY_LEVEL_SOFTWARE -> "Software Keystore" to false
                    else -> "Unknown (${keyInfo.securityLevel})" to false
                }
            } else {
                @Suppress("DEPRECATION")
                val hw = keyInfo.isInsideSecureHardware
                (if (hw) "TEE Hardware" else "Software Keystore") to hw
            }
            val bioValid = isBiometricKeyValid()
            AttestationReport(
                keyExists = true,
                isInsideSecureHardware = inSecureHardware,
                securityLevelLabel = securityLevelLabel,
                biometricKeyValid = bioValid,
                details = if (inSecureHardware) {
                    "AES-256-GCM master key is non-exportable and backed by $securityLevelLabel."
                } else {
                    "Device does not expose hardware-backed Keystore for this key; software keystore is active."
                }
            )
        } catch (e: Exception) {
            AttestationReport(
                keyExists = false,
                isInsideSecureHardware = false,
                securityLevelLabel = "Unavailable",
                biometricKeyValid = false,
                details = "Keystore inspection error: ${e.message ?: "unknown"}"
            )
        }
    }

    private fun getOrCreateMasterKey(): SecretKey {
        synchronized(masterLock) {
            val existing = keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            return createAesKey(
                alias = MASTER_KEY_ALIAS,
                requireBiometricAuth = false,
                preferStrongBox = true
            )
        }
    }

    private fun getOrCreateBiometricKey(): SecretKey {
        synchronized(masterLock) {
            val existing = keyStore.getKey(BIOMETRIC_KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            return createBiometricKey()
        }
    }

    private fun createBiometricKey(): SecretKey {
        return createAesKey(
            alias = BIOMETRIC_KEY_ALIAS,
            requireBiometricAuth = true,
            preferStrongBox = false
        )
    }

    private fun createAesKey(
        alias: String,
        requireBiometricAuth: Boolean,
        preferStrongBox: Boolean
    ): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        fun buildSpec(useStrongBox: Boolean): KeyGenParameterSpec {
            val builder = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)

            if (requireBiometricAuth) {
                builder.setUserAuthenticationRequired(true)
                builder.setInvalidatedByBiometricEnrollment(true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                } else {
                    @Suppress("DEPRECATION")
                    builder.setUserAuthenticationValidityDurationSeconds(-1)
                }
            }

            if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                builder.setIsStrongBoxBacked(true)
            }
            return builder.build()
        }

        return if (preferStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                generator.init(buildSpec(useStrongBox = true))
                generator.generateKey()
            } catch (_: StrongBoxUnavailableException) {
                generator.init(buildSpec(useStrongBox = false))
                generator.generateKey()
            } catch (_: Exception) {
                generator.init(buildSpec(useStrongBox = false))
                generator.generateKey()
            }
        } else {
            generator.init(buildSpec(useStrongBox = false))
            generator.generateKey()
        }
    }

    private fun deleteKeyIfExists(alias: String) {
        try {
            if (keyStore.containsAlias(alias)) {
                keyStore.deleteEntry(alias)
            }
        } catch (_: Exception) {
            // Safe cleanup no-op.
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "vaultguard_master_aes256_gcm_v1"
        private const val BIOMETRIC_KEY_ALIAS = "vaultguard_biometric_aes256_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT_VERSION: Byte = 1
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = 16
    }
}
