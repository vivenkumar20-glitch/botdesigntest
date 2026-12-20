package com.vaultguard.applocker.data.local.db

import androidx.room.TypeConverter
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.ProfilePreset
import java.time.DayOfWeek

class VaultTypeConverters {

    @TypeConverter
    fun fromDayOfWeekSet(days: Set<DayOfWeek>): String =
        days.sortedBy { it.value }.joinToString(",") { it.name }

    @TypeConverter
    fun toDayOfWeekSet(raw: String): Set<DayOfWeek> {
        if (raw.isBlank()) return emptySet()
        return raw.split(',')
            .mapNotNull { runCatching { DayOfWeek.valueOf(it.trim()) }.getOrNull() }
            .toSet()
    }

    @TypeConverter
    fun fromAuthMethod(method: AuthMethod): String = method.name

    @TypeConverter
    fun toAuthMethod(raw: String): AuthMethod =
        runCatching { AuthMethod.valueOf(raw) }.getOrDefault(AuthMethod.PIN)

    @TypeConverter
    fun fromProfilePreset(preset: ProfilePreset): String = preset.name

    @TypeConverter
    fun toProfilePreset(raw: String): ProfilePreset =
        runCatching { ProfilePreset.valueOf(raw) }.getOrDefault(ProfilePreset.CUSTOM)
}
