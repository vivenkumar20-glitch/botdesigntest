package com.vaultguard.applocker.ui.lock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vaultguard.applocker.core.util.AppIconCache
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.ui.components.AppIconImage
import com.vaultguard.applocker.ui.components.ConnectedToggleGroup
import com.vaultguard.applocker.ui.components.FakeCrashDialog
import com.vaultguard.applocker.ui.components.PatternLockCanvas
import com.vaultguard.applocker.ui.components.ScramblePinPad

@Composable
fun LockScreen(
    state: LockUiState,
    iconCache: AppIconCache,
    canUseBiometric: Boolean,
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    onPatternComplete: (List<Int>) -> Unit,
    onBiometricRequest: () -> Unit,
    onSwitchAuthMethod: (AuthMethod) -> Unit,
    onRevealFromFakeCrash: () -> Unit,
    onCloseToHome: () -> Unit
) {
    if (state.showFakeCrash) {
        FakeCrashDialog(
            appLabel = state.targetAppLabel,
            onCloseApp = onCloseToHome,
            onRevealUnlock = onRevealFromFakeCrash
        )
        return
    }

    val isLockedOut = state.lockoutRemainingSeconds > 0
    val controlsEnabled = !state.isVerifying && !isLockedOut

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar with Home escape action
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "VaultGuard",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FilledTonalIconButton(onClick = onCloseToHome) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = "Return to Home"
                    )
                }
            }

            // App header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.targetPackage.isNotBlank()) {
                    AppIconImage(
                        packageName = state.targetPackage,
                        iconCache = iconCache,
                        size = 64.dp
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Text(
                    text = state.targetAppLabel,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )

                val helperText = when {
                    isLockedOut -> "Temporarily locked — retry in ${state.lockoutRemainingSeconds}s"
                    !state.statusMessage.isNullOrBlank() -> state.statusMessage
                    state.activeAuthMethod == AuthMethod.PIN ->
                        if (state.scrambleKeypad) "Enter PIN (scrambled keypad)" else "Enter your PIN"
                    else ->
                        if (state.invisiblePatternLine) "Draw your stealth pattern" else "Draw your pattern"
                }

                Text(
                    text = helperText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = when {
                        isLockedOut || state.isErrorStatus -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center
                )
            }

            // Primary Auth Input
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = state.activeAuthMethod,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "lockAuthSwitch"
                ) { method ->
                    when (method) {
                        AuthMethod.PIN -> ScramblePinPad(
                            enteredLength = state.enteredDigits.length,
                            targetLength = state.pinLength,
                            scrambleEnabled = state.scrambleKeypad,
                            scrambleSeed = state.scrambleSeed,
                            errorPulse = state.errorPulse,
                            enabled = controlsEnabled,
                            showBiometricButton = canUseBiometric && state.biometricEnabled,
                            onDigit = onDigit,
                            onBackspace = onBackspace,
                            onBiometricClick = onBiometricRequest
                        )
                        AuthMethod.PATTERN -> Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PatternLockCanvas(
                                invisibleLine = state.invisiblePatternLine,
                                errorPulse = state.errorPulse,
                                enabled = controlsEnabled,
                                onPatternComplete = onPatternComplete
                            )
                            if (canUseBiometric && state.biometricEnabled) {
                                TextButton(
                                    onClick = onBiometricRequest,
                                    enabled = controlsEnabled
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Fingerprint,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Text("Use Biometrics")
                                }
                            }
                        }
                    }
                }
            }

            // Method Switcher when both PIN and Pattern are configured
            if (state.pinConfigured && state.patternConfigured) {
                ConnectedToggleGroup(
                    items = listOf(AuthMethod.PIN, AuthMethod.PATTERN),
                    selectedItem = state.activeAuthMethod,
                    labelOf = { if (it == AuthMethod.PIN) "PIN" else "Pattern" },
                    onSelect = onSwitchAuthMethod,
                    modifier = Modifier.widthIn(max = 260.dp)
                )
            } else {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
