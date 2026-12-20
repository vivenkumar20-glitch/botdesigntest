package com.vaultguard.applocker.domain.repository

import com.vaultguard.applocker.domain.model.AppInfo
import kotlinx.coroutines.flow.Flow

interface AppLockRepository {
    val lockedPackageNames: Flow<Set<String>>
    val installedApps: Flow<List<AppInfo>>

    suspend fun refreshInstalledApps()
    suspend fun setAppLocked(packageName: String, locked: Boolean)
    suspend fun setMultipleAppsLocked(packages: Set<String>, locked: Boolean)
    suspend fun removeUninstalledPackage(packageName: String)
    suspend fun getAppLabel(packageName: String): String
    suspend fun replaceAllLockedPackages(packages: Set<String>)
}
