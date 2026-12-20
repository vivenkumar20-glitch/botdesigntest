package com.vaultguard.applocker.ui.main

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaultguard.applocker.VaultGuardApp
import com.vaultguard.applocker.domain.model.LockState
import com.vaultguard.applocker.engine.AppMonitorForegroundService
import com.vaultguard.applocker.ui.components.VaultLoadingIndicator
import com.vaultguard.applocker.ui.main.screens.SetupGateScreen
import com.vaultguard.applocker.ui.main.viewmodel.AppsViewModel
import com.vaultguard.applocker.ui.main.viewmodel.IntruderViewModel
import com.vaultguard.applocker.ui.main.viewmodel.ProfilesViewModel
import com.vaultguard.applocker.ui.main.viewmodel.SecurityViewModel
import com.vaultguard.applocker.ui.main.viewmodel.SettingsViewModel
import com.vaultguard.applocker.ui.theme.VaultGuardTheme

class MainActivity : FragmentActivity() {

    private val app: VaultGuardApp
        get() = application as VaultGuardApp

    private val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(
            settingsRepository = app.container.settingsRepository,
            authRepository = app.container.authRepository
        )
    }

    private val appsViewModel: AppsViewModel by viewModels {
        val c = app.container
        AppsViewModel.Factory(c.appLockRepository, c.settingsRepository, c.appIconCache)
    }

    private val profilesViewModel: ProfilesViewModel by viewModels {
        val c = app.container
        ProfilesViewModel.Factory(
            c.profileRepository,
            c.appLockRepository,
            c.evaluateLockPolicyUseCase,
            c.appIconCache
        )
    }

    private val securityViewModel: SecurityViewModel by viewModels {
        val c = app.container
        SecurityViewModel.Factory(
            c.settingsRepository,
            c.authRepository,
            c.intruderRepository
        )
    }

    private val settingsViewModel: SettingsViewModel by viewModels {
        val c = app.container
        SettingsViewModel.Factory(
            permissionChecker = c.permissionChecker,
            settingsRepository = c.settingsRepository,
            appLockRepository = c.appLockRepository,
            profileRepository = c.profileRepository,
            authRepository = c.authRepository,
            disguiseManager = c.disguiseManager,
            backupManager = c.backupManager,
            coordinator = c.engineCoordinator
        )
    }

    private val intruderViewModel: IntruderViewModel by viewModels {
        IntruderViewModel.Factory(app.container.intruderRepository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        app.container.engineCoordinator.startIfNeeded()
        AppMonitorForegroundService.startSafely(this)

        setContent {
            val mainState by mainViewModel.uiState.collectAsStateWithLifecycle()
            val lockState by app.container.engineCoordinator.lockState.collectAsStateWithLifecycle()
            val sessionAuthed by mainViewModel.sessionAuthenticated.collectAsStateWithLifecycle()

            LaunchedEffect(lockState) {
                if (lockState is LockState.UnlockedGrace &&
                    (lockState as LockState.UnlockedGrace).activePackage == packageName
                ) {
                    mainViewModel.markSessionAuthenticated()
                }
            }

            // Trigger self-lock once settings are loaded and a credential is already configured.
            val requiresSelfGate = mainState.isCredentialConfigured &&
                mainState.lockVaultGuardOnLaunch &&
                !sessionAuthed

            LaunchedEffect(mainState.isLoading, requiresSelfGate) {
                if (!mainState.isLoading && requiresSelfGate) {
                    app.container.engineCoordinator.requestSelfLockOnVaultGuardLaunch()
                }
            }

            VaultGuardTheme(themeMode = mainState.themeMode) {
                when {
                    mainState.isLoading || requiresSelfGate -> {
                        Surface(modifier = Modifier.fillMaxSize()) {
                            Box(contentAlignment = Alignment.Center) {
                                VaultLoadingIndicator()
                            }
                        }
                    }
                    !mainState.isCredentialConfigured -> {
                        SetupGateScreen(
                            externalError = mainState.setupError,
                            onCompletePin = mainViewModel::completePinSetup,
                            onCompletePattern = mainViewModel::completePatternSetup,
                            onClearError = mainViewModel::clearSetupError
                        )
                    }
                    else -> {
                        VaultGuardRootScaffold(
                            appsViewModel = appsViewModel,
                            profilesViewModel = profilesViewModel,
                            securityViewModel = securityViewModel,
                            settingsViewModel = settingsViewModel,
                            intruderViewModel = intruderViewModel
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        settingsViewModel.refreshPermissions()
    }
}
