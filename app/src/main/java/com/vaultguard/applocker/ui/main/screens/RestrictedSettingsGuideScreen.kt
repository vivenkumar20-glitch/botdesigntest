package com.vaultguard.applocker.ui.main.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vaultguard.applocker.core.util.PermissionChecker
import com.vaultguard.applocker.ui.components.SectionCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestrictedSettingsGuideScreen(
    permissionChecker: PermissionChecker,
    onGrantTempSettingsWindow: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Allow Restricted Settings", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionCard(
                    title = "Why is Accessibility greyed out?",
                    subtitle = "Starting in Android 13 and enforced strictly on Android 15/16 (API 35–36), sideloaded APKs installed outside Google Play have Accessibility access locked behind \"Restricted settings\"."
                ) {
                    Text(
                        text = "VaultGuard uses Accessibility solely for window-change package detection. Screen text reading (canRetrieveWindowContent) is permanently disabled in the manifest.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            item {
                SectionCard(title = "Step-by-Step Unlock Instructions") {
                    val steps = listOf(
                        "1. First, tap \"Open Accessibility Settings\" below and attempt to tap VaultGuard (this tells Android you tried enabling the restricted setting — required on some Android 14–16 builds).",
                        "2. Return here and tap \"Open VaultGuard App Info\".",
                        "3. Tap the 3-dot overflow menu (⋮) in the top-right corner of App Info.",
                        "4. Select \"Allow restricted settings\" and confirm with your device PIN or biometrics.",
                        "5. Go back to Accessibility Settings → Downloaded apps → VaultGuard and switch protection ON."
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        steps.forEach { step ->
                            Text(
                                text = step,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onGrantTempSettingsWindow()
                            runCatching { context.startActivity(permissionChecker.accessibilitySettingsIntent()) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.AccessibilityNew, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Accessibility")
                    }
                    Button(
                        onClick = {
                            onGrantTempSettingsWindow()
                            runCatching { context.startActivity(permissionChecker.appDetailsSettingsIntent()) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("App Info")
                    }
                }
            }
        }
    }
}
