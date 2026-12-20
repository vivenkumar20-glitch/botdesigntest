package com.vaultguard.applocker.data.repository

import androidx.room.withTransaction
import com.vaultguard.applocker.data.local.db.LockProfileEntity
import com.vaultguard.applocker.data.local.db.ProfileAppCrossRef
import com.vaultguard.applocker.data.local.db.ProfileDao
import com.vaultguard.applocker.data.local.db.ScheduleEntity
import com.vaultguard.applocker.data.local.db.VaultGuardDatabase
import com.vaultguard.applocker.domain.model.LockProfile
import com.vaultguard.applocker.domain.model.ProfilePreset
import com.vaultguard.applocker.domain.model.ScheduleWindow
import com.vaultguard.applocker.domain.repository.ProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.DayOfWeek

class ProfileRepositoryImpl(
    private val database: VaultGuardDatabase,
    private val profileDao: ProfileDao
) : ProfileRepository {

    override val profiles: Flow<List<LockProfile>> =
        profileDao.observeProfilesWithDetails()
            .map { rows ->
                rows.map { detail ->
                    LockProfile(
                        id = detail.profile.id,
                        name = detail.profile.name,
                        preset = detail.profile.preset,
                        isManuallyActive = detail.profile.isManuallyActive,
                        appPackages = detail.apps.map { it.packageName }.toSet(),
                        schedules = detail.schedules.map { s ->
                            ScheduleWindow(
                                id = s.id,
                                profileId = s.profileId,
                                startHour = s.startHour,
                                startMinute = s.startMinute,
                                endHour = s.endHour,
                                endMinute = s.endMinute,
                                daysOfWeek = s.daysOfWeek,
                                isEnabled = s.isEnabled
                            )
                        },
                        createdAtEpochMs = detail.profile.createdAtEpochMs
                    )
                }
            }
            .flowOn(Dispatchers.IO)

    override suspend fun ensureDefaultProfiles() {
        withContext(Dispatchers.IO) {
            if (profileDao.countProfiles() > 0) return@withContext
            val now = System.currentTimeMillis()
            val workId = profileDao.insertProfile(
                LockProfileEntity(
                    name = "Work",
                    preset = ProfilePreset.WORK,
                    isManuallyActive = false,
                    createdAtEpochMs = now
                )
            )
            profileDao.upsertSchedule(
                ScheduleEntity(
                    profileId = workId,
                    startHour = 9,
                    startMinute = 0,
                    endHour = 17,
                    endMinute = 0,
                    daysOfWeek = setOf(
                        DayOfWeek.MONDAY,
                        DayOfWeek.TUESDAY,
                        DayOfWeek.WEDNESDAY,
                        DayOfWeek.THURSDAY,
                        DayOfWeek.FRIDAY
                    ),
                    isEnabled = false
                )
            )

            val sleepId = profileDao.insertProfile(
                LockProfileEntity(
                    name = "Sleep",
                    preset = ProfilePreset.SLEEP,
                    isManuallyActive = false,
                    createdAtEpochMs = now + 1
                )
            )
            profileDao.upsertSchedule(
                ScheduleEntity(
                    profileId = sleepId,
                    startHour = 22,
                    startMinute = 30,
                    endHour = 7,
                    endMinute = 0,
                    daysOfWeek = DayOfWeek.entries.toSet(),
                    isEnabled = false
                )
            )

            profileDao.insertProfile(
                LockProfileEntity(
                    name = "Guest",
                    preset = ProfilePreset.GUEST,
                    isManuallyActive = false,
                    createdAtEpochMs = now + 2
                )
            )
        }
    }

    override suspend fun createProfile(
        name: String,
        preset: ProfilePreset,
        appPackages: Set<String>
    ): Long = withContext(Dispatchers.IO) {
        database.withTransaction {
            val id = profileDao.insertProfile(
                LockProfileEntity(
                    name = name.trim(),
                    preset = preset,
                    isManuallyActive = false,
                    createdAtEpochMs = System.currentTimeMillis()
                )
            )
            if (appPackages.isNotEmpty()) {
                profileDao.insertProfileApps(
                    appPackages.map { ProfileAppCrossRef(profileId = id, packageName = it) }
                )
            }
            id
        }
    }

    override suspend fun updateProfile(profile: LockProfile) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                profileDao.updateProfile(
                    LockProfileEntity(
                        id = profile.id,
                        name = profile.name.trim(),
                        preset = profile.preset,
                        isManuallyActive = profile.isManuallyActive,
                        createdAtEpochMs = profile.createdAtEpochMs
                    )
                )
                profileDao.deleteProfileApps(profile.id)
                if (profile.appPackages.isNotEmpty()) {
                    profileDao.insertProfileApps(
                        profile.appPackages.map { ProfileAppCrossRef(profile.id, it) }
                    )
                }
            }
        }
    }

    override suspend fun deleteProfile(profileId: Long) {
        withContext(Dispatchers.IO) {
            profileDao.deleteProfile(profileId)
        }
    }

    override suspend fun setProfileManuallyActive(profileId: Long, active: Boolean) {
        withContext(Dispatchers.IO) {
            profileDao.setManuallyActive(profileId, active)
        }
    }

    override suspend fun addOrUpdateSchedule(schedule: ScheduleWindow): Long {
        return withContext(Dispatchers.IO) {
            profileDao.upsertSchedule(
                ScheduleEntity(
                    id = schedule.id,
                    profileId = schedule.profileId,
                    startHour = schedule.startHour.coerceIn(0, 23),
                    startMinute = schedule.startMinute.coerceIn(0, 59),
                    endHour = schedule.endHour.coerceIn(0, 23),
                    endMinute = schedule.endMinute.coerceIn(0, 59),
                    daysOfWeek = schedule.daysOfWeek,
                    isEnabled = schedule.isEnabled
                )
            )
        }
    }

    override suspend fun deleteSchedule(scheduleId: Long) {
        withContext(Dispatchers.IO) {
            profileDao.deleteSchedule(scheduleId)
        }
    }

    override suspend fun replaceAllProfiles(profiles: List<LockProfile>) {
        withContext(Dispatchers.IO) {
            database.withTransaction {
                profileDao.clearProfiles()
                val baseTime = System.currentTimeMillis()
                profiles.forEachIndexed { index, profile ->
                    val newId = profileDao.insertProfile(
                        LockProfileEntity(
                            name = profile.name.trim(),
                            preset = profile.preset,
                            isManuallyActive = profile.isManuallyActive,
                            createdAtEpochMs = if (profile.createdAtEpochMs > 0L) profile.createdAtEpochMs else baseTime + index
                        )
                    )
                    if (profile.appPackages.isNotEmpty()) {
                        profileDao.insertProfileApps(
                            profile.appPackages.map { ProfileAppCrossRef(newId, it) }
                        )
                    }
                    profile.schedules.forEach { s ->
                        profileDao.upsertSchedule(
                            ScheduleEntity(
                                profileId = newId,
                                startHour = s.startHour,
                                startMinute = s.startMinute,
                                endHour = s.endHour,
                                endMinute = s.endMinute,
                                daysOfWeek = s.daysOfWeek,
                                isEnabled = s.isEnabled
                            )
                        )
                    }
                }
            }
        }
    }
}
