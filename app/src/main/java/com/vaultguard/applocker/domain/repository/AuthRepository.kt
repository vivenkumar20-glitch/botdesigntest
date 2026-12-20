package com.vaultguard.applocker.domain.repository

import com.vaultguard.applocker.domain.model.AttestationReport
import com.vaultguard.applocker.domain.model.AuthMethod

interface AuthRepository {
    suspend fun isPinConfigured(): Boolean
    suspend fun isPatternConfigured(): Boolean
    suspend fun hasAnyCredential(): Boolean

    suspend fun savePin(pin: CharArray)
    suspend fun savePattern(nodes: List<Int>)
    suspend fun verifyPin(pin: CharArray): Boolean
    suspend fun verifyPattern(nodes: List<Int>): Boolean

    suspend fun getEncodedPinRecord(): String?
    suspend fun getEncodedPatternRecord(): String?
    suspend fun restoreEncodedCredentials(pinRecord: String?, patternRecord: String?)

    suspend fun getConsecutiveFailures(): Int
    suspend fun recordFailure(nowElapsedMs: Long): Pair<Int, Long>
    suspend fun resetFailures()
    suspend fun getLockoutUntilElapsedMs(): Long

    suspend fun getAttestationReport(): AttestationReport
    fun preferredMethod(configured: AuthMethod): AuthMethod
}
