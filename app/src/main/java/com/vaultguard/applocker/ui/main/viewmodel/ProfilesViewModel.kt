package com.vaultguard.applocker.ui.main.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vaultguard.applocker.core.util.AppIconCache
import com.vaultguard.applocker.domain.model.AppInfo
import com.vaultguard.applocker.domain.model.LockProfile
import com.vaultguard.applocker.domain.model.ProfilePreset
import com.vaultguard.applocker.domain.model.ScheduleWindow
import com.vaultguard.applocker.domain.repository.AppLockRepository
import com.vaultguard.applocker.domain.repository.ProfileRepository
import com.vaultguard.applocker.domain.usecase.EvaluateLockPolicyUseCase
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.ZonedDateTime

data class ProfileItemUi(
    val profile: LockProfile,
    val isCurrentlyEffective: Boolean
)

data class ProfilesUiState(
    val profiles: List<ProfileItemUi> = emptyList(),
    val availableApps: List<AppInfo> = emptyList()
)

class ProfilesViewModel(
    private val profileRepository: ProfileRepository,
    private val appLockRepository: AppLockRepository,
    private val evaluateLockPolicy: EvaluateLockPolicyUseCase,
    val iconCache: AppIconCache
) : ViewModel() {

    init {
        viewModelScope.launch {
            profileRepository.ensureDefaultProfiles()
        }
    }

    val uiState: StateFlow<ProfilesUiState> = combine(
        profileRepository.profiles,
        appLockRepository.installedApps
    ) { profiles, apps ->
        val now = ZonedDateTime.now()
        ProfilesUiState(
            profiles = profiles.map { p ->
                ProfileItemUi(
                    profile = p,
                    isCurrentlyEffective = evaluateLockPolicy.isProfileActive(p, now)
                )
            },
            availableApps = apps
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ProfilesUiState()
    )

    fun toggleProfileActive(profileId: Long, active: Boolean) {
        viewModelScope.launch {
            profileRepository.setProfileManuallyActive(profileId, active)
        }
    }

    fun createProfile(name: String, preset: ProfilePreset, appPackages: Set<String>) {
        if (name.isBlank()) return
        viewModelScope.launch {
            profileRepository.createProfile(name.trim(), preset, appPackages)
        }
    }

    fun updateProfileApps(profile: LockProfile, packages: Set<String>) {
        viewModelScope.launch {
            profileRepository.updateProfile(profile.copy(appPackages = packages))
        }
    }

    fun deleteProfile(profileId: Long) {
        viewModelScope.launch {
            profileRepository.deleteProfile(profileId)
        }
    }

    fun saveSchedule(
        scheduleId: Long,
        profileId: Long,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
        daysOfWeek: Set<DayOfWeek>,
        isEnabled: Boolean
    ) {
        if (daysOfWeek.isEmpty()) return
        viewModelScope.launch {
            profileRepository.addOrUpdateSchedule(
                ScheduleWindow(
                    id = scheduleId,
                    profileId = profileId,
                    startHour = startHour,
                    startMinute = startMinute,
                    endHour = endHour,
                    endMinute = endMinute,
                    daysOfWeek = daysOfWeek,
                    isEnabled = isEnabled
                )
            )
        }
    }

    fun toggleSchedule(schedule: ScheduleWindow, enabled: Boolean) {
        viewModelScope.launch {
            profileRepository.addOrUpdateSchedule(schedule.copy(isEnabled = enabled))
        }
    }

    fun deleteSchedule(scheduleId: Long) {
        viewModelScope.launch {
            profileRepository.deleteSchedule(scheduleId)
        }
    }

    class Factory(
        private val profileRepository: ProfileRepository,
        private val appLockRepository: AppLockRepository,
        private val evaluateLockPolicy: EvaluateLockPolicyUseCase,
        private val iconCache: AppIconCache
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ProfilesViewModel(
                profileRepository,
                appLockRepository,
                evaluateLockPolicy,
                iconCache
            ) as T
        }
    }
}
