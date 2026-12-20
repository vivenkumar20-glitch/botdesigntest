package com.vaultguard.applocker.ui.main.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.ui.components.ConnectedToggleGroup
import com.vaultguard.applocker.ui.components.PatternLockCanvas
import com.vaultguard.applocker.ui.components.ScramblePinPad

@Composable
fun SetupGateScreen(
    externalError: String?,
    onCompletePin: (String) -> Unit,
    onCompletePattern: (List<Int>) -> Unit,
    onClearError: () -> Unit
) {
    var method by remember { mutableStateOf(AuthMethod.PIN) }
    var targetPinLength by remember { mutableIntStateOf(4) }
    var firstPin by remember { mutableStateOf<String?>(null) }
    var enteredPin by remember { mutableStateOf("") }
    var firstPattern by remember { mutableStateOf<List<Int>?>(null) }
    var localError by remember { mutableStateOf<String?>(null) }
    var errorPulse by remember { mutableIntStateOf(0) }

    val displayedError = localError ?: externalError
    val isConfirming = if (method == AuthMethod.PIN) firstPin != null else firstPattern != null

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(34.dp)
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (isConfirming) "Confirm your credential" else "Protect VaultGuard",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = when {
                        !displayedError.isNullOrBlank() -> displayedError
                        method == AuthMethod.PIN && firstPin == null ->
                            "Create a $targetPinLength-digit PIN. Stored salted & encrypted with hardware Keystore."
                        method == AuthMethod.PIN -> "Re-enter your PIN to confirm."
                        firstPattern == null -> "Draw a pattern connecting at least 4 dots."
                        else -> "Draw the same pattern again to confirm."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (!displayedError.isNullOrBlank()) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center
                )
            }

            ConnectedToggleGroup(
                items = listOf(AuthMethod.PIN, AuthMethod.PATTERN),
                selectedItem = method,
                labelOf = { if (it == AuthMethod.PIN) "PIN" else "Pattern" },
                onSelect = { selected ->
                    method = selected
                    firstPin = null
                    enteredPin = ""
                    firstPattern = null
                    localError = null
                    onClearError()
                },
                modifier = Modifier.widthIn(max = 280.dp)
            )

            if (method == AuthMethod.PIN && firstPin == null) {
                ConnectedToggleGroup(
                    items = listOf(4, 5, 6),
                    selectedItem = targetPinLength,
                    labelOf = { "$it digits" },
                    onSelect = { len ->
                        targetPinLength = len
                        enteredPin = ""
                        localError = null
                    },
                    modifier = Modifier.widthIn(max = 280.dp)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = method,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "setupAuthMode"
                ) { activeMethod ->
                    if (activeMethod == AuthMethod.PIN) {
                        ScramblePinPad(
                            enteredLength = enteredPin.length,
                            targetLength = targetPinLength,
                            scrambleEnabled = false,
                            scrambleSeed = 0,
                            errorPulse = errorPulse,
                            onDigit = { d ->
                                localError = null
                                onClearError()
                                if (enteredPin.length < targetPinLength) {
                                    val next = enteredPin + d.toString()
                                    enteredPin = next
                                    if (next.length == targetPinLength) {
                                        val saved = firstPin
                                        if (saved == null) {
                                            firstPin = next
                                            enteredPin = ""
                                        } else if (saved == next) {
                                            onCompletePin(next)
                                        } else {
                                            localError = "PINs do not match. Try again."
                                            errorPulse++
                                            enteredPin = ""
                                        }
                                    }
                                }
                            },
                            onBackspace = {
                                if (enteredPin.isNotEmpty()) enteredPin = enteredPin.dropLast(1)
                            }
                        )
                    } else {
                        PatternLockCanvas(
                            invisibleLine = false,
                            errorPulse = errorPulse,
                            onPatternComplete = { nodes ->
                                localError = null
                                onClearError()
                                if (nodes.size < 4) {
                                    localError = "Connect at least 4 dots."
                                    errorPulse++
                                    return@PatternLockCanvas
                                }
                                val saved = firstPattern
                                if (saved == null) {
                                    firstPattern = nodes
                                } else if (saved == nodes) {
                                    onCompletePattern(nodes)
                                } else {
                                    localError = "Patterns do not match. Try again."
                                    errorPulse++
                                }
                            }
                        )
                    }
                }
            }

            if (isConfirming) {
                TextButton(
                    onClick = {
                        firstPin = null
                        enteredPin = ""
                        firstPattern = null
                        localError = null
                        onClearError()
                    }
                ) {
                    Text("Start over")
                }
            } else {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
