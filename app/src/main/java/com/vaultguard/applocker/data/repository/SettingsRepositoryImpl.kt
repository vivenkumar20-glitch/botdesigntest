package com.vaultguard.applocker.data.repository

import android.os.SystemClock
import com.vaultguard.applocker.data.local.prefs.EncryptedPreferencesDataStore
import com.vaultguard.applocker.data.local.prefs.EncryptedPreferencesDataStore.Keys
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.DisguiseMode
import com.vaultguard.applocker.domain.model.QuickPauseState
import com.vaultguard.applocker.domain.model.ReLockMode
import com.vaultguard.applocker.domain.model.ReLockPolicy
import com.vaultguard.applocker.domain.model.ThemeMode
import com.vaultguard.applocker.domain.model.VaultSettings
import com.vaultguard.applocker.domain.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class SettingsRepositoryImpl(
    private val prefs: EncryptedPreferencesDataStore
) : SettingsRepository {

    override val settings: Flow<VaultSettings> =
        prefs.allDecryptedFlow
            .map(::decodeSettings)
            .flowOn(Dispatchers.IO)

    override suspend fun getSettingsSnapshot(): VaultSettings = withContext(Dispatchers.IO) {
        decodeSettings(prefs.getAllDecryptedSnapshot())
    }

    override suspend fun setProtectionEnabled(enabled: Boolean) {
        prefs.putString(Keys.PROTECTION_ENABLED, enabled.toString())
    }

    override suspend fun setPrimaryAuthMethod(method: AuthMethod) {
        prefs.putString(Keys.PRIMARY_AUTH_METHOD, method.name)
    }

    override suspend fun setPinLength(length: Int) {
        prefs.putString(Keys.PIN_LENGTH, length.coerceIn(4, 6).toString())
    }

    override suspend fun setBiometricEnabled(enabled: Boolean) {
        prefs.putString(Keys.BIOMETRIC_ENABLED, enabled.toString())
    }

    override suspend fun setScrambleKeypad(enabled: Boolean) {
        prefs.putString(Keys.SCRAMBLE_KEYPAD, enabled.toString())
    }

    override suspend fun setInvisiblePatternLine(enabled: Boolean) {
        prefs.putString(Keys.INVISIBLE_PATTERN_LINE, enabled.toString())
    }

    override suspend fun setFakeCrashMode(enabled: Boolean) {
        prefs.putString(Keys.FAKE_CRASH_MODE, enabled.toString())
    }

    override suspend fun setIntruderSelfieEnabled(enabled: Boolean) {
        prefs.putString(Keys.INTRUDER_SELFIE_ENABLED, enabled.toString())
    }

    override suspend fun setIntruderAttemptThreshold(threshold: Int) {
        prefs.putString(Keys.INTRUDER_THRESHOLD, threshold.coerceIn(1, 10).toString())
    }

    override suspend fun setProtectSystemSettings(enabled: Boolean) {
        prefs.putString(Keys.PROTECT_SYSTEM_SETTINGS, enabled.toString())
    }

    override suspend fun setProtectUninstall(enabled: Boolean) {
        prefs.putString(Keys.PROTECT_UNINSTALL, enabled.toString())
    }

    override suspend fun setLockVaultGuardOnLaunch(enabled: Boolean) {
        prefs.putString(Keys.LOCK_SELF_ON_LAUNCH, enabled.toString())
    }

    override suspend fun setOverlayShieldEnabled(enabled: Boolean) {
        prefs.putString(Keys.OVERLAY_SHIELD_ENABLED, enabled.toString())
    }

    override suspend fun setReLockPolicy(policy: ReLockPolicy) {
        prefs.putBatch(
            mapOf(
                Pair(Keys.RELOCK_MODE, policy.mode.name),
                Pair(Keys.RELOCK_GRACE_SECONDS, policy.gracePeriodSeconds.coerceIn(5, 3600).toString())
            )
        )
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        prefs.putString(Keys.THEME_MODE, mode.name)
    }

    override suspend fun setDisguiseMode(mode: DisguiseMode) {
        prefs.putString(Keys.DISGUISE_MODE, mode.name)
    }

    override suspend fun setQuickPause(durationMs: Long?, nowEpochMs: Long, nowElapsedMs: Long) {
        val untilEpoch = if (durationMs != null && durationMs > 0L) {
            nowEpochMs + durationMs
        } else {
            0L
        }
        prefs.putString(Keys.QUICK_PAUSE_UNTIL_EPOCH_MS, untilEpoch.toString())
    }

    override suspend fun setCredentialConfigured(configured: Boolean) {
        prefs.putString(Keys.CREDENTIAL_CONFIGURED, configured.toString())
    }

    override suspend fun applyRestoredSettings(settings: VaultSettings) {
        prefs.putBatch(
            mapOf(
                Pair(Keys.PROTECTION_ENABLED, settings.protectionEnabled.toString()),
                Pair(Keys.PRIMARY_AUTH_METHOD, settings.primaryAuthMethod.name),
                Pair(Keys.PIN_LENGTH, settings.pinLength.coerceIn(4, 6).toString()),
                Pair(Keys.BIOMETRIC_ENABLED, settings.biometricEnabled.toString()),
                Pair(Keys.SCRAMBLE_KEYPAD, settings.scrambleKeypad.toString()),
                Pair(Keys.INVISIBLE_PATTERN_LINE, settings.invisiblePatternLine.toString()),
                Pair(Keys.FAKE_CRASH_MODE, settings.fakeCrashMode.toString()),
                Pair(Keys.INTRUDER_SELFIE_ENABLED, settings.intruderSelfieEnabled.toString()),
                Pair(Keys.INTRUDER_THRESHOLD, settings.intruderAttemptThreshold.coerceIn(1, 10).toString()),
                Pair(Keys.PROTECT_SYSTEM_SETTINGS, settings.protectSystemSettings.toString()),
                Pair(Keys.PROTECT_UNINSTALL, settings.protectUninstall.toString()),
                Pair(Keys.LOCK_SELF_ON_LAUNCH, settings.lockVaultGuardOnLaunch.toString()),
                Pair(Keys.OVERLAY_SHIELD_ENABLED, settings.overlayShieldEnabled.toString()),
                Pair(Keys.RELOCK_MODE, settings.reLockPolicy.mode.name),
                Pair(Keys.RELOCK_GRACE_SECONDS, settings.reLockPolicy.gracePeriodSeconds.coerceIn(5, 3600).toString()),
                Pair(Keys.THEME_MODE, settings.themeMode.name),
                Pair(Keys.DISGUISE_MODE, settings.disguiseMode.name),
                Pair(Keys.CREDENTIAL_CONFIGURED, settings.isCredentialConfigured.toString())
            )
        )
    }

    private fun decodeSettings(map: Map<String, String>): VaultSettings {
        val nowEpoch = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val pausedUntilEpoch = map[Keys.QUICK_PAUSE_UNTIL_EPOCH_MS.name]?.toLongOrNull() ?: 0L
        val remainingPauseMs = (pausedUntilEpoch - nowEpoch).coerceIn(0L, MAX_PAUSE_MS)
        val pauseState = if (remainingPauseMs > 0L) {
            QuickPauseState(
                isPaused = true,
                pausedUntilEpochMs = pausedUntilEpoch,
                pausedUntilElapsedMs = nowElapsed + remainingPauseMs
            )
        } else {
            QuickPauseState()
        }

        val hasPin = !map[Keys.PIN_HASH.name].isNullOrBlank()
        val hasPattern = !map[Keys.PATTERN_HASH.name].isNullOrBlank()

        return VaultSettings(
            protectionEnabled = map[Keys.PROTECTION_ENABLED.name]?.toBooleanStrictOrNull() ?: true,
            primaryAuthMethod = map[Keys.PRIMARY_AUTH_METHOD.name]
                ?.let { runCatching { AuthMethod.valueOf(it) }.getOrNull() }
                ?: AuthMethod.PIN,
            pinLength = map[Keys.PIN_LENGTH.name]?.toIntOrNull()?.coerceIn(4, 6) ?: 4,
            biometricEnabled = map[Keys.BIOMETRIC_ENABLED.name]?.toBooleanStrictOrNull() ?: true,
            scrambleKeypad = map[Keys.SCRAMBLE_KEYPAD.name]?.toBooleanStrictOrNull() ?: true,
            invisiblePatternLine = map[Keys.INVISIBLE_PATTERN_LINE.name]?.toBooleanStrictOrNull() ?: false,
            fakeCrashMode = map[Keys.FAKE_CRASH_MODE.name]?.toBooleanStrictOrNull() ?: false,
            intruderSelfieEnabled = map[Keys.INTRUDER_SELFIE_ENABLED.name]?.toBooleanStrictOrNull() ?: true,
            intruderAttemptThreshold = map[Keys.INTRUDER_THRESHOLD.name]?.toIntOrNull()?.coerceIn(1, 10) ?: 3,
            protectSystemSettings = map[Keys.PROTECT_SYSTEM_SETTINGS.name]?.toBooleanStrictOrNull() ?: false,
            protectUninstall = map[Keys.PROTECT_UNINSTALL.name]?.toBooleanStrictOrNull() ?: false,
            lockVaultGuardOnLaunch = map[Keys.LOCK_SELF_ON_LAUNCH.name]?.toBooleanStrictOrNull() ?: true,
            overlayShieldEnabled = map[Keys.OVERLAY_SHIELD_ENABLED.name]?.toBooleanStrictOrNull() ?: true,
            reLockPolicy = ReLockPolicy(
                mode = map[Keys.RELOCK_MODE.name]
                    ?.let { runCatching { ReLockMode.valueOf(it) }.getOrNull() }
                    ?: ReLockMode.IMMEDIATE,
                gracePeriodSeconds = map[Keys.RELOCK_GRACE_SECONDS.name]?.toIntOrNull()?.coerceIn(5, 3600) ?: 30
            ),
            themeMode = map[Keys.THEME_MODE.name]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            disguiseMode = map[Keys.DISGUISE_MODE.name]
                ?.let { runCatching { DisguiseMode.valueOf(it) }.getOrNull() }
                ?: DisguiseMode.DEFAULT,
            quickPauseState = pauseState,
            isCredentialConfigured = (map[Keys.CREDENTIAL_CONFIGURED.name]?.toBooleanStrictOrNull() ?: false) ||
                hasPin || hasPattern
        )
    }

    companion object {
        private const val MAX_PAUSE_MS = 24L * 60L * 60L * 1000L
    }
}
