package com.vaultguard.applocker.ui.main.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.Pattern
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.ReLockMode
import com.vaultguard.applocker.ui.components.ConnectedToggleGroup
import com.vaultguard.applocker.ui.components.PatternLockCanvas
import com.vaultguard.applocker.ui.components.SectionCard
import com.vaultguard.applocker.ui.main.viewmodel.SecurityUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SecurityScreen(
    state: SecurityUiState,
    onSetPrimaryAuth: (AuthMethod) -> Unit,
    onUpdatePin: (String) -> Unit,
    onUpdatePattern: (List<Int>) -> Unit,
    onBiometricChanged: (Boolean) -> Unit,
    onScrambleChanged: (Boolean) -> Unit,
    onInvisiblePatternChanged: (Boolean) -> Unit,
    onFakeCrashChanged: (Boolean) -> Unit,
    onIntruderSelfieChanged: (Boolean) -> Unit,
    onIntruderThresholdChanged: (Int) -> Unit,
    onProtectSettingsChanged: (Boolean) -> Unit,
    onProtectUninstallChanged: (Boolean) -> Unit,
    onSelfLockChanged: (Boolean) -> Unit,
    onOverlayShieldChanged: (Boolean) -> Unit,
    onReLockModeChanged: (ReLockMode) -> Unit,
    onGracePeriodChanged: (Int) -> Unit,
    onOpenIntruderGallery: () -> Unit,
    onClearFeedback: () -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    var showPinDialog by remember { mutableStateOf(false) }
    var showPatternDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.feedbackMessage) {
        val msg = state.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onClearFeedback()
    }

    val s = state.settings

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("Security Center", fontWeight = FontWeight.SemiBold) },
                subtitle = { Text("Cryptography, authentication & active defense") },
                scrollBehavior = scrollBehavior
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val report = state.attestation
                SectionCard(
                    title = "Hardware Keystore Attestation",
                    subtitle = report?.details ?: "Inspecting Android Keystore status…"
                ) {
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
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = if (report?.isInsideSecureHardware == true) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.tertiary
                                }
                            )
                            Text(
                                text = report?.securityLevelLabel ?: "Checking",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = if (report?.biometricKeyValid == true) "Bio key valid" else "Re-bind on auth",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                SectionCard(title = "Authentication Methods") {
                    Text("Primary unlock method", style = MaterialTheme.typography.labelLarge)
                    ConnectedToggleGroup(
                        items = listOf(AuthMethod.PIN, AuthMethod.PATTERN),
                        selectedItem = s.primaryAuthMethod,
                        labelOf = { if (it == AuthMethod.PIN) "PIN" else "Pattern" },
                        onSelect = onSetPrimaryAuth
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showPinDialog = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Pin, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.pinConfigured) "Change PIN" else "Set PIN")
                        }
                        OutlinedButton(
                            onClick = { showPatternDialog = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Pattern, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.patternConfigured) "Edit Pattern" else "Set Pattern")
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    SecurityToggleRow(
                        icon = Icons.Rounded.Fingerprint,
                        title = "Biometric Class 3 (Strong)",
                        subtitle = "Auto-prompt hardware-backed CryptoObject verification",
                        checked = s.biometricEnabled,
                        onCheckedChange = onBiometricChanged
                    )
                    SecurityToggleRow(
                        icon = Icons.Rounded.Key,
                        title = "Fisher-Yates Scramble Keypad",
                        subtitle = "Randomizes PIN digits on every lock session",
                        checked = s.scrambleKeypad,
                        onCheckedChange = onScrambleChanged
                    )
                    SecurityToggleRow(
                        icon = Icons.Rounded.VisibilityOff,
                        title = "Stealth Pattern Lines",
                        subtitle = "Hides lines and dot highlights while drawing",
                        checked = s.invisiblePatternLine,
                        onCheckedChange = onInvisiblePatternChanged
                    )
                }
            }

            item {
                SectionCard(title = "Smart Re-Lock Policy") {
                    ConnectedToggleGroup(
                        items = ReLockMode.entries,
                        selectedItem = s.reLockPolicy.mode,
                        labelOf = {
                            when (it) {
                                ReLockMode.IMMEDIATE -> "Immediate"
                                ReLockMode.SCREEN_OFF -> "Screen Off"
                                ReLockMode.GRACE_PERIOD -> "Grace"
                            }
                        },
                        onSelect = onReLockModeChanged
                    )
                    if (s.reLockPolicy.mode == ReLockMode.GRACE_PERIOD) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Grace period: ${s.reLockPolicy.gracePeriodSeconds}s",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Slider(
                            value = s.reLockPolicy.gracePeriodSeconds.toFloat(),
                            onValueChange = { onGracePeriodChanged((it / 5f).roundToInt() * 5) },
                            valueRange = 10f..300f
                        )
                    }
                }
            }

            item {
                SectionCard(title = "Active Defense & Stealth") {
                    SecurityToggleRow(
                        icon = Icons.Rounded.Warning,
                        title = "Fake Crash Mode",
                        subtitle = "Shows \"App keeps stopping\". Long-press \"App info\" to unlock.",
                        checked = s.fakeCrashMode,
                        onCheckedChange = onFakeCrashChanged
                    )
                    SecurityToggleRow(
                        icon = Icons.Rounded.LockClock,
                        title = "Protect System Settings",
                        subtitle = "Off by default. When on, locks Android Settings against tampering.",
                        checked = s.protectSystemSettings,
                        onCheckedChange = onProtectSettingsChanged
                    )
                    SecurityToggleRow(
                        icon = Icons.Rounded.VerifiedUser,
                        title = "Uninstall Protection",
                        subtitle = "Off by default. When on, locks Package Installer to block uninstalls.",
                        checked = s.protectUninstall,
                        onCheckedChange = onProtectUninstallChanged
                    )
                    SecurityToggleRow(
                        icon = Icons.Rounded.VerifiedUser,
                        title = "Lock VaultGuard on Launch",
                        subtitle = "Requires authentication before opening this dashboard",
                        checked = s.lockVaultGuardOnLaunch,
                        onCheckedChange = onSelfLockChanged
                    )
                    SecurityToggleRow(
                        icon = Icons.Rounded.VisibilityOff,
                        title = "FLAG_SECURE Overlay Shield",
                        subtitle = "Instant blank overlay covering transition frames",
                        checked = s.overlayShieldEnabled,
                        onCheckedChange = onOverlayShieldChanged
                    )
                }
            }

            item {
                SectionCard(title = "Intruder Selfie & Audit Logs") {
                    SecurityToggleRow(
                        icon = Icons.Rounded.CameraFront,
                        title = "Silent Intruder Capture",
                        subtitle = "Captures encrypted front photo after ${s.intruderAttemptThreshold} failed tries",
                        checked = s.intruderSelfieEnabled,
                        onCheckedChange = onIntruderSelfieChanged
                    )
                    if (s.intruderSelfieEnabled) {
                        Text(
                            text = "Trigger after failed attempts:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ConnectedToggleGroup(
                            items = listOf(2, 3, 5),
                            selectedItem = s.intruderAttemptThreshold.let { if (it in listOf(2, 3, 5)) it else 3 },
                            labelOf = { "$it tries" },
                            onSelect = onIntruderThresholdChanged
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenIntruderGallery)
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "View Intruder Logs",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "${state.intruderLogCount} encrypted record(s)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                    }
                }
            }
        }
    }

    if (showPinDialog) {
        UpdatePinDialog(
            onDismiss = { showPinDialog = false },
            onSave = { pin ->
                onUpdatePin(pin)
                showPinDialog = false
            }
        )
    }

    if (showPatternDialog) {
        UpdatePatternDialog(
            onDismiss = { showPatternDialog = false },
            onSave = { nodes ->
                onUpdatePattern(nodes)
                showPatternDialog = false
            }
        )
    }
}

@Composable
private fun SecurityToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun UpdatePinDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val valid = pin.length in 4..6 && pin.all { it.isDigit() } && pin == confirm

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set New PIN (4–6 digits)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                    label = { Text("New PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) confirm = it },
                    label = { Text("Confirm PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(pin) }, enabled = valid) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun UpdatePatternDialog(
    onDismiss: () -> Unit,
    onSave: (List<Int>) -> Unit
) {
    var firstPattern by remember { mutableStateOf<List<Int>?>(null) }
    var message by remember { mutableStateOf("Draw your new pattern (min 4 dots)") }
    var errorPulse by remember { mutableIntStateOf(0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (firstPattern == null) "Draw Pattern" else "Confirm Pattern") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = message, style = MaterialTheme.typography.bodyMedium)
                PatternLockCanvas(
                    invisibleLine = false,
                    errorPulse = errorPulse,
                    onPatternComplete = { nodes ->
                        if (nodes.size < 4) {
                            message = "Connect at least 4 dots."
                            errorPulse++
                            return@PatternLockCanvas
                        }
                        val first = firstPattern
                        if (first == null) {
                            firstPattern = nodes
                            message = "Draw the same pattern again."
                        } else if (first == nodes) {
                            onSave(nodes)
                        } else {
                            message = "Patterns didn't match. Draw again."
                            errorPulse++
                        }
                    }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    firstPattern = null
                    message = "Draw your new pattern (min 4 dots)"
                }
            ) { Text("Reset") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
