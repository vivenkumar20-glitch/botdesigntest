package com.vaultguard.applocker.ui.main

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.vaultguard.applocker.VaultGuardApp
import com.vaultguard.applocker.engine.AppMonitorForegroundService
import com.vaultguard.applocker.ui.components.VaultLoadingIndicator
import com.vaultguard.applocker.ui.lock.LockScreen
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

    private val mainViewModel: MainViewModel by viewModels {
        val c = app.container
        MainViewModel.Factory(
            selfPackageName = packageName,
            settingsRepository = c.settingsRepository,
            authRepository = c.authRepository,
            verifyCredentialUseCase = c.verifyCredentialUseCase,
            appIconCache = c.appIconCache
        )
    }

    private val appsViewModel: AppsViewModel by viewModels {
        val c = app.container
        AppsViewModel.Factory(
            appLockRepository = c.appLockRepository,
            settingsRepository = c.settingsRepository,
            iconCache = c.appIconCache,
            coordinator = c.engineCoordinator
        )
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

    private var biometricPromptInFlight = false
    private var activeBiometricPrompt: BiometricPrompt? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        app.container.engineCoordinator.startIfNeeded()
        AppMonitorForegroundService.startSafely(this)

        observeScreenOffEvents()
        observeGateIntruderCaptures()

        setContent {
            val state by mainViewModel.uiState.collectAsStateWithLifecycle()
            val canUseBio = canAuthenticateStrongBiometric()

            LaunchedEffect(state.gateState) {
                val isLocked = state.gateState == MainGateState.Locked
                applyWindowSecurity(locked = isLocked)
                if (!isLocked) {
                    cancelActiveBiometric()
                }
            }

            LaunchedEffect(
                state.gateState,
                state.lockUiState.sessionId,
                state.lockUiState.lockoutRemainingSeconds
            ) {
                if (state.gateState == MainGateState.Locked &&
                    state.lockUiState.biometricEnabled &&
                    state.lockUiState.lockoutRemainingSeconds == 0 &&
                    canUseBio &&
                    mainViewModel.consumeBiometricAutoTrigger()
                ) {
                    launchBiometricPrompt()
                }
            }

            when (state.gateState) {
                MainGateState.Loading -> {
                    VaultGuardTheme(themeMode = state.themeMode) {
                        Surface(modifier = Modifier.fillMaxSize()) {
                            Box(contentAlignment = Alignment.Center) {
                                VaultLoadingIndicator()
                            }
                        }
                    }
                }
                MainGateState.SetupRequired -> {
                    VaultGuardTheme(themeMode = state.themeMode) {
                        SetupGateScreen(
                            externalError = state.setupError,
                            onCompletePin = mainViewModel::completePinSetup,
                            onCompletePattern = mainViewModel::completePatternSetup,
                            onClearError = mainViewModel::clearSetupError
                        )
                    }
                }
                MainGateState.Locked -> {
                    VaultGuardTheme(forceDark = true) {
                        LockScreen(
                            state = state.lockUiState,
                            iconCache = mainViewModel.iconCache,
                            canUseBiometric = canUseBio,
                            onDigit = mainViewModel::onGateDigit,
                            onBackspace = mainViewModel::onGateBackspace,
                            onPatternComplete = mainViewModel::onGatePatternComplete,
                            onBiometricRequest = ::launchBiometricPrompt,
                            onSwitchAuthMethod = mainViewModel::onGateSwitchAuthMethod,
                            onRevealFromFakeCrash = {},
                            onCloseToHome = { moveTaskToBack(true) }
                        )
                    }
                }
                MainGateState.Ready -> {
                    VaultGuardTheme(themeMode = state.themeMode) {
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
        mainViewModel.refreshCredentialFlags()
    }

    override fun onStop() {
        if (!isChangingConfigurations && !biometricPromptInFlight) {
            mainViewModel.lockSession()
        }
        super.onStop()
    }

    override fun onDestroy() {
        cancelActiveBiometric()
        super.onDestroy()
    }

    private fun observeScreenOffEvents() {
        lifecycleScope.launch {
            app.container.engineCoordinator.screenOffEvents.collect {
                mainViewModel.lockSession()
            }
        }
    }

    private fun observeGateIntruderCaptures() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                mainViewModel.intruderCaptureRequests.collect { request ->
                    val photoPath = app.container.selfieCaptureManager.captureEncryptedSelfie(
                        lifecycleOwner = this@MainActivity
                    )
                    app.container.engineCoordinator.recordIntruderAndAlert(
                        packageName = packageName,
                        failedAttempts = request.failedAttemptCount,
                        authMethod = request.authMethod,
                        encryptedPhotoPath = photoPath
                    )
                }
            }
        }
    }

    private fun applyWindowSecurity(locked: Boolean) {
        if (locked) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(!locked)
        }
    }

    private fun canAuthenticateStrongBiometric(): Boolean {
        val manager = BiometricManager.from(this)
        return manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun launchBiometricPrompt() {
        if (biometricPromptInFlight || isFinishing || isDestroyed) return
        if (!canAuthenticateStrongBiometric()) return

        val cipher = app.container.cryptoManager.createBiometricEncryptCipher()
        if (cipher == null) {
            mainViewModel.onGateBiometricNotice("Biometrics changed. Enter PIN/Pattern once to re-enable.")
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    biometricPromptInFlight = false
                    mainViewModel.onGateBiometricAuthenticated()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    biometricPromptInFlight = false
                    if (errorCode == BiometricPrompt.ERROR_LOCKOUT ||
                        errorCode == BiometricPrompt.ERROR_LOCKOUT_PERMANENT
                    ) {
                        mainViewModel.onGateBiometricNotice("Biometric locked. Use PIN or Pattern.")
                    }
                }

                override fun onAuthenticationFailed() {
                    // Handled by system biometric UI; credential fallback remains available.
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock VaultGuard")
            .setSubtitle("Verify your identity to continue")
            .setNegativeButtonText("Use PIN / Pattern")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setConfirmationRequired(false)
            .build()

        activeBiometricPrompt = prompt
        biometricPromptInFlight = true
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    private fun cancelActiveBiometric() {
        activeBiometricPrompt?.cancelAuthentication()
        activeBiometricPrompt = null
        biometricPromptInFlight = false
    }
}
