package com.vaultguard.applocker.ui.main.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vaultguard.applocker.core.util.BackupManager
import com.vaultguard.applocker.core.util.DisguiseManager
import com.vaultguard.applocker.core.util.PermissionChecker
import com.vaultguard.applocker.domain.model.DisguiseMode
import com.vaultguard.applocker.domain.model.PermissionHealthSnapshot
import com.vaultguard.applocker.domain.model.ThemeMode
import com.vaultguard.applocker.domain.model.VaultSettings
import com.vaultguard.applocker.domain.repository.AppLockRepository
import com.vaultguard.applocker.domain.repository.AuthRepository
import com.vaultguard.applocker.domain.repository.ProfileRepository
import com.vaultguard.applocker.domain.repository.SettingsRepository
import com.vaultguard.applocker.engine.AppLockEngineCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val settings: VaultSettings = VaultSettings(),
    val permissionHealth: PermissionHealthSnapshot? = null,
    val statusMessage: String? = null,
    val isBusy: Boolean = false
)

class SettingsViewModel(
    val permissionChecker: PermissionChecker,
    private val settingsRepository: SettingsRepository,
    private val appLockRepository: AppLockRepository,
    private val profileRepository: ProfileRepository,
    private val authRepository: AuthRepository,
    private val disguiseManager: DisguiseManager,
    private val backupManager: BackupManager,
    private val coordinator: AppLockEngineCoordinator
) : ViewModel() {

    private val permissionSnapshot = MutableStateFlow<PermissionHealthSnapshot?>(permissionChecker.snapshot())
    private val statusMessage = MutableStateFlow<String?>(null)
    private val isBusy = MutableStateFlow(false)

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settings,
        permissionSnapshot,
        statusMessage,
        isBusy
    ) { settings, health, msg, busy ->
        SettingsUiState(
            settings = settings,
            permissionHealth = health,
            statusMessage = msg,
            isBusy = busy
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(permissionHealth = permissionChecker.snapshot())
    )

    fun refreshPermissions() {
        permissionSnapshot.value = permissionChecker.snapshot()
    }

    fun grantTemporarySettingsWindow() {
        coordinator.grantTemporarySettingsAccess()
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun setDisguiseMode(mode: DisguiseMode) {
        viewModelScope.launch {
            disguiseManager.applyDisguise(mode)
            settingsRepository.setDisguiseMode(mode)
            statusMessage.value = "Launcher icon switched to ${mode.label}. Home screen may take a moment to update."
        }
    }

    suspend fun buildEncryptedBackupJson(passphrase: CharArray): Result<String> {
        isBusy.value = true
        return try {
            val result = withContext(Dispatchers.Default) {
                val locked = appLockRepository.lockedPackageNames.first()
                val profiles = profileRepository.profiles.first()
                val settings = settingsRepository.getSettingsSnapshot()
                val pinRecord = authRepository.getEncodedPinRecord()
                val patternRecord = authRepository.getEncodedPatternRecord()
                backupManager.exportEncryptedBackup(
                    passphrase = passphrase,
                    lockedPackages = locked,
                    profiles = profiles,
                    settings = settings,
                    encodedPinRecord = pinRecord,
                    encodedPatternRecord = patternRecord
                )
            }
            statusMessage.value = "Encrypted backup created successfully."
            Result.success(result)
        } catch (e: Exception) {
            val msg = "Backup failed: ${e.message ?: "unknown error"}"
            statusMessage.value = msg
            Result.failure(e)
        } finally {
            isBusy.value = false
        }
    }

    fun restoreEncryptedBackupJson(passphrase: CharArray, envelopeJson: String) {
        viewModelScope.launch {
            isBusy.value = true
            try {
                val restored = withContext(Dispatchers.Default) {
                    backupManager.importEncryptedBackup(passphrase, envelopeJson)
                }
                appLockRepository.replaceAllLockedPackages(restored.lockedPackages)
                profileRepository.replaceAllProfiles(restored.profiles)
                if (!restored.encodedPinRecord.isNullOrBlank() || !restored.encodedPatternRecord.isNullOrBlank()) {
                    authRepository.restoreEncodedCredentials(
                        restored.encodedPinRecord,
                        restored.encodedPatternRecord
                    )
                }
                settingsRepository.applyRestoredSettings(restored.settings)
                disguiseManager.applyDisguise(restored.settings.disguiseMode)
                statusMessage.value =
                    "Restored ${restored.lockedPackages.size} locked apps and ${restored.profiles.size} profiles."
            } catch (e: Exception) {
                statusMessage.value = "Restore failed: check passphrase and file integrity."
            } finally {
                isBusy.value = false
            }
        }
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    class Factory(
        private val permissionChecker: PermissionChecker,
        private val settingsRepository: SettingsRepository,
        private val appLockRepository: AppLockRepository,
        private val profileRepository: ProfileRepository,
        private val authRepository: AuthRepository,
        private val disguiseManager: DisguiseManager,
        private val backupManager: BackupManager,
        private val coordinator: AppLockEngineCoordinator
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(
                permissionChecker = permissionChecker,
                settingsRepository = settingsRepository,
                appLockRepository = appLockRepository,
                profileRepository = profileRepository,
                authRepository = authRepository,
                disguiseManager = disguiseManager,
                backupManager = backupManager,
                coordinator = coordinator
            ) as T
        }
    }
}
