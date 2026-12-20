package com.vaultguard.applocker.data.repository

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.vaultguard.applocker.core.util.PackageExclusions
import com.vaultguard.applocker.data.local.db.LockedAppDao
import com.vaultguard.applocker.data.local.db.LockedAppEntity
import com.vaultguard.applocker.data.local.db.ProfileDao
import com.vaultguard.applocker.domain.model.AppInfo
import com.vaultguard.applocker.domain.repository.AppLockRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class AppLockRepositoryImpl(
    private val context: Context,
    private val lockedAppDao: LockedAppDao,
    private val profileDao: ProfileDao,
    private val packageExclusions: PackageExclusions
) : AppLockRepository {

    private data class RawInstalledApp(
        val packageName: String,
        val label: String,
        val isSystemApp: Boolean,
        val categoryName: String
    )

    private val rawInstalledApps = MutableStateFlow<List<RawInstalledApp>>(emptyList())

    override val lockedPackageNames: Flow<Set<String>> =
        lockedAppDao.observeLockedPackages()
            .map { it.toSet() }
            .flowOn(Dispatchers.IO)

    override val installedApps: Flow<List<AppInfo>> =
        combine(rawInstalledApps, lockedPackageNames) { rawList, lockedSet ->
            rawList.map { raw ->
                AppInfo(
                    packageName = raw.packageName,
                    label = raw.label,
                    isSystemApp = raw.isSystemApp,
                    isLocked = raw.packageName in lockedSet,
                    categoryName = raw.categoryName
                )
            }
        }.flowOn(Dispatchers.Default)

    override suspend fun refreshInstalledApps() {
        val loaded = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
            apps.asSequence()
                .filter { app ->
                    !packageExclusions.isUnselectableSystemCore(app.packageName) &&
                        (pm.getLaunchIntentForPackage(app.packageName) != null ||
                            app.packageName in PackageExclusions.PROTECTED_SETTINGS_PACKAGES)
                }
                .map { app ->
                    val label = runCatching { pm.getApplicationLabel(app).toString() }
                        .getOrDefault(app.packageName)
                    val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                    val category = ApplicationInfo.getCategoryTitle(context, app.category)?.toString().orEmpty()
                    RawInstalledApp(
                        packageName = app.packageName,
                        label = label,
                        isSystemApp = isSystem,
                        categoryName = category
                    )
                }
                .distinctBy { it.packageName }
                .sortedWith(compareBy<RawInstalledApp> { it.isSystemApp }.thenBy { it.label.lowercase() })
                .toList()
        }
        rawInstalledApps.value = loaded
    }

    override suspend fun setAppLocked(packageName: String, locked: Boolean) {
        withContext(Dispatchers.IO) {
            if (locked) {
                lockedAppDao.upsert(
                    LockedAppEntity(
                        packageName = packageName,
                        addedAtEpochMs = System.currentTimeMillis()
                    )
                )
            } else {
                lockedAppDao.deleteByPackage(packageName)
            }
        }
    }

    override suspend fun setMultipleAppsLocked(packages: Set<String>, locked: Boolean) {
        if (packages.isEmpty()) return
        withContext(Dispatchers.IO) {
            if (locked) {
                val now = System.currentTimeMillis()
                lockedAppDao.upsertAll(packages.map { LockedAppEntity(it, now) })
            } else {
                lockedAppDao.deletePackages(packages.toList())
            }
        }
    }

    override suspend fun removeUninstalledPackage(packageName: String) {
        withContext(Dispatchers.IO) {
            lockedAppDao.deleteByPackage(packageName)
            profileDao.deletePackageFromAllProfiles(packageName)
        }
        refreshInstalledApps()
    }

    override suspend fun getAppLabel(packageName: String): String {
        if (packageName == context.packageName) return "VaultGuard"
        rawInstalledApps.value.firstOrNull { it.packageName == packageName }?.let { return it.label }
        return withContext(Dispatchers.IO) {
            try {
                val pm = context.packageManager
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(packageName, 0)
                }
                pm.getApplicationLabel(info).toString()
            } catch (_: Exception) {
                packageName
            }
        }
    }

    override suspend fun replaceAllLockedPackages(packages: Set<String>) {
        withContext(Dispatchers.IO) {
            lockedAppDao.clearAll()
            val now = System.currentTimeMillis()
            if (packages.isNotEmpty()) {
                lockedAppDao.upsertAll(packages.map { LockedAppEntity(it, now) })
            }
        }
    }
}
