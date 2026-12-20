package com.vaultguard.applocker.ui.main.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vaultguard.applocker.domain.model.AttestationReport
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.ReLockMode
import com.vaultguard.applocker.domain.model.ReLockPolicy
import com.vaultguard.applocker.domain.model.VaultSettings
import com.vaultguard.applocker.domain.repository.AuthRepository
import com.vaultguard.applocker.domain.repository.IntruderRepository
import com.vaultguard.applocker.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SecurityUiState(
    val settings: VaultSettings = VaultSettings(),
    val pinConfigured: Boolean = false,
    val patternConfigured: Boolean = false,
    val intruderLogCount: Int = 0,
    val attestation: AttestationReport? = null,
    val feedbackMessage: String? = null
)

class SecurityViewModel(
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    private val intruderRepository: IntruderRepository
) : ViewModel() {

    private val attestationState = MutableStateFlow<AttestationReport?>(null)
    private val credentialsFlags = MutableStateFlow(false to false)
    private val feedback = MutableStateFlow<String?>(null)

    init {
        refreshSecurityMetadata()
    }

    val uiState: StateFlow<SecurityUiState> = combine(
        settingsRepository.settings,
        intruderRepository.logs,
        credentialsFlags,
        attestationState,
        feedback
    ) { settings, logs, credFlags, attestation, msg ->
        SecurityUiState(
            settings = settings,
            pinConfigured = credFlags.first,
            patternConfigured = credFlags.second,
            intruderLogCount = logs.size,
            attestation = attestation,
            feedbackMessage = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SecurityUiState()
    )

    fun refreshSecurityMetadata() {
        viewModelScope.launch {
            credentialsFlags.value = authRepository.isPinConfigured() to authRepository.isPatternConfigured()
            attestationState.value = authRepository.getAttestationReport()
        }
    }

    fun setPrimaryAuthMethod(method: AuthMethod) {
        viewModelScope.launch {
            val (hasPin, hasPattern) = credentialsFlags.value
            if (method == AuthMethod.PIN && !hasPin) {
                feedback.value = "Enroll a PIN before setting it as primary."
                return@launch
            }
            if (method == AuthMethod.PATTERN && !hasPattern) {
                feedback.value = "Enroll a Pattern before setting it as primary."
                return@launch
            }
            settingsRepository.setPrimaryAuthMethod(method)
        }
    }

    fun updatePin(pin: String) {
        if (pin.length !in 4..6 || !pin.all { it.isDigit() }) {
            feedback.value = "PIN must be 4 to 6 numeric digits."
            return
        }
        viewModelScope.launch {
            authRepository.savePin(pin.toCharArray())
            settingsRepository.setPinLength(pin.length)
            credentialsFlags.value = true to credentialsFlags.value.second
            feedback.value = "PIN updated securely."
            attestationState.value = authRepository.getAttestationReport()
        }
    }

    fun updatePattern(nodes: List<Int>) {
        if (nodes.size < 4) {
            feedback.value = "Pattern must connect at least 4 dots."
            return
        }
        viewModelScope.launch {
            authRepository.savePattern(nodes)
            credentialsFlags.value = credentialsFlags.value.first to true
            feedback.value = "Pattern updated securely."
            attestationState.value = authRepository.getAttestationReport()
        }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setBiometricEnabled(enabled) }
    }

    fun setScrambleKeypad(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setScrambleKeypad(enabled) }
    }

    fun setInvisiblePatternLine(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setInvisiblePatternLine(enabled) }
    }

    fun setFakeCrashMode(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setFakeCrashMode(enabled) }
    }

    fun setIntruderSelfieEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setIntruderSelfieEnabled(enabled) }
    }

    fun setIntruderThreshold(threshold: Int) {
        viewModelScope.launch { settingsRepository.setIntruderAttemptThreshold(threshold) }
    }

    fun setProtectSystemSettings(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setProtectSystemSettings(enabled) }
    }

    fun setProtectUninstall(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setProtectUninstall(enabled) }
    }

    fun setLockVaultGuardOnLaunch(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setLockVaultGuardOnLaunch(enabled) }
    }

    fun setOverlayShieldEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setOverlayShieldEnabled(enabled) }
    }

    fun setReLockMode(mode: ReLockMode) {
        viewModelScope.launch {
            val current = settingsRepository.getSettingsSnapshot().reLockPolicy
            settingsRepository.setReLockPolicy(current.copy(mode = mode))
        }
    }

    fun setGracePeriodSeconds(seconds: Int) {
        viewModelScope.launch {
            val current = settingsRepository.getSettingsSnapshot().reLockPolicy
            settingsRepository.setReLockPolicy(ReLockPolicy(mode = current.mode, gracePeriodSeconds = seconds))
        }
    }

    fun clearFeedback() {
        feedback.value = null
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val authRepository: AuthRepository,
        private val intruderRepository: IntruderRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SecurityViewModel(settingsRepository, authRepository, intruderRepository) as T
        }
    }
}
