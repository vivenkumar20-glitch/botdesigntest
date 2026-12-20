package com.vaultguard.applocker.ui.main

import android.os.SystemClock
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
    val isQuickPaused: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val pinLength: Int = 4,
    val setupError: String? = null
)

class MainViewModel(
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    val baselineSelfUnlockCount: Long = 0L
) : ViewModel() {

    private val setupError = MutableStateFlow<String?>(null)

    val uiState: StateFlow<MainUiState> = combine(
        settingsRepository.settings,
        setupError
    ) { settings, error ->
        val nowElapsed = SystemClock.elapsedRealtime()
        MainUiState(
            isLoading = false,
            isCredentialConfigured = settings.isCredentialConfigured,
            lockVaultGuardOnLaunch = settings.lockVaultGuardOnLaunch,
            isQuickPaused = settings.quickPauseState.isPaused &&
                settings.quickPauseState.pausedUntilElapsedMs > nowElapsed,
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
            // Mark session authenticated before writing CREDENTIAL_CONFIGURED so MainActivity
            // never flashes LockActivity right after first-time setup.
            _sessionAuthenticated.value = true
            try {
                val chars = pin.toCharArray()
                authRepository.savePin(chars)
                settingsRepository.setPinLength(pin.length)
                settingsRepository.setPrimaryAuthMethod(AuthMethod.PIN)
                settingsRepository.setCredentialConfigured(true)
                setupError.value = null
            } catch (e: Exception) {
                _sessionAuthenticated.value = false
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
            _sessionAuthenticated.value = true
            try {
                authRepository.savePattern(nodes)
                settingsRepository.setPrimaryAuthMethod(AuthMethod.PATTERN)
                settingsRepository.setCredentialConfigured(true)
                setupError.value = null
            } catch (e: Exception) {
                _sessionAuthenticated.value = false
                setupError.value = e.message ?: "Failed to save pattern."
            }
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
        private val authRepository: AuthRepository,
        private val initialSelfUnlockCount: Long = 0L
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(
                settingsRepository = settingsRepository,
                authRepository = authRepository,
                baselineSelfUnlockCount = initialSelfUnlockCount
            ) as T
        }
    }
}
