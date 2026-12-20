package com.vaultguard.applocker.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        LockedAppEntity::class,
        LockProfileEntity::class,
        ProfileAppCrossRef::class,
        ScheduleEntity::class,
        IntruderLogEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(VaultTypeConverters::class)
abstract class VaultGuardDatabase : RoomDatabase() {
    abstract fun lockedAppDao(): LockedAppDao
    abstract fun profileDao(): ProfileDao
    abstract fun intruderLogDao(): IntruderLogDao

    companion object {
        private const val DATABASE_NAME = "vaultguard.db"

        fun create(context: Context): VaultGuardDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                VaultGuardDatabase::class.java,
                DATABASE_NAME
            )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
