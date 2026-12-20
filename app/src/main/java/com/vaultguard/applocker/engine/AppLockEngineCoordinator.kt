package com.vaultguard.applocker.engine

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PendingIntentCompat
import com.vaultguard.applocker.R
import com.vaultguard.applocker.core.fsm.FsmPolicyContext
import com.vaultguard.applocker.core.fsm.LockStateMachine
import com.vaultguard.applocker.core.util.NotificationChannels
import com.vaultguard.applocker.core.util.PackageExclusions
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.DetectionSource
import com.vaultguard.applocker.domain.model.LockCommand
import com.vaultguard.applocker.domain.model.LockEvent
import com.vaultguard.applocker.domain.model.LockProfile
import com.vaultguard.applocker.domain.model.LockState
import com.vaultguard.applocker.domain.model.VaultSettings
import com.vaultguard.applocker.domain.repository.AppLockRepository
import com.vaultguard.applocker.domain.repository.AuthRepository
import com.vaultguard.applocker.domain.repository.IntruderRepository
import com.vaultguard.applocker.domain.repository.ProfileRepository
import com.vaultguard.applocker.domain.repository.SettingsRepository
import com.vaultguard.applocker.domain.usecase.EvaluateLockPolicyUseCase
import com.vaultguard.applocker.domain.usecase.LockPolicySnapshot
import com.vaultguard.applocker.ui.lock.LockActivity
import com.vaultguard.applocker.ui.main.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class SelfGateResult {
    NOT_REQUIRED,
    PAUSED_BYPASS,
    ALREADY_UNLOCKED,
    LOCK_PROMPTED
}

/**
 * Process-scoped coordinator bridging Accessibility, UsageStats fallback,
 * screen broadcasts, Room/DataStore policy caches, overlay shield, and LockActivity.
 */
class AppLockEngineCoordinator(
    private val context: Context,
    private val appLockRepository: AppLockRepository,
    private val profileRepository: ProfileRepository,
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    private val intruderRepository: IntruderRepository,
    private val evaluateLockPolicy: EvaluateLockPolicyUseCase,
    private val packageExclusions: PackageExclusions,
    val stateMachine: LockStateMachine,
    private val overlayController: LockOverlayController
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)

    private val cachedLockedPackages = MutableStateFlow<Set<String>>(emptySet())
    private val cachedProfiles = MutableStateFlow<List<LockProfile>>(emptyList())
    private val cachedSettings = MutableStateFlow(VaultSettings())
    private val cachedLockoutUntilElapsedMs = AtomicLong(0L)
    private val cachedFailures = AtomicLong(0L)

    @Volatile
    private var settingsGrantUntilElapsedMs: Long = 0L

    @Volatile
    private var cachedTriggerBiometricSession: Long = -1L

    private val _captureRequests = MutableSharedFlow<LockCommand.CaptureIntruderSelfie>(
        replay = 0,
        extraBufferCapacity = 16
    )
    val captureRequests: SharedFlow<LockCommand.CaptureIntruderSelfie> = _captureRequests.asSharedFlow()

    /**
     * Monotonic counter incremented atomically inside the FSM mutex whenever a credential
     * check succeeds for VaultGuard itself. Immune to lifecycle pauses and transient
     * Accessibility/UsageStats events that reset LockState.UnlockedGrace to Idle.
     */
    private val _selfUnlockCount = MutableStateFlow(0L)
    val selfUnlockCount: StateFlow<Long> = _selfUnlockCount.asStateFlow()

    private val _selfLockLaunchFailed = MutableStateFlow(false)
    val selfLockLaunchFailed: StateFlow<Boolean> = _selfLockLaunchFailed.asStateFlow()

    val lockState: StateFlow<LockState> = stateMachine.state

    fun startIfNeeded() {
        if (!started.compareAndSet(false, true)) return

        scope.launch {
            profileRepository.ensureDefaultProfiles()
            appLockRepository.refreshInstalledApps()
            refreshFailureCache()
        }

        appLockRepository.lockedPackageNames
            .onEach { cachedLockedPackages.value = it }
            .catch { /* keep last known safe snapshot */ }
            .launchIn(scope)

        profileRepository.profiles
            .onEach { cachedProfiles.value = it }
            .catch { /* keep last known safe snapshot */ }
            .launchIn(scope)

        settingsRepository.settings
            .onEach { newSettings ->
                val prevPause = cachedSettings.value.quickPauseState
                cachedSettings.value = newSettings
                if (prevPause.pausedUntilElapsedMs != newSettings.quickPauseState.pausedUntilElapsedMs) {
                    val now = SystemClock.elapsedRealtime()
                    stateMachine.dispatch(
                        LockEvent.QuickPauseUpdated(
                            pausedUntilElapsedMs = if (newSettings.quickPauseState.isPaused) {
                                newSettings.quickPauseState.pausedUntilElapsedMs
                            } else {
                                null
                            },
                            elapsedMs = now
                        ),
                        buildPolicyContext()
                    )
                }
            }
            .catch { /* keep last known safe snapshot */ }
            .launchIn(scope)

        stateMachine.commands
            .onEach(::handleCommand)
            .launchIn(scope)
    }

    fun grantTemporarySettingsAccess(durationMs: Long = SETTINGS_GRANT_WINDOW_MS) {
        settingsGrantUntilElapsedMs = SystemClock.elapsedRealtime() + durationMs
    }

    fun revokeTemporarySettingsAccess() {
        settingsGrantUntilElapsedMs = 0L
    }

    fun onForegroundAppDetected(packageName: String, source: DetectionSource) {
        startIfNeeded()
        val nowElapsed = SystemClock.elapsedRealtime()
        scope.launch {
            stateMachine.commandSubscriptionCount.first { it > 0 }
            stateMachine.dispatch(
                LockEvent.ForegroundAppChanged(
                    packageName = packageName,
                    source = source,
                    elapsedMs = nowElapsed
                ),
                buildPolicyContext()
            )
        }
    }

    fun onScreenStateChanged(isScreenOn: Boolean) {
        startIfNeeded()
        val nowElapsed = SystemClock.elapsedRealtime()
        if (!isScreenOn) {
            revokeTemporarySettingsAccess()
        }
        scope.launch {
            stateMachine.dispatch(
                LockEvent.ScreenStateChanged(isScreenOn = isScreenOn, elapsedMs = nowElapsed),
                buildPolicyContext()
            )
        }
    }

    /**
     * Authoritatively evaluates VaultGuard self-lock on launch using fresh DataStore settings
     * rather than cached Flow state, avoiding cold-start deadlocks on a perpetual spinner.
     */
    suspend fun ensureSelfLockForVaultGuardLaunch(): SelfGateResult {
        startIfNeeded()
        val settings = settingsRepository.getSettingsSnapshot()
        cachedSettings.value = settings

        if (!settings.isCredentialConfigured || !settings.lockVaultGuardOnLaunch) {
            _selfLockLaunchFailed.value = false
            return SelfGateResult.NOT_REQUIRED
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        val currentState = stateMachine.state.value
        val pausedInFsm = currentState is LockState.Paused && nowElapsed < currentState.untilElapsedMs
        val pausedInSettings = settings.quickPauseState.isPaused &&
            settings.quickPauseState.pausedUntilElapsedMs > nowElapsed
        if (pausedInFsm || pausedInSettings) {
            _selfLockLaunchFailed.value = false
            return SelfGateResult.PAUSED_BYPASS
        }

        if (currentState is LockState.Locked && currentState.targetPackage == context.packageName) {
            // Re-present LockActivity in case it was dismissed or backgrounded without unlocking.
            val launched = launchLockActivity(currentState.targetPackage, currentState.sessionId)
            _selfLockLaunchFailed.value = !launched
            return SelfGateResult.LOCK_PROMPTED
        }

        stateMachine.commandSubscriptionCount.first { it > 0 }
        stateMachine.dispatch(
            LockEvent.ForegroundAppChanged(
                packageName = context.packageName,
                source = DetectionSource.SELF_LAUNCH,
                elapsedMs = nowElapsed
            ),
            buildPolicyContext(settingsOverride = settings)
        )
        return SelfGateResult.LOCK_PROMPTED
    }

    fun consumeBiometricAutoTrigger(sessionId: Long): Boolean {
        val matches = cachedTriggerBiometricSession == sessionId
        if (matches) cachedTriggerBiometricSession = -1L
        return matches
    }

    suspend fun notifyCredentialVerified(targetPackage: String, sessionId: Long): Boolean {
        cachedFailures.set(0L)
        cachedLockoutUntilElapsedMs.set(0L)
        stateMachine.dispatch(
            LockEvent.CredentialVerified(
                targetPackage = targetPackage,
                sessionId = sessionId,
                elapsedMs = SystemClock.elapsedRealtime()
            ),
            buildPolicyContext()
        )
        return stateMachine.lastVerifiedSessionId == sessionId
    }

    suspend fun notifyCredentialFailed(
        targetPackage: String,
        sessionId: Long,
        consecutiveFailures: Int,
        lockoutUntilElapsedMs: Long,
        shouldCaptureIntruder: Boolean
    ) {
        cachedFailures.set(consecutiveFailures.toLong())
        cachedLockoutUntilElapsedMs.set(lockoutUntilElapsedMs)
        stateMachine.dispatch(
            LockEvent.CredentialFailed(
                targetPackage = targetPackage,
                sessionId = sessionId,
                consecutiveFailures = consecutiveFailures,
                lockoutUntilElapsedMs = lockoutUntilElapsedMs,
                shouldCaptureIntruder = shouldCaptureIntruder
            ),
            buildPolicyContext()
        )
    }

    suspend fun revealRealUnlockFromFakeCrash(targetPackage: String, sessionId: Long) {
        stateMachine.dispatch(
            LockEvent.FakeCrashDismissedToUnlock(targetPackage, sessionId),
            buildPolicyContext()
        )
    }

    suspend fun switchAuthMethod(targetPackage: String, sessionId: Long, method: AuthMethod) {
        stateMachine.dispatch(
            LockEvent.SwitchAuthMethod(targetPackage, sessionId, method),
            buildPolicyContext()
        )
    }

    suspend fun requestNavigateHome() {
        stateMachine.dispatch(LockEvent.ReturnToHomeRequested, buildPolicyContext())
    }

    fun requestNavigateHomeAsync() {
        scope.launch {
            requestNavigateHome()
        }
    }

    suspend fun onPackageRemoved(packageName: String) {
        appLockRepository.removeUninstalledPackage(packageName)
        stateMachine.dispatch(
            LockEvent.TargetLockRemoved(packageName, SystemClock.elapsedRealtime()),
            buildPolicyContext()
        )
    }

    suspend fun onPackageAdded() {
        appLockRepository.refreshInstalledApps()
    }

    suspend fun refreshFailureCache() {
        cachedFailures.set(authRepository.getConsecutiveFailures().toLong())
        cachedLockoutUntilElapsedMs.set(authRepository.getLockoutUntilElapsedMs())
    }

    suspend fun recordIntruderAndAlert(
        packageName: String,
        failedAttempts: Int,
        authMethod: AuthMethod,
        encryptedPhotoPath: String?
    ) {
        val label = appLockRepository.getAppLabel(packageName)
        intruderRepository.recordIntruder(
            packageName = packageName,
            appLabel = label,
            failedAttemptCount = failedAttempts,
            authMethodUsed = authMethod,
            encryptedPhotoPath = encryptedPhotoPath
        )
        postIntruderNotification(label, failedAttempts)
    }

    fun getCurrentSettingsSnapshot(): VaultSettings = cachedSettings.value

    fun isCurrentlyPaused(): Boolean {
        val state = stateMachine.state.value
        val now = SystemClock.elapsedRealtime()
        return (state is LockState.Paused && now < state.untilElapsedMs) ||
            (cachedSettings.value.quickPauseState.isPaused &&
                cachedSettings.value.quickPauseState.pausedUntilElapsedMs > now)
    }

    private fun buildPolicyContext(settingsOverride: VaultSettings? = null): FsmPolicyContext {
        val activeSettings = settingsOverride ?: cachedSettings.value
        return FsmPolicyContext(
            isCredentialConfigured = activeSettings.isCredentialConfigured,
            shouldLock = { pkg, elapsedMs ->
                val snapshot = LockPolicySnapshot(
                    directlyLockedPackages = cachedLockedPackages.value,
                    profiles = cachedProfiles.value,
                    settings = activeSettings,
                    selfPackageName = context.packageName,
                    protectedSettingsPackages = PackageExclusions.PROTECTED_SETTINGS_PACKAGES,
                    settingsGrantUntilElapsedMs = settingsGrantUntilElapsedMs
                )
                evaluateLockPolicy.shouldLockPackage(
                    packageName = pkg,
                    snapshot = snapshot,
                    excludedPackages = packageExclusions.getExcludedTransientPackages(elapsedMs),
                    nowDateTime = ZonedDateTime.now(),
                    nowElapsedMs = elapsedMs
                )
            },
            isExcludedTransientPackage = { pkg ->
                pkg in packageExclusions.getExcludedTransientPackages(SystemClock.elapsedRealtime())
            },
            isSelfPackage = { pkg -> pkg == context.packageName },
            reLockPolicy = { activeSettings.reLockPolicy },
            defaultAuthMethod = { activeSettings.primaryAuthMethod },
            fakeCrashEnabled = { activeSettings.fakeCrashMode },
            biometricEnabled = { activeSettings.biometricEnabled },
            initialLockoutUntilMs = { cachedLockoutUntilElapsedMs.get() },
            initialFailedAttempts = { cachedFailures.get().toInt() },
            onSelfUnlocked = {
                _selfLockLaunchFailed.value = false
                _selfUnlockCount.value += 1L
            }
        )
    }

    private suspend fun handleCommand(command: LockCommand) {
        when (command) {
            is LockCommand.ShowLock -> {
                if (command.triggerBiometric) {
                    cachedTriggerBiometricSession = command.sessionId
                } else {
                    cachedTriggerBiometricSession = -1L
                }
                val isSelfLock = command.targetPackage == context.packageName
                if (cachedSettings.value.overlayShieldEnabled && !command.showFakeCrash && !isSelfLock) {
                    overlayController.showShield()
                }
                val launched = launchLockActivity(command.targetPackage, command.sessionId)
                if (isSelfLock) {
                    _selfLockLaunchFailed.value = !launched
                }
            }
            is LockCommand.HideLock -> {
                cachedTriggerBiometricSession = -1L
                overlayController.hideShield()
            }
            is LockCommand.CaptureIntruderSelfie -> {
                _captureRequests.emit(command)
            }
            LockCommand.NavigateHome -> {
                overlayController.hideShield()
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                runCatching { context.startActivity(homeIntent) }
            }
        }
    }

    private fun launchLockActivity(targetPackage: String, sessionId: Long): Boolean {
        val intent = Intent(context, LockActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            putExtra(LockActivity.EXTRA_TARGET_PACKAGE, targetPackage)
            putExtra(LockActivity.EXTRA_SESSION_ID, sessionId)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    private fun postIntruderNotification(appLabel: String, attempts: Int) {
        NotificationChannels.ensureCreated(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntentCompat.getActivity(
            context,
            NotificationChannels.INTRUDER_NOTIFICATION_ID,
            openIntent,
            0,
            false
        )
        val notif = NotificationCompat.Builder(context, NotificationChannels.SECURITY_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(context.getString(R.string.notif_intruder_title))
            .setContentText(context.getString(R.string.notif_intruder_text, attempts, appLabel))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(NotificationChannels.INTRUDER_NOTIFICATION_ID, notif)
        }
    }

    companion object {
        private const val SETTINGS_GRANT_WINDOW_MS = 60_000L
    }
}
