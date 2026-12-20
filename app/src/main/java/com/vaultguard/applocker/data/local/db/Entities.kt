package com.vaultguard.applocker.data.local.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.ProfilePreset
import java.time.DayOfWeek

@Entity(tableName = "locked_apps")
data class LockedAppEntity(
    @PrimaryKey val packageName: String,
    val addedAtEpochMs: Long
)

@Entity(tableName = "lock_profiles")
data class LockProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val preset: ProfilePreset,
    val isManuallyActive: Boolean,
    val createdAtEpochMs: Long
)

@Entity(
    tableName = "profile_app_cross_ref",
    primaryKeys = ["profileId", "packageName"],
    foreignKeys = [
        ForeignKey(
            entity = LockProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("profileId"), Index("packageName")]
)
data class ProfileAppCrossRef(
    val profileId: Long,
    val packageName: String
)

@Entity(
    tableName = "profile_schedules",
    foreignKeys = [
        ForeignKey(
            entity = LockProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("profileId")]
)
data class ScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val profileId: Long,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val daysOfWeek: Set<DayOfWeek>,
    val isEnabled: Boolean
)

@Entity(
    tableName = "intruder_logs",
    indices = [Index("timestampEpochMs")]
)
data class IntruderLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val packageName: String,
    val appLabel: String,
    val timestampEpochMs: Long,
    val failedAttemptCount: Int,
    val authMethodUsed: AuthMethod,
    val encryptedPhotoPath: String?
)
