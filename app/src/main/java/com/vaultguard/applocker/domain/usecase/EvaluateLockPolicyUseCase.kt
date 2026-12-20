package com.vaultguard.applocker.domain.usecase

import com.vaultguard.applocker.domain.model.LockProfile
import com.vaultguard.applocker.domain.model.ScheduleWindow
import com.vaultguard.applocker.domain.model.VaultSettings
import java.time.ZonedDateTime

data class LockPolicySnapshot(
    val directlyLockedPackages: Set<String>,
    val profiles: List<LockProfile>,
    val settings: VaultSettings,
    val selfPackageName: String,
    val protectedSettingsPackages: Set<String> = emptySet(),
    val settingsGrantUntilElapsedMs: Long = 0L,
    val systemSettingsPackages: Set<String> = protectedSettingsPackages.filter { it == "com.android.settings" }.toSet(),
    val packageInstallerPackages: Set<String> = protectedSettingsPackages.filter { it != "com.android.settings" }.toSet()
)

class EvaluateLockPolicyUseCase {

    fun computeEffectiveLockedPackages(
        snapshot: LockPolicySnapshot,
        nowDateTime: ZonedDateTime = ZonedDateTime.now(),
        nowElapsedMs: Long
    ): Set<String> {
        if (!snapshot.settings.protectionEnabled) return emptySet()

        val result = HashSet<String>(snapshot.directlyLockedPackages)

        for (profile in snapshot.profiles) {
            if (isProfileActive(profile, nowDateTime)) {
                result.addAll(profile.appPackages)
            }
        }

        val grantActive = nowElapsedMs < snapshot.settingsGrantUntilElapsedMs

        if (snapshot.settings.protectSystemSettings && !grantActive) {
            result.addAll(snapshot.systemSettingsPackages)
        } else {
            // Never lock System Settings unless explicitly enabled and outside temp grant window.
            result.removeAll(snapshot.systemSettingsPackages)
        }

        if (snapshot.settings.protectUninstall && !grantActive) {
            result.addAll(snapshot.packageInstallerPackages)
        } else {
            // Never lock Package Installers unless Uninstall Protection is explicitly enabled.
            result.removeAll(snapshot.packageInstallerPackages)
        }

        // Never lock VaultGuard via external accessibility/usage detection loops.
        result.remove(snapshot.selfPackageName)
        return result
    }

    fun isProfileActive(
        profile: LockProfile,
        nowDateTime: ZonedDateTime = ZonedDateTime.now()
    ): Boolean {
        if (profile.isManuallyActive) return true
        return profile.schedules.any { it.isEnabled && isScheduleActive(it, nowDateTime) }
    }

    fun isScheduleActive(
        schedule: ScheduleWindow,
        nowDateTime: ZonedDateTime
    ): Boolean {
        if (!schedule.isEnabled || schedule.daysOfWeek.isEmpty()) return false

        val nowMinutes = nowDateTime.hour * 60 + nowDateTime.minute
        val startMinutes = schedule.startHour * 60 + schedule.startMinute
        val endMinutes = schedule.endHour * 60 + schedule.endMinute
        val today = nowDateTime.dayOfWeek
        val yesterday = today.minus(1)

        return when {
            startMinutes == endMinutes -> today in schedule.daysOfWeek
            startMinutes < endMinutes -> {
                today in schedule.daysOfWeek && nowMinutes >= startMinutes && nowMinutes < endMinutes
            }
            else -> {
                // Overnight schedule (e.g., 22:00 -> 07:00)
                (today in schedule.daysOfWeek && nowMinutes >= startMinutes) ||
                    (yesterday in schedule.daysOfWeek && nowMinutes < endMinutes)
            }
        }
    }

    fun shouldLockPackage(
        packageName: String,
        snapshot: LockPolicySnapshot,
        excludedPackages: Set<String>,
        nowDateTime: ZonedDateTime = ZonedDateTime.now(),
        nowElapsedMs: Long
    ): Boolean {
        if (packageName.isBlank()) return false
        if (!snapshot.settings.protectionEnabled) return false
        if (packageName == snapshot.selfPackageName) return false
        if (packageName in excludedPackages) return false

        val pause = snapshot.settings.quickPauseState
        if (pause.isPaused && pause.pausedUntilElapsedMs > nowElapsedMs) {
            return false
        }

        val effectiveLocked = computeEffectiveLockedPackages(snapshot, nowDateTime, nowElapsedMs)
        return packageName in effectiveLocked
    }
}
