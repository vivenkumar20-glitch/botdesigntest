package com.vaultguard.applocker.ui.main.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vaultguard.applocker.core.util.PermissionChecker
import com.vaultguard.applocker.domain.model.DisguiseMode
import com.vaultguard.applocker.domain.model.PermissionHealthItem
import com.vaultguard.applocker.domain.model.PermissionKind
import com.vaultguard.applocker.domain.model.ThemeMode
import com.vaultguard.applocker.ui.components.ConnectedToggleGroup
import com.vaultguard.applocker.ui.components.SectionCard
import com.vaultguard.applocker.ui.components.VaultWavyProgress
import com.vaultguard.applocker.ui.main.viewmodel.SettingsUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    permissionChecker: PermissionChecker,
    onRefreshPermissions: () -> Unit,
    onGrantTempSettingsWindow: () -> Unit,
    onThemeChanged: (ThemeMode) -> Unit,
    onDisguiseChanged: (DisguiseMode) -> Unit,
    onOpenRestrictedSettingsGuide: () -> Unit,
    onExportBackupJson: suspend (CharArray) -> Result<String>,
    onImportBackupJson: (CharArray, String) -> Unit,
    onClearMessage: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    var pendingImportJson by remember { mutableStateOf<String?>(null) }
    var showExportPassphraseDialog by remember { mutableStateOf(false) }
    var showImportPassphraseDialog by remember { mutableStateOf(false) }

    // Re-evaluate live permission health whenever user returns from system Settings.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onClearMessage()
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    val createBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val payload = pendingExportJson
        pendingExportJson = null
        if (uri != null && payload != null) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(payload.toByteArray(Charsets.UTF_8))
                    }
                }
            }
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val content = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (!content.isNullOrBlank()) {
                    pendingImportJson = content
                    showImportPassphraseDialog = true
                }
            }
        }
    }

    val health = state.permissionHealth

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.SemiBold) },
                subtitle = { Text("Permission health, theme, disguise & backups") },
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
            // Permission Health Readiness Card
            if (health != null) {
                val grantedCount = health.items.count { it.isGranted }
                val totalCount = health.items.size.coerceAtLeast(1)
                val progress = grantedCount.toFloat() / totalCount.toFloat()

                item {
                    SectionCard(
                        title = "Permission Health Dashboard",
                        subtitle = "$grantedCount of $totalCount permissions active"
                    ) {
                        VaultWavyProgress(progress = { progress })
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            EngineStatusChip(
                                label = "Accessibility",
                                live = health.accessibilityConnectedLive,
                                modifier = Modifier.weight(1f)
                            )
                            EngineStatusChip(
                                label = "Fallback FGS",
                                live = health.fallbackServiceRunning,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(Modifier.height(6.dp))

                        health.items.forEachIndexed { idx, item ->
                            PermissionRow(
                                item = item,
                                onAction = {
                                    when (item.kind) {
                                        PermissionKind.ACCESSIBILITY -> {
                                            onGrantTempSettingsWindow()
                                            if (health.needsRestrictedSettingsGuide) {
                                                onOpenRestrictedSettingsGuide()
                                            } else {
                                                runCatching { context.startActivity(permissionChecker.accessibilitySettingsIntent()) }
                                            }
                                        }
                                        PermissionKind.USAGE_ACCESS -> {
                                            onGrantTempSettingsWindow()
                                            runCatching { context.startActivity(permissionChecker.usageAccessSettingsIntent()) }
                                        }
                                        PermissionKind.OVERLAY -> {
                                            onGrantTempSettingsWindow()
                                            runCatching { context.startActivity(permissionChecker.overlaySettingsIntent()) }
                                        }
                                        PermissionKind.BATTERY_OPTIMIZATION -> {
                                            onGrantTempSettingsWindow()
                                            runCatching {
                                                context.startActivity(permissionChecker.batteryOptimizationIntent())
                                            }.onFailure {
                                                runCatching { context.startActivity(permissionChecker.batterySettingsFallbackIntent()) }
                                            }
                                        }
                                        PermissionKind.NOTIFICATIONS -> {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !item.isGranted) {
                                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            } else {
                                                onGrantTempSettingsWindow()
                                                runCatching { context.startActivity(permissionChecker.notificationSettingsIntent()) }
                                            }
                                        }
                                        PermissionKind.CAMERA -> {
                                            if (!item.isGranted) {
                                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                            } else {
                                                onGrantTempSettingsWindow()
                                                runCatching { context.startActivity(permissionChecker.appDetailsSettingsIntent()) }
                                            }
                                        }
                                    }
                                }
                            )
                            if (idx != health.items.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            }
                        }
                    }
                }

                // Android 15/16 Restricted Settings Banner
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenRestrictedSettingsGuide),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = if (health.needsRestrictedSettingsGuide) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (health.needsRestrictedSettingsGuide) {
                                    Icons.Rounded.Warning
                                } else {
                                    Icons.Rounded.Security
                                },
                                contentDescription = null,
                                tint = if (health.needsRestrictedSettingsGuide) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Android 15/16 Restricted Settings Guide",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (health.needsRestrictedSettingsGuide) {
                                        "Sideloaded APK detected — tap for step-by-step instructions to unlock Accessibility."
                                    } else {
                                        "How to enable restricted permissions on sideloaded installs."
                                    },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                        }
                    }
                }

                // OEM Battery Killer Persistence Tips
                item {
                    SectionCard(
                        title = health.oemGuidance.title,
                        subtitle = "Detected manufacturer: ${health.oemGuidance.manufacturer}"
                    ) {
                        health.oemGuidance.steps.forEachIndexed { idx, step ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BatteryChargingFull,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "${idx + 1}. $step",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }

            // Theme Mode Selector
            item {
                SectionCard(title = "Appearance & Theme") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Material You Dynamic Color + Theme Mode", style = MaterialTheme.typography.bodyMedium)
                    }
                    ConnectedToggleGroup(
                        items = ThemeMode.entries,
                        selectedItem = state.settings.themeMode,
                        labelOf = {
                            when (it) {
                                ThemeMode.SYSTEM -> "Auto"
                                ThemeMode.LIGHT -> "Light"
                                ThemeMode.DARK -> "Dark"
                                ThemeMode.AMOLED -> "AMOLED"
                            }
                        },
                        onSelect = onThemeChanged
                    )
                }
            }

            // Icon Disguise (activity-alias switching)
            item {
                SectionCard(
                    title = "Icon Disguise",
                    subtitle = "Switches the launcher alias and app label dynamically without losing VaultGuard data."
                ) {
                    DisguiseMode.entries.forEach { mode ->
                        val selected = mode == state.settings.disguiseMode
                        val icon = when (mode) {
                            DisguiseMode.DEFAULT -> Icons.Rounded.Shield
                            DisguiseMode.CALCULATOR -> Icons.Rounded.Calculate
                            DisguiseMode.NOTES -> Icons.Rounded.Description
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                                .clickable { onDisguiseChanged(mode) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(icon, contentDescription = null)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // Encrypted JSON Backup & Restore
            item {
                SectionCard(
                    title = "Encrypted JSON Backup & Restore",
                    subtitle = "AES-256-GCM envelope encrypted with your passphrase (PBKDF2-HMAC-SHA256, 150k iterations)."
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { showExportPassphraseDialog = true },
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export")
                        }
                        OutlinedButton(
                            onClick = {
                                openBackupLauncher.launch(arrayOf("application/json", "text/plain"))
                            },
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Restore")
                        }
                    }
                }
            }
        }
    }

    if (showExportPassphraseDialog) {
        PassphraseDialog(
            title = "Encrypt Backup",
            description = "Choose a strong passphrase (at least 8 characters). You will need it to restore.",
            confirmLabel = "Create Backup",
            requireMinLength = true,
            onDismiss = { showExportPassphraseDialog = false },
            onConfirm = { passphrase ->
                showExportPassphraseDialog = false
                scope.launch {
                    val result = onExportBackupJson(passphrase)
                    result.getOrNull()?.let { json ->
                        pendingExportJson = json
                        createBackupLauncher.launch("vaultguard-backup.json")
                    }
                }
            }
        )
    }

    if (showImportPassphraseDialog) {
        PassphraseDialog(
            title = "Decrypt & Restore Backup",
            description = "Enter the passphrase used when creating this encrypted backup.",
            confirmLabel = "Restore",
            requireMinLength = false,
            onDismiss = {
                showImportPassphraseDialog = false
                pendingImportJson = null
            },
            onConfirm = { passphrase ->
                val raw = pendingImportJson
                showImportPassphraseDialog = false
                pendingImportJson = null
                if (!raw.isNullOrBlank()) {
                    onImportBackupJson(passphrase, raw)
                }
            }
        )
    }
}

@Composable
private fun EngineStatusChip(
    label: String,
    live: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (live) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHighest
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = if (live) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = if (live) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = "$label: ${if (live) "Live" else "Idle"}",
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
private fun PermissionRow(
    item: PermissionHealthItem,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (item.isGranted) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = when {
                item.isGranted -> MaterialTheme.colorScheme.primary
                item.isCritical -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.tertiary
            }
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = item.title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = item.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(onClick = onAction) {
            Text(item.actionLabel)
        }
    }
}

@Composable
private fun PassphraseDialog(
    title: String,
    description: String,
    confirmLabel: String,
    requireMinLength: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    val valid = if (requireMinLength) passphrase.length >= 8 else passphrase.isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text = description, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(passphrase.toCharArray()) },
                enabled = valid
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
