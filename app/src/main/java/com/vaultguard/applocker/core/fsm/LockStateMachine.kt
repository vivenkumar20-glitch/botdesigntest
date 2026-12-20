package com.vaultguard.applocker.core.fsm

import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.DetectionSource
import com.vaultguard.applocker.domain.model.LockCommand
import com.vaultguard.applocker.domain.model.LockEvent
import com.vaultguard.applocker.domain.model.LockState
import com.vaultguard.applocker.domain.model.ReLockMode
import com.vaultguard.applocker.domain.model.ReLockPolicy
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

data class FsmPolicyContext(
    val isCredentialConfigured: Boolean,
    val isProtectionEnabled: () -> Boolean = { true },
    val shouldLock: (packageName: String, elapsedMs: Long) -> Boolean,
    val isExcludedTransientPackage: (packageName: String) -> Boolean,
    val isSelfPackage: (packageName: String) -> Boolean,
    val reLockPolicy: () -> ReLockPolicy,
    val defaultAuthMethod: () -> AuthMethod,
    val fakeCrashEnabled: () -> Boolean,
    val biometricEnabled: () -> Boolean,
    val initialLockoutUntilMs: () -> Long = { 0L },
    val initialFailedAttempts: () -> Int = { 0 }
)

/**
 * Deterministic coroutine-Mutex serialized FSM guaranteeing zero lock-bypass windows
 * across concurrent Accessibility, UsageStats fallback, screen events, and UI callbacks.
 */
class LockStateMachine {

    private val mutex = Mutex()
    private val sessionCounter = AtomicLong(0L)

    private val _state = MutableStateFlow<LockState>(LockState.Idle)
    val state: StateFlow<LockState> = _state.asStateFlow()

    private val _commands = MutableSharedFlow<LockCommand>(
        replay = 0,
        extraBufferCapacity = 64
    )
    val commands: SharedFlow<LockCommand> = _commands.asSharedFlow()
    val commandSubscriptionCount: StateFlow<Int> = _commands.subscriptionCount

    private var lastHandledEventElapsedMs: Long = 0L
    private var lastActivePackage: String? = null

    @Volatile
    var lastVerifiedSessionId: Long = -1L
        private set

    suspend fun dispatch(event: LockEvent, policy: FsmPolicyContext) {
        mutex.withLock {
            when (event) {
                is LockEvent.ForegroundAppChanged -> handleForegroundAppChanged(event, policy)
                is LockEvent.ScreenStateChanged -> handleScreenStateChanged(event)
                is LockEvent.CredentialVerified -> handleCredentialVerified(event, policy)
                is LockEvent.CredentialFailed -> handleCredentialFailed(event)
                is LockEvent.FakeCrashDismissedToUnlock -> handleFakeCrashDismiss(event)
                is LockEvent.SwitchAuthMethod -> handleSwitchAuthMethod(event)
                is LockEvent.QuickPauseUpdated -> handleQuickPauseUpdated(event)
                is LockEvent.ProtectionStateChanged -> handleProtectionStateChanged(event)
                is LockEvent.TargetLockRemoved -> handleTargetLockRemoved(event)
                LockEvent.ReturnToHomeRequested -> handleReturnHome()
            }
        }
    }

    suspend fun resetForTests() {
        mutex.withLock {
            _state.value = LockState.Idle
            lastHandledEventElapsedMs = 0L
            lastActivePackage = null
            lastVerifiedSessionId = -1L
            sessionCounter.set(0L)
        }
    }

    private suspend fun handleForegroundAppChanged(
        event: LockEvent.ForegroundAppChanged,
        policy: FsmPolicyContext
    ) {
        if (!policy.isCredentialConfigured || !policy.isProtectionEnabled()) {
            val current = _state.value
            if (current is LockState.Locked) {
                _commands.emit(LockCommand.HideLock(unlockedPackage = null, sessionId = current.sessionId))
            }
            _state.value = LockState.Idle
            return
        }

        // Discard stale UsageStats fallback samples that predate a newer Accessibility event.
        if (event.source == DetectionSource.USAGE_STATS && event.elapsedMs < lastHandledEventElapsedMs) {
            return
        }

        // Never allow transient SystemUI / IME / overlay bounces to reset state or unlock apps.
        if (policy.isExcludedTransientPackage(event.packageName)) {
            return
        }

        // Hard exclusion: the background engine must NEVER lock VaultGuard itself.
        // VaultGuard's own UI is protected strictly by the internal auth gate inside MainActivity.
        if (policy.isSelfPackage(event.packageName)) {
            return
        }

        if (event.elapsedMs > lastHandledEventElapsedMs) {
            lastHandledEventElapsedMs = event.elapsedMs
        }

        val current = _state.value

        // Check active Quick Pause.
        if (current is LockState.Paused) {
            if (event.elapsedMs < current.untilElapsedMs) {
                lastActivePackage = event.packageName
                return
            } else {
                _state.value = LockState.Idle
            }
        }

        val refreshedState = _state.value

        // Coalesce bursty duplicate events (e.g., Recents spam) when already locked on the same app.
        if (refreshedState is LockState.Locked && refreshedState.targetPackage == event.packageName) {
            if (event.elapsedMs - refreshedState.detectedAtElapsedMs <= SAME_APP_DEBOUNCE_MS) {
                return
            }
            _commands.emit(
                LockCommand.ShowLock(
                    targetPackage = refreshedState.targetPackage,
                    sessionId = refreshedState.sessionId,
                    showFakeCrash = refreshedState.showFakeCrash,
                    triggerBiometric = !refreshedState.showFakeCrash && policy.biometricEnabled()
                )
            )
            return
        }

        val needsLock = policy.shouldLock(event.packageName, event.elapsedMs)
        val reLockPolicy = policy.reLockPolicy()

        if (!needsLock) {
            lastActivePackage = event.packageName
            when (refreshedState) {
                is LockState.UnlockedGrace -> {
                    val pruned = pruneGraceMap(
                        currentMap = refreshedState.unlockedPackages,
                        newActivePackage = event.packageName,
                        policy = reLockPolicy,
                        elapsedMs = event.elapsedMs
                    )
                    _state.value = if (pruned.isEmpty()) {
                        LockState.Idle
                    } else {
                        LockState.UnlockedGrace(
                            unlockedPackages = pruned,
                            activePackage = event.packageName,
                            lastTransitionElapsedMs = event.elapsedMs
                        )
                    }
                }
                is LockState.Locked -> {
                    // User switched away from the locked app (e.g., to launcher or unlocked app).
                    _commands.emit(LockCommand.HideLock(unlockedPackage = null, sessionId = refreshedState.sessionId))
                    _state.value = LockState.Idle
                }
                else -> Unit
            }
            return
        }

        // Target package requires protection: check valid grace lease.
        if (refreshedState is LockState.UnlockedGrace) {
            val expiry = refreshedState.unlockedPackages[event.packageName]
            val leaseValid = when {
                expiry == null -> false
                reLockPolicy.mode == ReLockMode.IMMEDIATE -> refreshedState.activePackage == event.packageName
                reLockPolicy.mode == ReLockMode.SCREEN_OFF -> expiry == Long.MAX_VALUE
                else -> event.elapsedMs < expiry
            }

            if (leaseValid) {
                lastActivePackage = event.packageName
                _state.value = refreshedState.copy(
                    activePackage = event.packageName,
                    lastTransitionElapsedMs = event.elapsedMs
                )
                return
            }
        }

        // No valid lease -> immediately lock with 0 ms debounce.
        lastActivePackage = event.packageName
        enterLockedState(
            targetPackage = event.packageName,
            elapsedMs = event.elapsedMs,
            policy = policy
        )
    }

    private suspend fun enterLockedState(
        targetPackage: String,
        elapsedMs: Long,
        policy: FsmPolicyContext
    ) {
        val nextSession = sessionCounter.incrementAndGet()
        val showFakeCrash = policy.fakeCrashEnabled() && !policy.isSelfPackage(targetPackage)
        val initialFailures = policy.initialFailedAttempts()
        val initialLockout = policy.initialLockoutUntilMs().takeIf { it > elapsedMs } ?: 0L
        _state.value = LockState.Locked(
            targetPackage = targetPackage,
            sessionId = nextSession,
            detectedAtElapsedMs = elapsedMs,
            failedAttempts = initialFailures,
            lockoutUntilElapsedMs = initialLockout,
            showFakeCrash = showFakeCrash,
            authMethod = policy.defaultAuthMethod()
        )
        _commands.emit(
            LockCommand.ShowLock(
                targetPackage = targetPackage,
                sessionId = nextSession,
                showFakeCrash = showFakeCrash,
                triggerBiometric = !showFakeCrash && policy.biometricEnabled() && initialLockout == 0L
            )
        )
    }

    private suspend fun handleScreenStateChanged(event: LockEvent.ScreenStateChanged) {
        if (!event.isScreenOn) {
            val current = _state.value
            if (current is LockState.Locked) {
                // Keep lock active when screen turns off; hide UI only on unlock/home.
                return
            }
            if (current is LockState.UnlockedGrace) {
                _state.value = LockState.Idle
            }
            lastActivePackage = null
        }
    }

    private suspend fun handleCredentialVerified(
        event: LockEvent.CredentialVerified,
        policy: FsmPolicyContext
    ) {
        val current = _state.value
        if (current !is LockState.Locked) return
        // Authoritative session + package check prevents rapid app-switch bypass.
        if (current.targetPackage != event.targetPackage || current.sessionId != event.sessionId) {
            return
        }

        val reLock = policy.reLockPolicy()
        val expiry = when (reLock.mode) {
            ReLockMode.IMMEDIATE -> event.elapsedMs
            ReLockMode.SCREEN_OFF -> Long.MAX_VALUE
            ReLockMode.GRACE_PERIOD -> event.elapsedMs + reLock.gracePeriodSeconds.coerceAtLeast(5) * 1000L
        }

        _state.value = LockState.UnlockedGrace(
            unlockedPackages = mapOf(event.targetPackage to expiry),
            activePackage = event.targetPackage,
            lastTransitionElapsedMs = event.elapsedMs
        )
        lastVerifiedSessionId = event.sessionId
        _commands.emit(LockCommand.HideLock(unlockedPackage = event.targetPackage, sessionId = event.sessionId))
    }

    private suspend fun handleCredentialFailed(event: LockEvent.CredentialFailed) {
        val current = _state.value
        if (current !is LockState.Locked) return
        if (current.targetPackage != event.targetPackage || current.sessionId != event.sessionId) {
            return
        }
        _state.value = current.copy(
            failedAttempts = event.consecutiveFailures,
            lockoutUntilElapsedMs = event.lockoutUntilElapsedMs
        )
        if (event.shouldCaptureIntruder) {
            _commands.emit(
                LockCommand.CaptureIntruderSelfie(
                    targetPackage = current.targetPackage,
                    failedAttemptCount = event.consecutiveFailures,
                    authMethod = current.authMethod
                )
            )
        }
    }

    private fun handleFakeCrashDismiss(event: LockEvent.FakeCrashDismissedToUnlock) {
        val current = _state.value
        if (current !is LockState.Locked) return
        if (current.targetPackage != event.targetPackage || current.sessionId != event.sessionId) return
        _state.value = current.copy(showFakeCrash = false)
    }

    private fun handleSwitchAuthMethod(event: LockEvent.SwitchAuthMethod) {
        val current = _state.value
        if (current !is LockState.Locked) return
        if (current.targetPackage != event.targetPackage || current.sessionId != event.sessionId) return
        _state.value = current.copy(authMethod = event.authMethod)
    }

    private suspend fun handleQuickPauseUpdated(event: LockEvent.QuickPauseUpdated) {
        val until = event.pausedUntilElapsedMs
        if (until != null && until > event.elapsedMs) {
            val current = _state.value
            if (current is LockState.Locked) {
                _commands.emit(LockCommand.HideLock(unlockedPackage = current.targetPackage, sessionId = current.sessionId))
            }
            _state.value = LockState.Paused(untilElapsedMs = until)
        } else if (_state.value is LockState.Paused) {
            _state.value = LockState.Idle
        }
    }

    private suspend fun handleProtectionStateChanged(event: LockEvent.ProtectionStateChanged) {
        if (!event.enabled) {
            val current = _state.value
            if (current is LockState.Locked) {
                _commands.emit(LockCommand.HideLock(unlockedPackage = current.targetPackage, sessionId = current.sessionId))
            }
            _state.value = LockState.Idle
            lastActivePackage = null
        }
    }

    private suspend fun handleTargetLockRemoved(event: LockEvent.TargetLockRemoved) {
        val current = _state.value
        if (current is LockState.Locked && current.targetPackage == event.packageName) {
            _commands.emit(LockCommand.HideLock(unlockedPackage = null, sessionId = current.sessionId))
            _state.value = LockState.Idle
        }
    }

    private suspend fun handleReturnHome() {
        val current = _state.value
        if (current is LockState.Locked) {
            _commands.emit(LockCommand.HideLock(unlockedPackage = null, sessionId = current.sessionId))
            _state.value = LockState.Idle
        }
        _commands.emit(LockCommand.NavigateHome)
    }

    private fun pruneGraceMap(
        currentMap: Map<String, Long>,
        newActivePackage: String,
        policy: ReLockPolicy,
        elapsedMs: Long
    ): Map<String, Long> {
        return when (policy.mode) {
            ReLockMode.IMMEDIATE -> emptyMap()
            ReLockMode.SCREEN_OFF -> currentMap.filterValues { it == Long.MAX_VALUE }
            ReLockMode.GRACE_PERIOD -> currentMap.filter { (_, expiry) ->
                expiry > elapsedMs
            }
        }
    }

    companion object {
        private const val SAME_APP_DEBOUNCE_MS = 45L
    }
}
