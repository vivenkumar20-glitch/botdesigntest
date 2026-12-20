package com.vaultguard.applocker.ui.lock

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vaultguard.applocker.core.util.AppIconCache
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.AuthVerificationResult
import com.vaultguard.applocker.domain.model.LockState
import com.vaultguard.applocker.domain.repository.AppLockRepository
import com.vaultguard.applocker.domain.repository.AuthRepository
import com.vaultguard.applocker.domain.repository.SettingsRepository
import com.vaultguard.applocker.domain.usecase.VerifyCredentialUseCase
import com.vaultguard.applocker.engine.AppLockEngineCoordinator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LockUiState(
    val targetPackage: String = "",
    val targetAppLabel: String = "Protected app",
    val sessionId: Long = -1L,
    val showFakeCrash: Boolean = false,
    val activeAuthMethod: AuthMethod = AuthMethod.PIN,
    val pinConfigured: Boolean = false,
    val patternConfigured: Boolean = false,
    val pinLength: Int = 4,
    val enteredDigits: String = "",
    val scrambleKeypad: Boolean = true,
    val scrambleSeed: Int = 0,
    val invisiblePatternLine: Boolean = false,
    val biometricEnabled: Boolean = true,
    val statusMessage: String? = null,
    val isErrorStatus: Boolean = false,
    val errorPulse: Int = 0,
    val failedAttempts: Int = 0,
    val lockoutRemainingSeconds: Int = 0,
    val isVerifying: Boolean = false,
    val isUnlocked: Boolean = false
)

class LockViewModel(
    private val coordinator: AppLockEngineCoordinator,
    private val appLockRepository: AppLockRepository,
    private val authRepository: AuthRepository,
    private val settingsRepository: SettingsRepository,
    private val verifyCredentialUseCase: VerifyCredentialUseCase,
    val iconCache: AppIconCache
) : ViewModel() {

    private val _uiState = MutableStateFlow(LockUiState())
    val uiState: StateFlow<LockUiState> = _uiState.asStateFlow()

    private var lockoutTickerJob: Job? = null
    private var lastObservedSessionId: Long = -1L

    init {
        viewModelScope.launch {
            val pinOk = authRepository.isPinConfigured()
            val patternOk = authRepository.isPatternConfigured()
            val settings = settingsRepository.getSettingsSnapshot()
            _uiState.update {
                it.copy(
                    pinConfigured = pinOk,
                    patternConfigured = patternOk,
                    pinLength = settings.pinLength,
                    scrambleKeypad = settings.scrambleKeypad,
                    invisiblePatternLine = settings.invisiblePatternLine,
                    biometricEnabled = settings.biometricEnabled,
                    activeAuthMethod = resolveAvailableMethod(settings.primaryAuthMethod, pinOk, patternOk)
                )
            }
        }

        viewModelScope.launch {
            coordinator.lockState.collect { state ->
                when (state) {
                    is LockState.Locked -> {
                        val isNewSession = state.sessionId != lastObservedSessionId
                        lastObservedSessionId = state.sessionId
                        val settings = coordinator.getCurrentSettingsSnapshot()
                        val pinOk = authRepository.isPinConfigured()
                        val patternOk = authRepository.isPatternConfigured()
                        val appLabel = appLockRepository.getAppLabel(state.targetPackage)
                        val remainingMs = (state.lockoutUntilElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                        val preferred = resolveAvailableMethod(state.authMethod, pinOk, patternOk)

                        _uiState.update { current ->
                            current.copy(
                                targetPackage = state.targetPackage,
                                targetAppLabel = appLabel,
                                sessionId = state.sessionId,
                                showFakeCrash = state.showFakeCrash,
                                activeAuthMethod = preferred,
                                pinConfigured = pinOk,
                                patternConfigured = patternOk,
                                pinLength = settings.pinLength,
                                scrambleKeypad = settings.scrambleKeypad,
                                scrambleSeed = if (isNewSession) current.scrambleSeed + 1 else current.scrambleSeed,
                                invisiblePatternLine = settings.invisiblePatternLine,
                                biometricEnabled = settings.biometricEnabled,
                                failedAttempts = state.failedAttempts,
                                enteredDigits = if (isNewSession) "" else current.enteredDigits,
                                statusMessage = if (isNewSession) null else current.statusMessage,
                                isErrorStatus = if (isNewSession) false else current.isErrorStatus,
                                isUnlocked = false
                            )
                        }
                        if (remainingMs > 0L) {
                            startLockoutCountdown(state.lockoutUntilElapsedMs)
                        }
                    }
                    is LockState.UnlockedGrace -> {
                        val target = _uiState.value.targetPackage
                        if (lastObservedSessionId != -1L &&
                            (state.activePackage == target || target in state.unlockedPackages)
                        ) {
                            _uiState.update { it.copy(isUnlocked = true) }
                        }
                    }
                    is LockState.Paused -> {
                        _uiState.update { it.copy(isUnlocked = true) }
                    }
                    LockState.Idle -> {
                        if (lastObservedSessionId != -1L) {
                            _uiState.update { it.copy(isUnlocked = true) }
                        }
                    }
                }
            }
        }
    }

    fun onDigitEntered(digit: Int) {
        val current = _uiState.value
        if (current.isVerifying || current.lockoutRemainingSeconds > 0 || current.showFakeCrash) return
        if (current.enteredDigits.length >= current.pinLength) return

        val updated = current.enteredDigits + digit.toString()
        _uiState.update { it.copy(enteredDigits = updated, statusMessage = null, isErrorStatus = false) }
        if (updated.length == current.pinLength) {
            verifyCurrentPin(updated)
        }
    }

    fun onBackspace() {
        _uiState.update { state ->
            if (state.enteredDigits.isEmpty()) state
            else state.copy(enteredDigits = state.enteredDigits.dropLast(1))
        }
    }

    fun onPatternCompleted(nodes: List<Int>) {
        val current = _uiState.value
        if (current.isVerifying || current.lockoutRemainingSeconds > 0 || current.showFakeCrash) return
        if (nodes.size < 4) {
            _uiState.update {
                it.copy(
                    statusMessage = "Connect at least 4 dots",
                    isErrorStatus = true,
                    errorPulse = it.errorPulse + 1
                )
            }
            return
        }

        _uiState.update { it.copy(isVerifying = true, statusMessage = null, isErrorStatus = false) }
        viewModelScope.launch {
            val result = verifyCredentialUseCase.verifyPattern(nodes, SystemClock.elapsedRealtime())
            handleVerificationResult(current.targetPackage, current.sessionId, result)
        }
    }

    fun onBiometricAuthenticated() {
        val current = _uiState.value
        if (current.sessionId < 0L || current.targetPackage.isBlank()) return
        viewModelScope.launch {
            verifyCredentialUseCase.markBiometricVerified()
            val accepted = coordinator.notifyCredentialVerified(current.targetPackage, current.sessionId)
            if (accepted) {
                _uiState.update { it.copy(isUnlocked = true, statusMessage = null) }
            }
        }
    }

    fun onBiometricNotice(message: String) {
        _uiState.update {
            it.copy(
                statusMessage = message,
                isErrorStatus = false
            )
        }
    }

    fun onRevealFromFakeCrash() {
        val current = _uiState.value
        viewModelScope.launch {
            coordinator.revealRealUnlockFromFakeCrash(current.targetPackage, current.sessionId)
        }
    }

    fun onSwitchAuthMethod(method: AuthMethod) {
        val current = _uiState.value
        if (method == AuthMethod.PIN && !current.pinConfigured) return
        if (method == AuthMethod.PATTERN && !current.patternConfigured) return
        viewModelScope.launch {
            coordinator.switchAuthMethod(current.targetPackage, current.sessionId, method)
            _uiState.update {
                it.copy(
                    activeAuthMethod = method,
                    enteredDigits = "",
                    statusMessage = null,
                    isErrorStatus = false
                )
            }
        }
    }

    fun onNavigateHome() {
        coordinator.requestNavigateHomeAsync()
    }

    fun consumeBiometricAutoTrigger(): Boolean {
        val current = _uiState.value
        return coordinator.consumeBiometricAutoTrigger(current.sessionId)
    }

    private fun verifyCurrentPin(pinText: String) {
        val current = _uiState.value
        _uiState.update { it.copy(isVerifying = true) }
        viewModelScope.launch {
            val chars = pinText.toCharArray()
            val result = verifyCredentialUseCase.verifyPin(chars, SystemClock.elapsedRealtime())
            handleVerificationResult(current.targetPackage, current.sessionId, result)
        }
    }

    private suspend fun handleVerificationResult(
        targetPackage: String,
        sessionId: Long,
        result: AuthVerificationResult
    ) {
        when (result) {
            AuthVerificationResult.Success -> {
                val accepted = coordinator.notifyCredentialVerified(targetPackage, sessionId)
                _uiState.update {
                    it.copy(
                        isVerifying = false,
                        enteredDigits = "",
                        isUnlocked = accepted,
                        statusMessage = null,
                        isErrorStatus = false,
                        failedAttempts = if (accepted) 0 else it.failedAttempts
                    )
                }
            }
            is AuthVerificationResult.Failed -> {
                val nowElapsed = SystemClock.elapsedRealtime()
                val lockoutUntil = if (result.lockoutRemainingMs > 0L) nowElapsed + result.lockoutRemainingMs else 0L
                coordinator.notifyCredentialFailed(
                    targetPackage = targetPackage,
                    sessionId = sessionId,
                    consecutiveFailures = result.consecutiveFailures,
                    lockoutUntilElapsedMs = lockoutUntil,
                    shouldCaptureIntruder = result.shouldCaptureIntruder
                )
                val msg = if (result.lockoutRemainingMs > 0L) {
                    "Too many attempts. Wait ${(result.lockoutRemainingMs / 1000L).coerceAtLeast(1L)}s."
                } else {
                    "Incorrect credential (attempt ${result.consecutiveFailures})"
                }
                _uiState.update {
                    it.copy(
                        isVerifying = false,
                        enteredDigits = "",
                        scrambleSeed = it.scrambleSeed + 1,
                        failedAttempts = result.consecutiveFailures,
                        statusMessage = msg,
                        isErrorStatus = true,
                        errorPulse = it.errorPulse + 1
                    )
                }
                if (lockoutUntil > 0L) {
                    startLockoutCountdown(lockoutUntil)
                }
            }
            is AuthVerificationResult.LockedOut -> {
                val until = SystemClock.elapsedRealtime() + result.remainingMs
                _uiState.update {
                    it.copy(
                        isVerifying = false,
                        enteredDigits = "",
                        statusMessage = "Locked out due to repeated failures",
                        isErrorStatus = true,
                        errorPulse = it.errorPulse + 1
                    )
                }
                startLockoutCountdown(until)
            }
        }
    }

    private fun startLockoutCountdown(untilElapsedMs: Long) {
        lockoutTickerJob?.cancel()
        lockoutTickerJob = viewModelScope.launch {
            while (true) {
                val remainingMs = untilElapsedMs - SystemClock.elapsedRealtime()
                if (remainingMs <= 0L) {
                    _uiState.update {
                        it.copy(
                            lockoutRemainingSeconds = 0,
                            statusMessage = null,
                            isErrorStatus = false
                        )
                    }
                    break
                }
                val secs = ((remainingMs + 999L) / 1000L).toInt()
                _uiState.update { it.copy(lockoutRemainingSeconds = secs) }
                delay(250L)
            }
        }
    }

    private fun resolveAvailableMethod(
        preferred: AuthMethod,
        pinConfigured: Boolean,
        patternConfigured: Boolean
    ): AuthMethod = when {
        preferred == AuthMethod.PIN && pinConfigured -> AuthMethod.PIN
        preferred == AuthMethod.PATTERN && patternConfigured -> AuthMethod.PATTERN
        pinConfigured -> AuthMethod.PIN
        patternConfigured -> AuthMethod.PATTERN
        else -> preferred
    }

    class Factory(
        private val coordinator: AppLockEngineCoordinator,
        private val appLockRepository: AppLockRepository,
        private val authRepository: AuthRepository,
        private val settingsRepository: SettingsRepository,
        private val verifyCredentialUseCase: VerifyCredentialUseCase,
        private val iconCache: AppIconCache
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LockViewModel(
                coordinator = coordinator,
                appLockRepository = appLockRepository,
                authRepository = authRepository,
                settingsRepository = settingsRepository,
                verifyCredentialUseCase = verifyCredentialUseCase,
                iconCache = iconCache
            ) as T
        }
    }
}
