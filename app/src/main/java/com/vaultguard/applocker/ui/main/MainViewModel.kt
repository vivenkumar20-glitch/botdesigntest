package com.vaultguard.applocker.ui.main

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vaultguard.applocker.core.util.AppIconCache
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.AuthVerificationResult
import com.vaultguard.applocker.domain.model.ThemeMode
import com.vaultguard.applocker.domain.model.VaultSettings
import com.vaultguard.applocker.domain.repository.AuthRepository
import com.vaultguard.applocker.domain.repository.SettingsRepository
import com.vaultguard.applocker.domain.usecase.VerifyCredentialUseCase
import com.vaultguard.applocker.ui.lock.LockUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface MainGateState {
    data object Loading : MainGateState
    data object SetupRequired : MainGateState
    data object Locked : MainGateState
    data object Ready : MainGateState
}

data class MainUiState(
    val gateState: MainGateState = MainGateState.Loading,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val pinLength: Int = 4,
    val setupError: String? = null,
    val lockUiState: LockUiState = LockUiState()
)

data class GateIntruderCaptureRequest(
    val failedAttemptCount: Int,
    val authMethod: AuthMethod
)

private data class GateInputState(
    val pinConfigured: Boolean = false,
    val patternConfigured: Boolean = false,
    val preferredMethodOverride: AuthMethod? = null,
    val enteredDigits: String = "",
    val scrambleSeed: Int = 0,
    val statusMessage: String? = null,
    val isErrorStatus: Boolean = false,
    val errorPulse: Int = 0,
    val failedAttempts: Int = 0,
    val lockoutRemainingSeconds: Int = 0,
    val isVerifying: Boolean = false
)

/**
 * Hosts VaultGuard's internal self-authentication gate directly inside MainActivity.
 * Never depends on external Accessibility/UsageStats detection or a separate LockActivity,
 * eliminating all post-unlock loading deadlocks and self-locking loops.
 */
class MainViewModel(
    private val selfPackageName: String,
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    private val verifyCredentialUseCase: VerifyCredentialUseCase,
    val iconCache: AppIconCache
) : ViewModel() {

    private val setupError = MutableStateFlow<String?>(null)
    private val sessionAuthenticated = MutableStateFlow(false)
    private val gateInput = MutableStateFlow(GateInputState())
    private val settingsFlow = MutableStateFlow<VaultSettings?>(null)

    private val _intruderCaptureRequests = MutableSharedFlow<GateIntruderCaptureRequest>(
        replay = 0,
        extraBufferCapacity = 8
    )
    val intruderCaptureRequests: SharedFlow<GateIntruderCaptureRequest> =
        _intruderCaptureRequests.asSharedFlow()

    private var lockoutTickerJob: Job? = null
    private var biometricAutoTriggeredForSession = false

    init {
        viewModelScope.launch {
            settingsRepository.settings
                .catch { emit(VaultSettings()) }
                .collect { settings ->
                    settingsFlow.value = settings
                }
        }
        viewModelScope.launch {
            val pinOk = runCatching { authRepository.isPinConfigured() }.getOrDefault(false)
            val patternOk = runCatching { authRepository.isPatternConfigured() }.getOrDefault(false)
            val failures = runCatching { authRepository.getConsecutiveFailures() }.getOrDefault(0)
            val lockoutUntil = runCatching { authRepository.getLockoutUntilElapsedMs() }.getOrDefault(0L)
            gateInput.update {
                it.copy(
                    pinConfigured = pinOk,
                    patternConfigured = patternOk,
                    failedAttempts = failures
                )
            }
            if (lockoutUntil > SystemClock.elapsedRealtime()) {
                startLockoutCountdown(lockoutUntil)
            }
        }
    }

    val uiState: StateFlow<MainUiState> = combine(
        settingsFlow,
        sessionAuthenticated,
        setupError,
        gateInput
    ) { settings, isAuthed, error, input ->
        if (settings == null) {
            return@combine MainUiState(gateState = MainGateState.Loading)
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        val isPaused = settings.quickPauseState.isPaused &&
            settings.quickPauseState.pausedUntilElapsedMs > nowElapsed
        val hasCredential = settings.isCredentialConfigured ||
            input.pinConfigured ||
            input.patternConfigured

        val gateState = when {
            !hasCredential -> MainGateState.SetupRequired
            isAuthed -> MainGateState.Ready
            !settings.protectionEnabled || isPaused || !settings.lockVaultGuardOnLaunch -> MainGateState.Ready
            else -> MainGateState.Locked
        }

        val activeMethod = resolveAvailableMethod(
            preferred = input.preferredMethodOverride ?: settings.primaryAuthMethod,
            pinConfigured = input.pinConfigured,
            patternConfigured = input.patternConfigured
        )

        MainUiState(
            gateState = gateState,
            themeMode = settings.themeMode,
            pinLength = settings.pinLength,
            setupError = error,
            lockUiState = LockUiState(
                targetPackage = selfPackageName,
                targetAppLabel = "VaultGuard",
                sessionId = input.scrambleSeed.toLong() + 1L,
                showFakeCrash = false,
                activeAuthMethod = activeMethod,
                pinConfigured = input.pinConfigured,
                patternConfigured = input.patternConfigured,
                pinLength = settings.pinLength,
                enteredDigits = input.enteredDigits,
                scrambleKeypad = settings.scrambleKeypad,
                scrambleSeed = input.scrambleSeed,
                invisiblePatternLine = settings.invisiblePatternLine,
                biometricEnabled = settings.biometricEnabled,
                statusMessage = input.statusMessage,
                isErrorStatus = input.isErrorStatus,
                errorPulse = input.errorPulse,
                failedAttempts = input.failedAttempts,
                lockoutRemainingSeconds = input.lockoutRemainingSeconds,
                isVerifying = input.isVerifying,
                isUnlocked = gateState == MainGateState.Ready
            )
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState(gateState = MainGateState.Loading)
    )

    fun completePinSetup(pin: String) {
        if (pin.length !in 4..6 || !pin.all { it.isDigit() }) {
            setupError.value = "PIN must be 4 to 6 digits."
            return
        }
        viewModelScope.launch {
            sessionAuthenticated.value = true
            try {
                val chars = pin.toCharArray()
                authRepository.savePin(chars)
                settingsRepository.setPinLength(pin.length)
                settingsRepository.setPrimaryAuthMethod(AuthMethod.PIN)
                settingsRepository.setCredentialConfigured(true)
                gateInput.update {
                    it.copy(
                        pinConfigured = true,
                        preferredMethodOverride = AuthMethod.PIN,
                        enteredDigits = "",
                        statusMessage = null,
                        isErrorStatus = false
                    )
                }
                setupError.value = null
            } catch (e: Exception) {
                sessionAuthenticated.value = false
                setupError.value = e.message ?: "Failed to save PIN."
            }
        }
    }

    fun completePatternSetup(nodes: List<Int>) {
        if (nodes.size < 4) {
            setupError.value = "Pattern must connect at least 4 dots."
            return
        }
        viewModelScope.launch {
            sessionAuthenticated.value = true
            try {
                authRepository.savePattern(nodes)
                settingsRepository.setPrimaryAuthMethod(AuthMethod.PATTERN)
                settingsRepository.setCredentialConfigured(true)
                gateInput.update {
                    it.copy(
                        patternConfigured = true,
                        preferredMethodOverride = AuthMethod.PATTERN,
                        enteredDigits = "",
                        statusMessage = null,
                        isErrorStatus = false
                    )
                }
                setupError.value = null
            } catch (e: Exception) {
                sessionAuthenticated.value = false
                setupError.value = e.message ?: "Failed to save pattern."
            }
        }
    }

    fun clearSetupError() {
        setupError.value = null
    }

    fun refreshCredentialFlags() {
        viewModelScope.launch {
            val pinOk = runCatching { authRepository.isPinConfigured() }.getOrDefault(gateInput.value.pinConfigured)
            val patternOk = runCatching { authRepository.isPatternConfigured() }.getOrDefault(gateInput.value.patternConfigured)
            gateInput.update { it.copy(pinConfigured = pinOk, patternConfigured = patternOk) }
        }
    }

    /**
     * Resets the internal auth gate session when VaultGuard goes to background or screen turns off.
     */
    fun lockSession() {
        biometricAutoTriggeredForSession = false
        sessionAuthenticated.value = false
        gateInput.update {
            it.copy(
                enteredDigits = "",
                scrambleSeed = it.scrambleSeed + 1,
                statusMessage = null,
                isErrorStatus = false,
                isVerifying = false
            )
        }
        refreshCredentialFlags()
    }

    fun consumeBiometricAutoTrigger(): Boolean {
        if (biometricAutoTriggeredForSession) return false
        biometricAutoTriggeredForSession = true
        return true
    }

    fun onGateDigit(digit: Int) {
        val currentUi = uiState.value
        val current = gateInput.value
        if (currentUi.gateState != MainGateState.Locked) return
        if (current.isVerifying || current.lockoutRemainingSeconds > 0) return
        if (current.enteredDigits.length >= currentUi.pinLength) return

        val updated = current.enteredDigits + digit.toString()
        gateInput.update {
            it.copy(enteredDigits = updated, statusMessage = null, isErrorStatus = false)
        }
        if (updated.length == currentUi.pinLength) {
            verifyPin(updated)
        }
    }

    fun onGateBackspace() {
        gateInput.update { state ->
            if (state.enteredDigits.isEmpty()) state
            else state.copy(enteredDigits = state.enteredDigits.dropLast(1))
        }
    }

    fun onGatePatternComplete(nodes: List<Int>) {
        val current = gateInput.value
        if (uiState.value.gateState != MainGateState.Locked) return
        if (current.isVerifying || current.lockoutRemainingSeconds > 0) return
        if (nodes.size < 4) {
            gateInput.update {
                it.copy(
                    statusMessage = "Connect at least 4 dots",
                    isErrorStatus = true,
                    errorPulse = it.errorPulse + 1
                )
            }
            return
        }

        gateInput.update { it.copy(isVerifying = true, statusMessage = null, isErrorStatus = false) }
        viewModelScope.launch {
            val result = verifyCredentialUseCase.verifyPattern(nodes, SystemClock.elapsedRealtime())
            handleVerificationResult(result, AuthMethod.PATTERN)
        }
    }

    fun onGateBiometricAuthenticated() {
        viewModelScope.launch {
            verifyCredentialUseCase.markBiometricVerified()
            markUnlocked()
        }
    }

    fun onGateBiometricNotice(message: String) {
        gateInput.update { it.copy(statusMessage = message, isErrorStatus = false) }
    }

    fun onGateSwitchAuthMethod(method: AuthMethod) {
        val current = gateInput.value
        if (method == AuthMethod.PIN && !current.pinConfigured) return
        if (method == AuthMethod.PATTERN && !current.patternConfigured) return
        gateInput.update {
            it.copy(
                preferredMethodOverride = method,
                enteredDigits = "",
                statusMessage = null,
                isErrorStatus = false
            )
        }
    }

    private fun verifyPin(pinText: String) {
        gateInput.update { it.copy(isVerifying = true) }
        viewModelScope.launch {
            val chars = pinText.toCharArray()
            val result = verifyCredentialUseCase.verifyPin(chars, SystemClock.elapsedRealtime())
            handleVerificationResult(result, AuthMethod.PIN)
        }
    }

    private fun handleVerificationResult(result: AuthVerificationResult, method: AuthMethod) {
        when (result) {
            AuthVerificationResult.Success -> markUnlocked()
            is AuthVerificationResult.Failed -> {
                val nowElapsed = SystemClock.elapsedRealtime()
                val lockoutUntil = if (result.lockoutRemainingMs > 0L) {
                    nowElapsed + result.lockoutRemainingMs
                } else {
                    0L
                }
                val msg = if (result.lockoutRemainingMs > 0L) {
                    "Too many attempts. Wait ${(result.lockoutRemainingMs / 1000L).coerceAtLeast(1L)}s."
                } else {
                    "Incorrect credential (attempt ${result.consecutiveFailures})"
                }
                gateInput.update {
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
                if (result.shouldCaptureIntruder) {
                    _intruderCaptureRequests.tryEmit(
                        GateIntruderCaptureRequest(
                            failedAttemptCount = result.consecutiveFailures,
                            authMethod = method
                        )
                    )
                }
                if (lockoutUntil > 0L) {
                    startLockoutCountdown(lockoutUntil)
                }
            }
            is AuthVerificationResult.LockedOut -> {
                val until = SystemClock.elapsedRealtime() + result.remainingMs
                gateInput.update {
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

    private fun markUnlocked() {
        lockoutTickerJob?.cancel()
        sessionAuthenticated.value = true
        gateInput.update {
            it.copy(
                isVerifying = false,
                enteredDigits = "",
                statusMessage = null,
                isErrorStatus = false,
                failedAttempts = 0,
                lockoutRemainingSeconds = 0
            )
        }
    }

    private fun startLockoutCountdown(untilElapsedMs: Long) {
        lockoutTickerJob?.cancel()
        lockoutTickerJob = viewModelScope.launch {
            while (true) {
                val remainingMs = untilElapsedMs - SystemClock.elapsedRealtime()
                if (remainingMs <= 0L) {
                    gateInput.update {
                        it.copy(
                            lockoutRemainingSeconds = 0,
                            statusMessage = null,
                            isErrorStatus = false
                        )
                    }
                    break
                }
                val secs = ((remainingMs + 999L) / 1000L).toInt()
                gateInput.update { it.copy(lockoutRemainingSeconds = secs) }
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
        private val selfPackageName: String,
        private val settingsRepository: SettingsRepository,
        private val authRepository: AuthRepository,
        private val verifyCredentialUseCase: VerifyCredentialUseCase,
        private val appIconCache: AppIconCache
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(
                selfPackageName = selfPackageName,
                settingsRepository = settingsRepository,
                authRepository = authRepository,
                verifyCredentialUseCase = verifyCredentialUseCase,
                appIconCache = appIconCache
            ) as T
        }
    }
}
