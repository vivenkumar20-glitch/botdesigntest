package com.vaultguard.applocker.domain.usecase

import com.vaultguard.applocker.domain.model.AuthVerificationResult
import com.vaultguard.applocker.domain.repository.AuthRepository
import com.vaultguard.applocker.domain.repository.SettingsRepository

class VerifyCredentialUseCase(
    private val authRepository: AuthRepository,
    private val settingsRepository: SettingsRepository
) {
    suspend fun verifyPin(pin: CharArray, nowElapsedMs: Long): AuthVerificationResult {
        try {
            val lockoutUntil = authRepository.getLockoutUntilElapsedMs()
            if (nowElapsedMs < lockoutUntil) {
                return AuthVerificationResult.LockedOut(remainingMs = lockoutUntil - nowElapsedMs)
            }
            val matched = authRepository.verifyPin(pin)
            return handleVerificationOutcome(matched, nowElapsedMs)
        } finally {
            pin.fill('\u0000')
        }
    }

    suspend fun verifyPattern(nodes: List<Int>, nowElapsedMs: Long): AuthVerificationResult {
        val lockoutUntil = authRepository.getLockoutUntilElapsedMs()
        if (nowElapsedMs < lockoutUntil) {
            return AuthVerificationResult.LockedOut(remainingMs = lockoutUntil - nowElapsedMs)
        }
        val matched = authRepository.verifyPattern(nodes)
        return handleVerificationOutcome(matched, nowElapsedMs)
    }

    suspend fun markBiometricVerified() {
        authRepository.resetFailures()
    }

    private suspend fun handleVerificationOutcome(
        matched: Boolean,
        nowElapsedMs: Long
    ): AuthVerificationResult {
        if (matched) {
            authRepository.resetFailures()
            return AuthVerificationResult.Success
        }
        val (failures, newLockoutUntil) = authRepository.recordFailure(nowElapsedMs)
        val settings = settingsRepository.getSettingsSnapshot()
        val threshold = settings.intruderAttemptThreshold.coerceAtLeast(1)
        val shouldCapture = settings.intruderSelfieEnabled &&
            failures >= threshold &&
            failures % threshold == 0
        val remaining = (newLockoutUntil - nowElapsedMs).coerceAtLeast(0L)
        return AuthVerificationResult.Failed(
            consecutiveFailures = failures,
            shouldCaptureIntruder = shouldCapture,
            lockoutRemainingMs = remaining
        )
    }
}
