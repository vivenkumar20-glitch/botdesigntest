package com.vaultguard.applocker.domain.repository

import com.vaultguard.applocker.domain.model.LockProfile
import com.vaultguard.applocker.domain.model.ProfilePreset
import com.vaultguard.applocker.domain.model.ScheduleWindow
import kotlinx.coroutines.flow.Flow

interface ProfileRepository {
    val profiles: Flow<List<LockProfile>>

    suspend fun ensureDefaultProfiles()
    suspend fun createProfile(
        name: String,
        preset: ProfilePreset,
        appPackages: Set<String>
    ): Long

    suspend fun updateProfile(profile: LockProfile)
    suspend fun deleteProfile(profileId: Long)
    suspend fun setProfileManuallyActive(profileId: Long, active: Boolean)
    suspend fun addOrUpdateSchedule(schedule: ScheduleWindow): Long
    suspend fun deleteSchedule(scheduleId: Long)
    suspend fun replaceAllProfiles(profiles: List<LockProfile>)
}
