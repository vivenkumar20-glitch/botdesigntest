package com.vaultguard.applocker.domain.usecase

import com.vaultguard.applocker.domain.model.LockProfile
import com.vaultguard.applocker.domain.model.ProfilePreset
import com.vaultguard.applocker.domain.model.QuickPauseState
import com.vaultguard.applocker.domain.model.ScheduleWindow
import com.vaultguard.applocker.domain.model.VaultSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class EvaluateLockPolicyUseCaseTest {

    private val useCase = EvaluateLockPolicyUseCase()

    @Test
    fun overnightSchedule_locksAcrossMidnight() {
        val sleepProfile = LockProfile(
            id = 1L,
            name = "Sleep",
            preset = ProfilePreset.SLEEP,
            appPackages = setOf("com.video.app"),
            schedules = listOf(
                ScheduleWindow(
                    id = 10L,
                    profileId = 1L,
                    startHour = 22,
                    startMinute = 30,
                    endHour = 7,
                    endMinute = 0,
                    daysOfWeek = setOf(DayOfWeek.MONDAY),
                    isEnabled = true
                )
            )
        )
        val snapshot = LockPolicySnapshot(
            directlyLockedPackages = emptySet(),
            profiles = listOf(sleepProfile),
            settings = VaultSettings(protectSystemSettings = false),
            selfPackageName = "com.vaultguard.applocker",
            protectedSettingsPackages = setOf("com.android.settings")
        )

        val mondayNight = ZonedDateTime.of(2026, 12, 21, 23, 0, 0, 0, ZoneId.of("UTC"))
        val tuesdayEarly = ZonedDateTime.of(2026, 12, 22, 6, 30, 0, 0, ZoneId.of("UTC"))
        val tuesdayMorning = ZonedDateTime.of(2026, 12, 22, 8, 0, 0, 0, ZoneId.of("UTC"))

        assertTrue(useCase.shouldLockPackage("com.video.app", snapshot, emptySet(), mondayNight, 1_000L))
        assertTrue(useCase.shouldLockPackage("com.video.app", snapshot, emptySet(), tuesdayEarly, 1_000L))
        assertFalse(useCase.shouldLockPackage("com.video.app", snapshot, emptySet(), tuesdayMorning, 1_000L))
    }

    @Test
    fun protectedSettings_respectsTemporaryGrantWindow() {
        val snapshot = LockPolicySnapshot(
            directlyLockedPackages = emptySet(),
            profiles = emptyList(),
            settings = VaultSettings(protectSystemSettings = true),
            selfPackageName = "com.vaultguard.applocker",
            protectedSettingsPackages = setOf("com.android.settings"),
            settingsGrantUntilElapsedMs = 10_000L
        )
        val now = ZonedDateTime.of(2026, 12, 20, 12, 0, 0, 0, ZoneId.of("UTC"))

        assertFalse(useCase.shouldLockPackage("com.android.settings", snapshot, emptySet(), now, 5_000L))
        assertTrue(useCase.shouldLockPackage("com.android.settings", snapshot, emptySet(), now, 10_000L))
    }

    @Test
    fun quickPause_suppressesLockUntilExpired() {
        val snapshot = LockPolicySnapshot(
            directlyLockedPackages = setOf("com.bank.app"),
            profiles = emptyList(),
            settings = VaultSettings(
                quickPauseState = QuickPauseState(
                    isPaused = true,
                    pausedUntilEpochMs = 999_999L,
                    pausedUntilElapsedMs = 60_000L
                )
            ),
            selfPackageName = "com.vaultguard.applocker",
            protectedSettingsPackages = emptySet()
        )
        val now = ZonedDateTime.of(2026, 12, 20, 12, 0, 0, 0, ZoneId.of("UTC"))

        assertFalse(useCase.shouldLockPackage("com.bank.app", snapshot, emptySet(), now, 30_000L))
        assertTrue(useCase.shouldLockPackage("com.bank.app", snapshot, emptySet(), now, 65_000L))
    }

    @Test
    fun defaults_doNotLockSettingsOrPackageInstallerEvenIfListed() {
        val defaultSettings = VaultSettings()
        assertTrue(defaultSettings.protectionEnabled)
        assertFalse(defaultSettings.protectSystemSettings)
        assertFalse(defaultSettings.protectUninstall)

        val snapshot = LockPolicySnapshot(
            directlyLockedPackages = setOf(
                "com.android.settings",
                "com.android.packageinstaller",
                "com.google.android.packageinstaller"
            ),
            profiles = emptyList(),
            settings = defaultSettings,
            selfPackageName = "com.vaultguard.applocker",
            systemSettingsPackages = setOf("com.android.settings"),
            packageInstallerPackages = setOf(
                "com.android.packageinstaller",
                "com.google.android.packageinstaller"
            )
        )
        val now = ZonedDateTime.of(2026, 12, 20, 12, 0, 0, 0, ZoneId.of("UTC"))

        assertFalse(useCase.shouldLockPackage("com.android.settings", snapshot, emptySet(), now, 1_000L))
        assertFalse(useCase.shouldLockPackage("com.android.packageinstaller", snapshot, emptySet(), now, 1_000L))
        assertFalse(useCase.shouldLockPackage("com.google.android.packageinstaller", snapshot, emptySet(), now, 1_000L))
    }

    @Test
    fun masterProtectionDisabled_suspendsAllAppLocking() {
        val snapshot = LockPolicySnapshot(
            directlyLockedPackages = setOf("com.bank.app"),
            profiles = emptyList(),
            settings = VaultSettings(
                protectionEnabled = false,
                protectSystemSettings = true,
                protectUninstall = true
            ),
            selfPackageName = "com.vaultguard.applocker",
            systemSettingsPackages = setOf("com.android.settings"),
            packageInstallerPackages = setOf("com.google.android.packageinstaller")
        )
        val now = ZonedDateTime.of(2026, 12, 20, 12, 0, 0, 0, ZoneId.of("UTC"))

        assertFalse(useCase.shouldLockPackage("com.bank.app", snapshot, emptySet(), now, 1_000L))
        assertFalse(useCase.shouldLockPackage("com.android.settings", snapshot, emptySet(), now, 1_000L))
        assertFalse(useCase.shouldLockPackage("com.google.android.packageinstaller", snapshot, emptySet(), now, 1_000L))
    }
}
