package com.vaultguard.applocker.ui.lock

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.vaultguard.applocker.VaultGuardApp
import com.vaultguard.applocker.ui.theme.VaultGuardTheme
import kotlinx.coroutines.launch

/**
 * Hardened full-screen lock host Activity.
 * - FLAG_SECURE applied before setContent() (blanks Recents & blocks screenshots/recording).
 * - setRecentsScreenshotEnabled(false) on Android 13+.
 * - Authoritative state comes strictly from LockStateMachine (never trusts Intent extras to unlock).
 * - Predictive back routes safely to the Home launcher.
 */
class LockActivity : FragmentActivity() {

    private val app: VaultGuardApp
        get() = application as VaultGuardApp

    private val viewModel: LockViewModel by viewModels {
        val c = app.container
        LockViewModel.Factory(
            coordinator = c.engineCoordinator,
            appLockRepository = c.appLockRepository,
            authRepository = c.authRepository,
            settingsRepository = c.settingsRepository,
            verifyCredentialUseCase = c.verifyCredentialUseCase,
            iconCache = c.appIconCache
        )
    }

    private var biometricPromptInFlight = false
    private var activeBiometricPrompt: BiometricPrompt? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // Apply FLAG_SECURE before inflating window content so frame 0 cannot leak.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        super.onCreate(savedInstanceState)

        // Belt-and-suspenders: LockActivity must never lock VaultGuard itself.
        if (intent.getStringExtra(EXTRA_TARGET_PACKAGE) == packageName) {
            finishWithoutAnimation()
            return
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    viewModel.onNavigateHome()
                    finishWithoutAnimation()
                }
            }
        )

        observeIntruderCaptureRequests()

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val canUseBio = canAuthenticateStrongBiometric()

            LaunchedEffect(state.isUnlocked) {
                if (state.isUnlocked) {
                    finishWithoutAnimation()
                }
            }

            LaunchedEffect(state.sessionId, state.showFakeCrash, state.lockoutRemainingSeconds) {
                if (state.sessionId > 0L &&
                    !state.showFakeCrash &&
                    state.biometricEnabled &&
                    state.lockoutRemainingSeconds == 0 &&
                    canUseBio &&
                    viewModel.consumeBiometricAutoTrigger()
                ) {
                    launchBiometricPrompt(state.targetAppLabel)
                }
            }

            VaultGuardTheme(forceDark = true) {
                LockScreen(
                    state = state,
                    iconCache = viewModel.iconCache,
                    canUseBiometric = canUseBio,
                    onDigit = viewModel::onDigitEntered,
                    onBackspace = viewModel::onBackspace,
                    onPatternComplete = viewModel::onPatternCompleted,
                    onBiometricRequest = { launchBiometricPrompt(state.targetAppLabel) },
                    onSwitchAuthMethod = viewModel::onSwitchAuthMethod,
                    onRevealFromFakeCrash = viewModel::onRevealFromFakeCrash,
                    onCloseToHome = {
                        viewModel.onNavigateHome()
                        finishWithoutAnimation()
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Dismiss the transient overlay shield as soon as LockActivity is foregrounded.
        app.container.lockOverlayController.hideShield()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getStringExtra(EXTRA_TARGET_PACKAGE) == packageName) {
            finishWithoutAnimation()
            return
        }
    }

    override fun onDestroy() {
        activeBiometricPrompt?.cancelAuthentication()
        activeBiometricPrompt = null
        biometricPromptInFlight = false
        super.onDestroy()
    }

    private fun observeIntruderCaptureRequests() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.container.engineCoordinator.captureRequests.collect { request ->
                    val photoPath = app.container.selfieCaptureManager.captureEncryptedSelfie(
                        lifecycleOwner = this@LockActivity
                    )
                    app.container.engineCoordinator.recordIntruderAndAlert(
                        packageName = request.targetPackage,
                        failedAttempts = request.failedAttemptCount,
                        authMethod = request.authMethod,
                        encryptedPhotoPath = photoPath
                    )
                }
            }
        }
    }

    private fun canAuthenticateStrongBiometric(): Boolean {
        val manager = BiometricManager.from(this)
        return manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun launchBiometricPrompt(appLabel: String) {
        if (biometricPromptInFlight || isFinishing || isDestroyed) return
        if (!canAuthenticateStrongBiometric()) return

        val cipher = app.container.cryptoManager.createBiometricEncryptCipher()
        if (cipher == null) {
            // Key invalidated by new biometric enrollment — require PIN/Pattern once to rotate.
            viewModel.onBiometricNotice("Biometrics changed. Enter PIN/Pattern once to re-enable.")
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    biometricPromptInFlight = false
                    viewModel.onBiometricAuthenticated()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    biometricPromptInFlight = false
                    if (errorCode == BiometricPrompt.ERROR_LOCKOUT ||
                        errorCode == BiometricPrompt.ERROR_LOCKOUT_PERMANENT
                    ) {
                        viewModel.onBiometricNotice("Biometric locked. Use PIN or Pattern.")
                    }
                }

                override fun onAuthenticationFailed() {
                    // Handled by system prompt UI; credential fallback remains available.
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock $appLabel")
            .setSubtitle("Verify your identity to continue")
            .setNegativeButtonText("Use PIN / Pattern")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setConfirmationRequired(false)
            .build()

        activeBiometricPrompt = prompt
        biometricPromptInFlight = true
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    private fun finishWithoutAnimation() {
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val EXTRA_TARGET_PACKAGE = "extra_target_package"
        const val EXTRA_SESSION_ID = "extra_session_id"
    }
}
