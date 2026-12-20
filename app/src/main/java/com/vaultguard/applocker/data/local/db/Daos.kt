package com.vaultguard.applocker.data.local.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class ProfileWithDetails(
    @Embedded val profile: LockProfileEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "profileId"
    )
    val apps: List<ProfileAppCrossRef>,
    @Relation(
        parentColumn = "id",
        entityColumn = "profileId"
    )
    val schedules: List<ScheduleEntity>
)

@Dao
interface LockedAppDao {
    @Query("SELECT packageName FROM locked_apps")
    fun observeLockedPackages(): Flow<List<String>>

    @Query("SELECT packageName FROM locked_apps")
    suspend fun getAllLockedPackages(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LockedAppEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<LockedAppEntity>)

    @Query("DELETE FROM locked_apps WHERE packageName = :packageName")
    suspend fun deleteByPackage(packageName: String)

    @Query("DELETE FROM locked_apps WHERE packageName IN (:packages)")
    suspend fun deletePackages(packages: List<String>)

    @Query("DELETE FROM locked_apps")
    suspend fun clearAll()
}

@Dao
interface ProfileDao {
    @Transaction
    @Query("SELECT * FROM lock_profiles ORDER BY createdAtEpochMs ASC, id ASC")
    fun observeProfilesWithDetails(): Flow<List<ProfileWithDetails>>

    @Query("SELECT COUNT(*) FROM lock_profiles")
    suspend fun countProfiles(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: LockProfileEntity): Long

    @Update
    suspend fun updateProfile(profile: LockProfileEntity)

    @Query("UPDATE lock_profiles SET isManuallyActive = :active WHERE id = :profileId")
    suspend fun setManuallyActive(profileId: Long, active: Boolean)

    @Query("DELETE FROM lock_profiles WHERE id = :profileId")
    suspend fun deleteProfile(profileId: Long)

    @Query("DELETE FROM lock_profiles")
    suspend fun clearProfiles()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfileApps(refs: List<ProfileAppCrossRef>)

    @Query("DELETE FROM profile_app_cross_ref WHERE profileId = :profileId")
    suspend fun deleteProfileApps(profileId: Long)

    @Query("DELETE FROM profile_app_cross_ref WHERE packageName = :packageName")
    suspend fun deletePackageFromAllProfiles(packageName: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedule(schedule: ScheduleEntity): Long

    @Query("DELETE FROM profile_schedules WHERE id = :scheduleId")
    suspend fun deleteSchedule(scheduleId: Long)
}

@Dao
interface IntruderLogDao {
    @Query("SELECT * FROM intruder_logs ORDER BY timestampEpochMs DESC")
    fun observeLogs(): Flow<List<IntruderLogEntity>>

    @Query("SELECT * FROM intruder_logs WHERE id = :id")
    suspend fun getById(id: Long): IntruderLogEntity?

    @Query("SELECT * FROM intruder_logs")
    suspend fun getAll(): List<IntruderLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: IntruderLogEntity): Long

    @Query("DELETE FROM intruder_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM intruder_logs")
    suspend fun clearAll()
}
