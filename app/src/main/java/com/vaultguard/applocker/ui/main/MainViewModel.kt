package com.vaultguard.applocker.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.ThemeMode
import com.vaultguard.applocker.domain.repository.AuthRepository
import com.vaultguard.applocker.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MainUiState(
    val isLoading: Boolean = true,
    val isCredentialConfigured: Boolean = false,
    val lockVaultGuardOnLaunch: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val pinLength: Int = 4,
    val setupError: String? = null
)

class MainViewModel(
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val setupError = MutableStateFlow<String?>(null)

    val uiState: StateFlow<MainUiState> = combine(
        settingsRepository.settings,
        setupError
    ) { settings, error ->
        MainUiState(
            isLoading = false,
            isCredentialConfigured = settings.isCredentialConfigured,
            lockVaultGuardOnLaunch = settings.lockVaultGuardOnLaunch,
            themeMode = settings.themeMode,
            pinLength = settings.pinLength,
            setupError = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState(isLoading = true)
    )

    private val _sessionAuthenticated = MutableStateFlow(false)
    val sessionAuthenticated: StateFlow<Boolean> = _sessionAuthenticated.asStateFlow()

    fun completePinSetup(pin: String) {
        if (pin.length !in 4..6 || !pin.all { it.isDigit() }) {
            setupError.value = "PIN must be 4 to 6 digits."
            return
        }
        viewModelScope.launch {
            val chars = pin.toCharArray()
            authRepository.savePin(chars)
            settingsRepository.setPinLength(pin.length)
            settingsRepository.setPrimaryAuthMethod(AuthMethod.PIN)
            settingsRepository.setCredentialConfigured(true)
            setupError.value = null
            _sessionAuthenticated.value = true
        }
    }

    fun completePatternSetup(nodes: List<Int>) {
        if (nodes.size < 4) {
            setupError.value = "Pattern must connect at least 4 dots."
            return
        }
        viewModelScope.launch {
            authRepository.savePattern(nodes)
            settingsRepository.setPrimaryAuthMethod(AuthMethod.PATTERN)
            settingsRepository.setCredentialConfigured(true)
            setupError.value = null
            _sessionAuthenticated.value = true
        }
    }

    fun clearSetupError() {
        setupError.value = null
    }

    fun markSessionAuthenticated() {
        _sessionAuthenticated.value = true
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val authRepository: AuthRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(settingsRepository, authRepository) as T
        }
    }
}
