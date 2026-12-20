package com.vaultguard.applocker.domain.model

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED Black")
}

enum class DisguiseMode(val label: String, val aliasClassName: String) {
    DEFAULT("VaultGuard", "com.vaultguard.applocker.LauncherDefault"),
    CALCULATOR("Calculator", "com.vaultguard.applocker.LauncherCalculator"),
    NOTES("Notes", "com.vaultguard.applocker.LauncherNotes")
}

data class IntruderLog(
    val id: Long = 0L,
    val packageName: String,
    val appLabel: String,
    val timestampEpochMs: Long,
    val failedAttemptCount: Int,
    val authMethodUsed: AuthMethod,
    val encryptedPhotoPath: String?
)

data class AttestationReport(
    val keyExists: Boolean,
    val isInsideSecureHardware: Boolean,
    val securityLevelLabel: String,
    val biometricKeyValid: Boolean,
    val details: String
)

sealed interface AuthVerificationResult {
    data object Success : AuthVerificationResult
    data class Failed(
        val consecutiveFailures: Int,
        val shouldCaptureIntruder: Boolean,
        val lockoutRemainingMs: Long
    ) : AuthVerificationResult
    data class LockedOut(val remainingMs: Long) : AuthVerificationResult
}
