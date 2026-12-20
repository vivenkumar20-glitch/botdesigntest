package com.vaultguard.applocker.domain.model

enum class DetectionSource {
    ACCESSIBILITY,
    USAGE_STATS,
    SELF_LAUNCH,
    SYSTEM
}

sealed interface LockState {
    data object Idle : LockState

    data class Locked(
        val targetPackage: String,
        val sessionId: Long,
        val detectedAtElapsedMs: Long,
        val failedAttempts: Int = 0,
        val lockoutUntilElapsedMs: Long = 0L,
        val showFakeCrash: Boolean = false,
        val authMethod: AuthMethod = AuthMethod.PIN
    ) : LockState

    data class UnlockedGrace(
        val unlockedPackages: Map<String, Long>,
        val activePackage: String?,
        val lastTransitionElapsedMs: Long
    ) : LockState

    data class Paused(
        val untilElapsedMs: Long
    ) : LockState
}

sealed interface LockEvent {
    data class ForegroundAppChanged(
        val packageName: String,
        val source: DetectionSource,
        val elapsedMs: Long
    ) : LockEvent

    data class ScreenStateChanged(
        val isScreenOn: Boolean,
        val elapsedMs: Long
    ) : LockEvent

    data class CredentialVerified(
        val targetPackage: String,
        val sessionId: Long,
        val elapsedMs: Long
    ) : LockEvent

    data class CredentialFailed(
        val targetPackage: String,
        val sessionId: Long,
        val consecutiveFailures: Int,
        val lockoutUntilElapsedMs: Long,
        val shouldCaptureIntruder: Boolean
    ) : LockEvent

    data class FakeCrashDismissedToUnlock(
        val targetPackage: String,
        val sessionId: Long
    ) : LockEvent

    data class SwitchAuthMethod(
        val targetPackage: String,
        val sessionId: Long,
        val authMethod: AuthMethod
    ) : LockEvent

    data class QuickPauseUpdated(
        val pausedUntilElapsedMs: Long?,
        val elapsedMs: Long
    ) : LockEvent

    data class ProtectionStateChanged(
        val enabled: Boolean,
        val elapsedMs: Long
    ) : LockEvent

    data class TargetLockRemoved(
        val packageName: String,
        val elapsedMs: Long
    ) : LockEvent

    data object ReturnToHomeRequested : LockEvent
}

sealed interface LockCommand {
    data class ShowLock(
        val targetPackage: String,
        val sessionId: Long,
        val showFakeCrash: Boolean,
        val triggerBiometric: Boolean
    ) : LockCommand

    data class HideLock(
        val unlockedPackage: String?,
        val sessionId: Long
    ) : LockCommand

    data class CaptureIntruderSelfie(
        val targetPackage: String,
        val failedAttemptCount: Int,
        val authMethod: AuthMethod
    ) : LockCommand

    data object NavigateHome : LockCommand
}
