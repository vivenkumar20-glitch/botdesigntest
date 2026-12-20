package com.vaultguard.applocker.ui.main.viewmodel

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vaultguard.applocker.core.util.AppIconCache
import com.vaultguard.applocker.domain.model.AppFilter
import com.vaultguard.applocker.domain.model.AppInfo
import com.vaultguard.applocker.domain.model.QuickPauseState
import com.vaultguard.applocker.domain.repository.AppLockRepository
import com.vaultguard.applocker.domain.repository.SettingsRepository
import com.vaultguard.applocker.engine.AppLockEngineCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AppsUiState(
    val apps: List<AppInfo> = emptyList(),
    val query: String = "",
    val selectedFilter: AppFilter = AppFilter.ALL,
    val totalCount: Int = 0,
    val lockedCount: Int = 0,
    val isLoading: Boolean = true,
    val protectionEnabled: Boolean = true,
    val quickPause: QuickPauseState = QuickPauseState()
)

class AppsViewModel(
    private val appLockRepository: AppLockRepository,
    private val settingsRepository: SettingsRepository,
    val iconCache: AppIconCache,
    private val coordinator: AppLockEngineCoordinator
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val selectedFilter = MutableStateFlow(AppFilter.ALL)
    private val isRefreshing = MutableStateFlow(true)

    init {
        refreshApps()
    }

    val uiState: StateFlow<AppsUiState> = combine(
        appLockRepository.installedApps,
        searchQuery,
        selectedFilter,
        settingsRepository.settings,
        isRefreshing
    ) { allApps, query, filter, settings, loading ->
        val normalizedQuery = query.trim().lowercase()
        val filtered = allApps.asSequence()
            .filter { app ->
                when (filter) {
                    AppFilter.ALL -> true
                    AppFilter.LOCKED -> app.isLocked
                    AppFilter.UNLOCKED -> !app.isLocked
                    AppFilter.SYSTEM -> app.isSystemApp
                }
            }
            .filter { app ->
                normalizedQuery.isEmpty() ||
                    app.label.lowercase().contains(normalizedQuery) ||
                    app.packageName.lowercase().contains(normalizedQuery)
            }
            .toList()

        AppsUiState(
            apps = filtered,
            query = query,
            selectedFilter = filter,
            totalCount = allApps.size,
            lockedCount = allApps.count { it.isLocked },
            isLoading = loading && allApps.isEmpty(),
            protectionEnabled = settings.protectionEnabled,
            quickPause = settings.quickPauseState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AppsUiState()
    )

    fun refreshApps() {
        viewModelScope.launch {
            isRefreshing.value = true
            try {
                appLockRepository.refreshInstalledApps()
            } finally {
                isRefreshing.value = false
            }
        }
    }

    fun onQueryChange(value: String) {
        searchQuery.value = value
    }

    fun onFilterChange(filter: AppFilter) {
        selectedFilter.value = filter
    }

    fun onToggleAppLock(packageName: String, locked: Boolean) {
        viewModelScope.launch {
            appLockRepository.setAppLocked(packageName, locked)
        }
    }

    fun onToggleProtectionEnabled(enabled: Boolean) {
        coordinator.setProtectionEnabledImmediately(enabled)
        viewModelScope.launch {
            settingsRepository.setProtectionEnabled(enabled)
            if (enabled) {
                settingsRepository.setQuickPause(
                    durationMs = null,
                    nowEpochMs = System.currentTimeMillis(),
                    nowElapsedMs = SystemClock.elapsedRealtime()
                )
            }
        }
    }

    fun onToggleQuickPause(durationMinutes: Int?) {
        viewModelScope.launch {
            val nowEpoch = System.currentTimeMillis()
            val nowElapsed = SystemClock.elapsedRealtime()
            val durationMs = durationMinutes?.let { it * 60_000L }
            settingsRepository.setQuickPause(durationMs, nowEpoch, nowElapsed)
        }
    }

    class Factory(
        private val appLockRepository: AppLockRepository,
        private val settingsRepository: SettingsRepository,
        private val iconCache: AppIconCache,
        private val coordinator: AppLockEngineCoordinator
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AppsViewModel(appLockRepository, settingsRepository, iconCache, coordinator) as T
        }
    }
}
