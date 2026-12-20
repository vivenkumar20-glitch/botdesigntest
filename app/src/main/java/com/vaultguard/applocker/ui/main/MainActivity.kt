package com.vaultguard.applocker.ui.main

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vaultguard.applocker.VaultGuardApp
import com.vaultguard.applocker.engine.AppMonitorForegroundService
import com.vaultguard.applocker.engine.SelfGateResult
import com.vaultguard.applocker.ui.components.VaultLoadingIndicator
import com.vaultguard.applocker.ui.main.screens.SetupGateScreen
import com.vaultguard.applocker.ui.main.viewmodel.AppsViewModel
import com.vaultguard.applocker.ui.main.viewmodel.IntruderViewModel
import com.vaultguard.applocker.ui.main.viewmodel.ProfilesViewModel
import com.vaultguard.applocker.ui.main.viewmodel.SecurityViewModel
import com.vaultguard.applocker.ui.main.viewmodel.SettingsViewModel
import com.vaultguard.applocker.ui.theme.VaultGuardTheme
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private val app: VaultGuardApp
        get() = application as VaultGuardApp

    private val startEpoch = mutableIntStateOf(0)

    private val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(
            settingsRepository = app.container.settingsRepository,
            authRepository = app.container.authRepository,
            initialSelfUnlockCount = app.container.engineCoordinator.selfUnlockCount.value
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
            val selfUnlockCount by app.container.engineCoordinator.selfUnlockCount.collectAsStateWithLifecycle()
            val selfLockLaunchFailed by app.container.engineCoordinator.selfLockLaunchFailed.collectAsStateWithLifecycle()
            val sessionAuthed by mainViewModel.sessionAuthenticated.collectAsStateWithLifecycle()
            val currentStartEpoch by startEpoch
            val uiScope = rememberCoroutineScope()

            val isSessionAuthenticated = sessionAuthed ||
                selfUnlockCount > mainViewModel.baselineSelfUnlockCount

            LaunchedEffect(selfUnlockCount) {
                if (selfUnlockCount > mainViewModel.baselineSelfUnlockCount) {
                    mainViewModel.markSessionAuthenticated()
                }
            }

            // Trigger self-lock once settings are loaded and a credential is already configured.
            val requiresSelfGate = !mainState.isLoading &&
                mainState.isCredentialConfigured &&
                mainState.lockVaultGuardOnLaunch &&
                !mainState.isQuickPaused &&
                !isSessionAuthenticated

            LaunchedEffect(mainState.isLoading, requiresSelfGate, currentStartEpoch) {
                if (!mainState.isLoading && requiresSelfGate) {
                    val outcome = app.container.engineCoordinator.ensureSelfLockForVaultGuardLaunch()
                    if (outcome == SelfGateResult.PAUSED_BYPASS ||
                        outcome == SelfGateResult.ALREADY_UNLOCKED
                    ) {
                        mainViewModel.markSessionAuthenticated()
                    }
                }
            }

            VaultGuardTheme(themeMode = mainState.themeMode) {
                when {
                    mainState.isLoading || requiresSelfGate -> {
                        Surface(modifier = Modifier.fillMaxSize()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp)
                            ) {
                                if (requiresSelfGate && selfLockLaunchFailed) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = "VaultGuard is locked",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Button(
                                            onClick = {
                                                uiScope.launch {
                                                    val outcome = app.container.engineCoordinator
                                                        .ensureSelfLockForVaultGuardLaunch()
                                                    if (outcome == SelfGateResult.PAUSED_BYPASS ||
                                                        outcome == SelfGateResult.ALREADY_UNLOCKED
                                                    ) {
                                                        mainViewModel.markSessionAuthenticated()
                                                    }
                                                }
                                            }
                                        ) {
                                            Text("Unlock VaultGuard")
                                        }
                                    }
                                } else {
                                    VaultLoadingIndicator()
                                }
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

    override fun onStart() {
        super.onStart()
        startEpoch.intValue += 1
    }

    override fun onResume() {
        super.onResume()
        settingsViewModel.refreshPermissions()
    }
}
