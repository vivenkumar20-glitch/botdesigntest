package com.vaultguard.applocker.domain.model

import java.time.DayOfWeek

enum class AuthMethod {
    PIN,
    PATTERN
}

enum class ReLockMode {
    IMMEDIATE,
    SCREEN_OFF,
    GRACE_PERIOD
}

data class ReLockPolicy(
    val mode: ReLockMode = ReLockMode.IMMEDIATE,
    val gracePeriodSeconds: Int = 30
)

data class QuickPauseState(
    val isPaused: Boolean = false,
    val pausedUntilEpochMs: Long = 0L,
    val pausedUntilElapsedMs: Long = 0L
)

enum class ProfilePreset {
    WORK,
    SLEEP,
    GUEST,
    CUSTOM
}

data class ScheduleWindow(
    val id: Long = 0L,
    val profileId: Long,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val daysOfWeek: Set<DayOfWeek>,
    val isEnabled: Boolean = true
)

data class LockProfile(
    val id: Long = 0L,
    val name: String,
    val preset: ProfilePreset = ProfilePreset.CUSTOM,
    val isManuallyActive: Boolean = false,
    val appPackages: Set<String> = emptySet(),
    val schedules: List<ScheduleWindow> = emptyList(),
    val createdAtEpochMs: Long = 0L
)

data class VaultSettings(
    val protectionEnabled: Boolean = true,
    val primaryAuthMethod: AuthMethod = AuthMethod.PIN,
    val pinLength: Int = 4,
    val biometricEnabled: Boolean = true,
    val scrambleKeypad: Boolean = true,
    val invisiblePatternLine: Boolean = false,
    val fakeCrashMode: Boolean = false,
    val intruderSelfieEnabled: Boolean = true,
    val intruderAttemptThreshold: Int = 3,
    val protectSystemSettings: Boolean = false,
    val protectUninstall: Boolean = false,
    val lockVaultGuardOnLaunch: Boolean = true,
    val overlayShieldEnabled: Boolean = true,
    val reLockPolicy: ReLockPolicy = ReLockPolicy(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val disguiseMode: DisguiseMode = DisguiseMode.DEFAULT,
    val quickPauseState: QuickPauseState = QuickPauseState(),
    val isCredentialConfigured: Boolean = false
)
