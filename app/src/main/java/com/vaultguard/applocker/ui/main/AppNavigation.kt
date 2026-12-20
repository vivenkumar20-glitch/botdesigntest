package com.vaultguard.applocker.ui.main

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vaultguard.applocker.ui.main.screens.AppsScreen
import com.vaultguard.applocker.ui.main.screens.IntruderGalleryScreen
import com.vaultguard.applocker.ui.main.screens.ProfilesScreen
import com.vaultguard.applocker.ui.main.screens.RestrictedSettingsGuideScreen
import com.vaultguard.applocker.ui.main.screens.SecurityScreen
import com.vaultguard.applocker.ui.main.screens.SettingsScreen
import com.vaultguard.applocker.ui.main.viewmodel.AppsViewModel
import com.vaultguard.applocker.ui.main.viewmodel.IntruderViewModel
import com.vaultguard.applocker.ui.main.viewmodel.ProfilesViewModel
import com.vaultguard.applocker.ui.main.viewmodel.SecurityViewModel
import com.vaultguard.applocker.ui.main.viewmodel.SettingsViewModel
import com.vaultguard.applocker.ui.theme.VaultMotion
import kotlinx.serialization.Serializable

sealed interface AppRoute {
    @Serializable
    data object Apps : AppRoute

    @Serializable
    data object Profiles : AppRoute

    @Serializable
    data object Security : AppRoute

    @Serializable
    data object Settings : AppRoute

    @Serializable
    data object IntruderGallery : AppRoute

    @Serializable
    data object RestrictedSettingsGuide : AppRoute
}

private data class TopLevelTab(
    val route: AppRoute,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val TopLevelTabs = listOf(
    TopLevelTab(AppRoute.Apps, "Apps", Icons.Rounded.Apps, Icons.Outlined.Apps),
    TopLevelTab(AppRoute.Profiles, "Profiles", Icons.Rounded.Group, Icons.Outlined.Group),
    TopLevelTab(AppRoute.Security, "Security", Icons.Rounded.Security, Icons.Outlined.Security),
    TopLevelTab(AppRoute.Settings, "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings)
)

@Composable
fun VaultGuardRootScaffold(
    appsViewModel: AppsViewModel,
    profilesViewModel: ProfilesViewModel,
    securityViewModel: SecurityViewModel,
    settingsViewModel: SettingsViewModel,
    intruderViewModel: IntruderViewModel
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val showBottomBar = TopLevelTabs.any { tab ->
        currentDestination?.hasRoute(tab.route::class) == true
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    TopLevelTabs.forEach { tab ->
                        val selected = currentDestination?.hasRoute(tab.route::class) == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label
                                )
                            },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            NavHost(
                navController = navController,
                startDestination = AppRoute.Apps,
                enterTransition = { fadeIn(VaultMotion.effectsFastFloat()) },
                exitTransition = { fadeOut(VaultMotion.effectsFastFloat()) },
                popEnterTransition = {
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = VaultMotion.spatialIntOffset()
                    ) + fadeIn(VaultMotion.effectsFastFloat())
                },
                popExitTransition = {
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = VaultMotion.spatialIntOffset()
                    ) + fadeOut(VaultMotion.effectsFastFloat())
                }
            ) {
                composable<AppRoute.Apps> {
                    val state by appsViewModel.uiState.collectAsStateWithLifecycle()
                    AppsScreen(
                        state = state,
                        iconCache = appsViewModel.iconCache,
                        onQueryChange = appsViewModel::onQueryChange,
                        onFilterChange = appsViewModel::onFilterChange,
                        onToggleLock = appsViewModel::onToggleAppLock,
                        onToggleProtectionEnabled = appsViewModel::onToggleProtectionEnabled,
                        onQuickPauseSelect = appsViewModel::onToggleQuickPause,
                        onRefresh = appsViewModel::refreshApps
                    )
                }

                composable<AppRoute.Profiles> {
                    val state by profilesViewModel.uiState.collectAsStateWithLifecycle()
                    ProfilesScreen(
                        state = state,
                        iconCache = profilesViewModel.iconCache,
                        onToggleProfileActive = profilesViewModel::toggleProfileActive,
                        onCreateProfile = profilesViewModel::createProfile,
                        onUpdateProfileApps = profilesViewModel::updateProfileApps,
                        onDeleteProfile = profilesViewModel::deleteProfile,
                        onSaveSchedule = profilesViewModel::saveSchedule,
                        onToggleSchedule = profilesViewModel::toggleSchedule,
                        onDeleteSchedule = profilesViewModel::deleteSchedule
                    )
                }

                composable<AppRoute.Security> {
                    val state by securityViewModel.uiState.collectAsStateWithLifecycle()
                    SecurityScreen(
                        state = state,
                        onSetPrimaryAuth = securityViewModel::setPrimaryAuthMethod,
                        onUpdatePin = securityViewModel::updatePin,
                        onUpdatePattern = securityViewModel::updatePattern,
                        onBiometricChanged = securityViewModel::setBiometricEnabled,
                        onScrambleChanged = securityViewModel::setScrambleKeypad,
                        onInvisiblePatternChanged = securityViewModel::setInvisiblePatternLine,
                        onFakeCrashChanged = securityViewModel::setFakeCrashMode,
                        onIntruderSelfieChanged = securityViewModel::setIntruderSelfieEnabled,
                        onIntruderThresholdChanged = securityViewModel::setIntruderThreshold,
                        onProtectSettingsChanged = securityViewModel::setProtectSystemSettings,
                        onProtectUninstallChanged = securityViewModel::setProtectUninstall,
                        onSelfLockChanged = securityViewModel::setLockVaultGuardOnLaunch,
                        onOverlayShieldChanged = securityViewModel::setOverlayShieldEnabled,
                        onReLockModeChanged = securityViewModel::setReLockMode,
                        onGracePeriodChanged = securityViewModel::setGracePeriodSeconds,
                        onOpenIntruderGallery = { navController.navigate(AppRoute.IntruderGallery) },
                        onClearFeedback = securityViewModel::clearFeedback
                    )
                }

                composable<AppRoute.Settings> {
                    val state by settingsViewModel.uiState.collectAsStateWithLifecycle()
                    SettingsScreen(
                        state = state,
                        permissionChecker = settingsViewModel.permissionChecker,
                        onRefreshPermissions = settingsViewModel::refreshPermissions,
                        onGrantTempSettingsWindow = settingsViewModel::grantTemporarySettingsWindow,
                        onThemeChanged = settingsViewModel::setThemeMode,
                        onDisguiseChanged = settingsViewModel::setDisguiseMode,
                        onOpenRestrictedSettingsGuide = {
                            navController.navigate(AppRoute.RestrictedSettingsGuide)
                        },
                        onExportBackupJson = settingsViewModel::buildEncryptedBackupJson,
                        onImportBackupJson = settingsViewModel::restoreEncryptedBackupJson,
                        onClearMessage = settingsViewModel::clearStatusMessage
                    )
                }

                composable<AppRoute.IntruderGallery> {
                    val logs by intruderViewModel.logs.collectAsStateWithLifecycle()
                    IntruderGalleryScreen(
                        logs = logs,
                        loadDecryptedImage = intruderViewModel::loadDecryptedImage,
                        onDeleteLog = intruderViewModel::deleteLog,
                        onClearAll = intruderViewModel::clearAllLogs,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable<AppRoute.RestrictedSettingsGuide> {
                    RestrictedSettingsGuideScreen(
                        permissionChecker = settingsViewModel.permissionChecker,
                        onGrantTempSettingsWindow = settingsViewModel::grantTemporarySettingsWindow,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }
}
