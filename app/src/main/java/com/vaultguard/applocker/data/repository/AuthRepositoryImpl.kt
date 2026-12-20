package com.vaultguard.applocker.data.repository

import android.os.SystemClock
import com.vaultguard.applocker.core.crypto.CredentialHasher
import com.vaultguard.applocker.core.crypto.KeystoreCryptoManager
import com.vaultguard.applocker.data.local.prefs.EncryptedPreferencesDataStore
import com.vaultguard.applocker.data.local.prefs.EncryptedPreferencesDataStore.Keys
import com.vaultguard.applocker.domain.model.AttestationReport
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.repository.AuthRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AuthRepositoryImpl(
    private val prefs: EncryptedPreferencesDataStore,
    private val cryptoManager: KeystoreCryptoManager
) : AuthRepository {

    override suspend fun isPinConfigured(): Boolean = withContext(Dispatchers.IO) {
        !prefs.getString(Keys.PIN_HASH).isNullOrBlank()
    }

    override suspend fun isPatternConfigured(): Boolean = withContext(Dispatchers.IO) {
        !prefs.getString(Keys.PATTERN_HASH).isNullOrBlank()
    }

    override suspend fun hasAnyCredential(): Boolean = isPinConfigured() || isPatternConfigured()

    override suspend fun savePin(pin: CharArray) {
        withContext(Dispatchers.IO) {
            val hashed = try {
                CredentialHasher.hashPin(pin)
            } finally {
                pin.fill('\u0000')
            }
            prefs.putBatch(
                mapOf(
                    Pair(Keys.PIN_HASH, hashed),
                    Pair(Keys.CREDENTIAL_CONFIGURED, "true")
                )
            )
            cryptoManager.rotateBiometricKey()
        }
    }

    override suspend fun savePattern(nodes: List<Int>) {
        withContext(Dispatchers.IO) {
            val hashed = CredentialHasher.hashPattern(nodes)
            prefs.putBatch(
                mapOf(
                    Pair(Keys.PATTERN_HASH, hashed),
                    Pair(Keys.CREDENTIAL_CONFIGURED, "true")
                )
            )
            cryptoManager.rotateBiometricKey()
        }
    }

    override suspend fun verifyPin(pin: CharArray): Boolean = withContext(Dispatchers.IO) {
        try {
            val record = prefs.getString(Keys.PIN_HASH) ?: return@withContext false
            CredentialHasher.verifyPin(pin, record)
        } finally {
            pin.fill('\u0000')
        }
    }

    override suspend fun verifyPattern(nodes: List<Int>): Boolean = withContext(Dispatchers.IO) {
        val record = prefs.getString(Keys.PATTERN_HASH) ?: return@withContext false
        CredentialHasher.verifyPattern(nodes, record)
    }

    override suspend fun getEncodedPinRecord(): String? = withContext(Dispatchers.IO) {
        prefs.getString(Keys.PIN_HASH)
    }

    override suspend fun getEncodedPatternRecord(): String? = withContext(Dispatchers.IO) {
        prefs.getString(Keys.PATTERN_HASH)
    }

    override suspend fun restoreEncodedCredentials(pinRecord: String?, patternRecord: String?) {
        withContext(Dispatchers.IO) {
            prefs.putBatch(
                mapOf(
                    Pair(Keys.PIN_HASH, pinRecord),
                    Pair(Keys.PATTERN_HASH, patternRecord),
                    Pair(
                        Keys.CREDENTIAL_CONFIGURED,
                        (!pinRecord.isNullOrBlank() || !patternRecord.isNullOrBlank()).toString()
                    )
                )
            )
            cryptoManager.rotateBiometricKey()
        }
    }

    override suspend fun getConsecutiveFailures(): Int = withContext(Dispatchers.IO) {
        prefs.getString(Keys.FAILED_ATTEMPTS)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    override suspend fun recordFailure(nowElapsedMs: Long): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val count = getConsecutiveFailures() + 1
        val lockoutMs = when {
            count >= 12 -> 300_000L // 5 min
            count >= 9 -> 60_000L   // 1 min
            count >= 6 -> 30_000L   // 30 s
            else -> 0L
        }
        val lockoutUntilEpoch = if (lockoutMs > 0L) System.currentTimeMillis() + lockoutMs else 0L
        val lockoutUntilElapsed = if (lockoutMs > 0L) nowElapsedMs + lockoutMs else 0L
        prefs.putBatch(
            mapOf(
                Pair(Keys.FAILED_ATTEMPTS, count.toString()),
                Pair(Keys.LOCKOUT_UNTIL_EPOCH_MS, lockoutUntilEpoch.toString())
            )
        )
        count to lockoutUntilElapsed
    }

    override suspend fun resetFailures() {
        withContext(Dispatchers.IO) {
            prefs.putBatch(
                mapOf(
                    Pair(Keys.FAILED_ATTEMPTS, "0"),
                    Pair(Keys.LOCKOUT_UNTIL_EPOCH_MS, "0")
                )
            )
        }
    }

    override suspend fun getLockoutUntilElapsedMs(): Long = withContext(Dispatchers.IO) {
        val epochTarget = prefs.getString(Keys.LOCKOUT_UNTIL_EPOCH_MS)?.toLongOrNull() ?: 0L
        val remaining = (epochTarget - System.currentTimeMillis()).coerceIn(0L, MAX_LOCKOUT_MS)
        if (remaining > 0L) SystemClock.elapsedRealtime() + remaining else 0L
    }

    override suspend fun getAttestationReport(): AttestationReport = withContext(Dispatchers.IO) {
        cryptoManager.inspectMasterKeyAttestation()
    }

    override fun preferredMethod(configured: AuthMethod): AuthMethod = configured

    companion object {
        private const val MAX_LOCKOUT_MS = 300_000L
    }
}
