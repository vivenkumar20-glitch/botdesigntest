package com.vaultguard.applocker.domain.repository

import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.DisguiseMode
import com.vaultguard.applocker.domain.model.ReLockPolicy
import com.vaultguard.applocker.domain.model.ThemeMode
import com.vaultguard.applocker.domain.model.VaultSettings
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<VaultSettings>

    suspend fun getSettingsSnapshot(): VaultSettings
    suspend fun setProtectionEnabled(enabled: Boolean)
    suspend fun setPrimaryAuthMethod(method: AuthMethod)
    suspend fun setPinLength(length: Int)
    suspend fun setBiometricEnabled(enabled: Boolean)
    suspend fun setScrambleKeypad(enabled: Boolean)
    suspend fun setInvisiblePatternLine(enabled: Boolean)
    suspend fun setFakeCrashMode(enabled: Boolean)
    suspend fun setIntruderSelfieEnabled(enabled: Boolean)
    suspend fun setIntruderAttemptThreshold(threshold: Int)
    suspend fun setProtectSystemSettings(enabled: Boolean)
    suspend fun setProtectUninstall(enabled: Boolean)
    suspend fun setLockVaultGuardOnLaunch(enabled: Boolean)
    suspend fun setOverlayShieldEnabled(enabled: Boolean)
    suspend fun setReLockPolicy(policy: ReLockPolicy)
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setDisguiseMode(mode: DisguiseMode)
    suspend fun setQuickPause(durationMs: Long?, nowEpochMs: Long, nowElapsedMs: Long)
    suspend fun setCredentialConfigured(configured: Boolean)
    suspend fun applyRestoredSettings(settings: VaultSettings)
}
