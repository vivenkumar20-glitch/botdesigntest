package com.vaultguard.applocker.core.fsm

import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.DetectionSource
import com.vaultguard.applocker.domain.model.LockCommand
import com.vaultguard.applocker.domain.model.LockEvent
import com.vaultguard.applocker.domain.model.LockState
import com.vaultguard.applocker.domain.model.ReLockMode
import com.vaultguard.applocker.domain.model.ReLockPolicy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LockStateMachineTest {

    private fun testPolicy(
        locked: Set<String> = setOf("com.bank.app", "com.social.app"),
        transient: Set<String> = setOf("com.android.systemui", "com.google.android.inputmethod.latin"),
        selfPkg: String = "com.vaultguard.applocker",
        reLockPolicy: ReLockPolicy = ReLockPolicy(ReLockMode.IMMEDIATE, 30),
        fakeCrash: Boolean = false
    ) = FsmPolicyContext(
        isCredentialConfigured = true,
        shouldLock = { pkg, _ -> pkg in locked },
        isExcludedTransientPackage = { pkg -> pkg in transient },
        isSelfPackage = { pkg -> pkg == selfPkg },
        reLockPolicy = { reLockPolicy },
        defaultAuthMethod = { AuthMethod.PIN },
        fakeCrashEnabled = { fakeCrash },
        biometricEnabled = { true }
    )

    @Test
    fun rapidAppSwitch_mismatchedSessionIdCannotUnlockNewApp() = runTest {
        val fsm = LockStateMachine()
        val policy = testPolicy()

        fsm.dispatch(LockEvent.ForegroundAppChanged("com.bank.app", DetectionSource.ACCESSIBILITY, 1_000L), policy)
        val firstLock = fsm.state.value as LockState.Locked
        assertEquals("com.bank.app", firstLock.targetPackage)

        // Rapid switch to second locked app before user unlocks first.
        fsm.dispatch(LockEvent.ForegroundAppChanged("com.social.app", DetectionSource.ACCESSIBILITY, 1_010L), policy)
        val secondLock = fsm.state.value as LockState.Locked
        assertEquals("com.social.app", secondLock.targetPackage)
        assertTrue(secondLock.sessionId > firstLock.sessionId)

        // Stale credential verification from first session MUST be rejected.
        fsm.dispatch(LockEvent.CredentialVerified("com.bank.app", firstLock.sessionId, 1_020L), policy)
        val stillLocked = fsm.state.value as LockState.Locked
        assertEquals("com.social.app", stillLocked.targetPackage)
        assertEquals(secondLock.sessionId, stillLocked.sessionId)

        // Valid verification for current session succeeds.
        fsm.dispatch(LockEvent.CredentialVerified("com.social.app", secondLock.sessionId, 1_030L), policy)
        assertTrue(fsm.state.value is LockState.UnlockedGrace)
    }

    @Test
    fun staleUsageStatsEvent_ignoredAfterNewerAccessibilityEvent() = runTest {
        val fsm = LockStateMachine()
        val policy = testPolicy()

        fsm.dispatch(LockEvent.ForegroundAppChanged("com.android.launcher", DetectionSource.ACCESSIBILITY, 2_000L), policy)
        fsm.dispatch(LockEvent.ForegroundAppChanged("com.bank.app", DetectionSource.USAGE_STATS, 1_500L), policy)

        assertEquals(LockState.Idle, fsm.state.value)
    }

    @Test
    fun transientSystemUiAndIme_doNotRevokeUnlockedLease() = runTest {
        val fsm = LockStateMachine()
        val policy = testPolicy(reLockPolicy = ReLockPolicy(ReLockMode.IMMEDIATE))

        fsm.dispatch(LockEvent.ForegroundAppChanged("com.bank.app", DetectionSource.ACCESSIBILITY, 1_000L), policy)
        val locked = fsm.state.value as LockState.Locked
        fsm.dispatch(LockEvent.CredentialVerified("com.bank.app", locked.sessionId, 1_100L), policy)

        // Transient IME + SystemUI bounce must keep UnlockedGrace intact.
        fsm.dispatch(LockEvent.ForegroundAppChanged("com.google.android.inputmethod.latin", DetectionSource.ACCESSIBILITY, 1_200L), policy)
        fsm.dispatch(LockEvent.ForegroundAppChanged("com.android.systemui", DetectionSource.ACCESSIBILITY, 1_250L), policy)
        assertTrue(fsm.state.value is LockState.UnlockedGrace)

        // Returning to launcher immediately revokes IMMEDIATE lease.
        fsm.dispatch(LockEvent.ForegroundAppChanged("com.android.launcher", DetectionSource.ACCESSIBILITY, 1_500L), policy)
        assertEquals(LockState.Idle, fsm.state.value)
    }

    @Test
    fun screenOff_clearsScreenOffAndGraceLeases() = runTest {
        val fsm = LockStateMachine()
        val policy = testPolicy(reLockPolicy = ReLockPolicy(ReLockMode.SCREEN_OFF))

        fsm.dispatch(LockEvent.ForegroundAppChanged("com.bank.app", DetectionSource.ACCESSIBILITY, 1_000L), policy)
        val locked = fsm.state.value as LockState.Locked
        fsm.dispatch(LockEvent.CredentialVerified("com.bank.app", locked.sessionId, 1_100L), policy)
        assertTrue(fsm.state.value is LockState.UnlockedGrace)

        fsm.dispatch(LockEvent.ScreenStateChanged(isScreenOn = false, elapsedMs = 5_000L), policy)
        assertEquals(LockState.Idle, fsm.state.value)
    }

    @Test
    fun gracePeriod_allowsReentryBeforeExpiryAndLocksAfter() = runTest {
        val fsm = LockStateMachine()
        val policy = testPolicy(reLockPolicy = ReLockPolicy(ReLockMode.GRACE_PERIOD, gracePeriodSeconds = 30))

        fsm.dispatch(LockEvent.ForegroundAppChanged("com.bank.app", DetectionSource.ACCESSIBILITY, 1_000L), policy)
        val locked = fsm.state.value as LockState.Locked
        fsm.dispatch(LockEvent.CredentialVerified("com.bank.app", locked.sessionId, 2_000L), policy)

        // Switch away and return after 10s -> stays unlocked.
        fsm.dispatch(LockEvent.ForegroundAppChanged("com.android.launcher", DetectionSource.ACCESSIBILITY, 5_000L), policy)
        fsm.dispatch(LockEvent.ForegroundAppChanged("com.bank.app", DetectionSource.ACCESSIBILITY, 12_000L), policy)
        assertTrue(fsm.state.value is LockState.UnlockedGrace)

        // Return after 35s (> 30s grace) -> re-locked.
        fsm.dispatch(LockEvent.ForegroundAppChanged("com.bank.app", DetectionSource.ACCESSIBILITY, 37_000L), policy)
        assertTrue(fsm.state.value is LockState.Locked)
    }

    @Test
    fun intruderCaptureCommand_emittedWhenThresholdFlagged() = runTest {
        val fsm = LockStateMachine()
        val policy = testPolicy()
        val commands = mutableListOf<LockCommand>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            fsm.commands.collect { commands.add(it) }
        }

        fsm.dispatch(LockEvent.ForegroundAppChanged("com.bank.app", DetectionSource.ACCESSIBILITY, 1_000L), policy)
        val locked = fsm.state.value as LockState.Locked
        fsm.dispatch(
            LockEvent.CredentialFailed("com.bank.app", locked.sessionId, 3, 0L, shouldCaptureIntruder = true),
            policy
        )

        assertTrue(commands.any { it is LockCommand.CaptureIntruderSelfie && it.failedAttemptCount == 3 })
        collectJob.cancel()
    }

    @Test
    fun fakeCrashReveal_updatesLockedStateCleanly() = runTest {
        val fsm = LockStateMachine()
        val policy = testPolicy(fakeCrash = true)

        fsm.dispatch(LockEvent.ForegroundAppChanged("com.bank.app", DetectionSource.ACCESSIBILITY, 1_000L), policy)
        val locked = fsm.state.value as LockState.Locked
        assertTrue(locked.showFakeCrash)

        fsm.dispatch(LockEvent.FakeCrashDismissedToUnlock("com.bank.app", locked.sessionId), policy)
        val revealed = fsm.state.value as LockState.Locked
        assertEquals(false, revealed.showFakeCrash)
    }

    @Test
    fun selfPackage_neverLockedByBackgroundFsm() = runTest {
        val fsm = LockStateMachine()
        val policy = testPolicy(locked = setOf("com.vaultguard.applocker", "com.bank.app"))

        fsm.dispatch(
            LockEvent.ForegroundAppChanged("com.vaultguard.applocker", DetectionSource.ACCESSIBILITY, 1_000L),
            policy
        )
        assertEquals(LockState.Idle, fsm.state.value)

        fsm.dispatch(
            LockEvent.ForegroundAppChanged("com.vaultguard.applocker", DetectionSource.SELF_LAUNCH, 1_050L),
            policy
        )
        assertEquals(LockState.Idle, fsm.state.value)
    }

    @Test
    fun protectionDisabled_immediatelyUnlocksAndSuppressesLocks() = runTest {
        var enabled = true
        val fsm = LockStateMachine()
        val commands = mutableListOf<LockCommand>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            fsm.commands.collect { commands.add(it) }
        }
        val policy = FsmPolicyContext(
            isCredentialConfigured = true,
            isProtectionEnabled = { enabled },
            shouldLock = { pkg, _ -> pkg == "com.bank.app" },
            isExcludedTransientPackage = { false },
            isSelfPackage = { pkg -> pkg == "com.vaultguard.applocker" },
            reLockPolicy = { ReLockPolicy(ReLockMode.IMMEDIATE) },
            defaultAuthMethod = { AuthMethod.PIN },
            fakeCrashEnabled = { false },
            biometricEnabled = { true }
        )

        fsm.dispatch(
            LockEvent.ForegroundAppChanged("com.bank.app", DetectionSource.ACCESSIBILITY, 1_000L),
            policy
        )
        assertTrue(fsm.state.value is LockState.Locked)

        enabled = false
        fsm.dispatch(LockEvent.ProtectionStateChanged(enabled = false, elapsedMs = 1_100L), policy)
        assertEquals(LockState.Idle, fsm.state.value)
        assertTrue(commands.any { it is LockCommand.HideLock })

        // New foreground events while protection is disabled must remain Idle.
        fsm.dispatch(
            LockEvent.ForegroundAppChanged("com.bank.app", DetectionSource.ACCESSIBILITY, 1_200L),
            policy
        )
        assertEquals(LockState.Idle, fsm.state.value)
        collectJob.cancel()
    }
}
