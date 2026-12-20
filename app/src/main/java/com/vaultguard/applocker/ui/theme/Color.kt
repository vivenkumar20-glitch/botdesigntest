package com.vaultguard.applocker.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.ui.graphics.Color

// Expressive security-grade seed palette (deep cyan-teal primary, slate secondary, amber tertiary)
private val PrimaryLight = Color(0xFF00658B)
private val OnPrimaryLight = Color(0xFFFFFFFF)
private val PrimaryContainerLight = Color(0xFFC5E7FF)
private val OnPrimaryContainerLight = Color(0xFF001E2C)

private val SecondaryLight = Color(0xFF4F616E)
private val OnSecondaryLight = Color(0xFFFFFFFF)
private val SecondaryContainerLight = Color(0xFFD2E5F4)
private val OnSecondaryContainerLight = Color(0xFF0B1E28)

private val TertiaryLight = Color(0xFF8B5000)
private val OnTertiaryLight = Color(0xFFFFFFFF)
private val TertiaryContainerLight = Color(0xFFFFDCBE)
private val OnTertiaryContainerLight = Color(0xFF2C1600)

private val ErrorLight = Color(0xFFBA1A1A)
private val OnErrorLight = Color(0xFFFFFFFF)
private val ErrorContainerLight = Color(0xFFFFDAD6)
private val OnErrorContainerLight = Color(0xFF410002)

private val PrimaryDark = Color(0xFF7FD0FF)
private val OnPrimaryDark = Color(0xFF00344A)
private val PrimaryContainerDark = Color(0xFF004C6A)
private val OnPrimaryContainerDark = Color(0xFFC5E7FF)

private val SecondaryDark = Color(0xFFB6C9D8)
private val OnSecondaryDark = Color(0xFF21323E)
private val SecondaryContainerDark = Color(0xFF384955)
private val OnSecondaryContainerDark = Color(0xFFD2E5F4)

private val TertiaryDark = Color(0xFFFFB870)
private val OnTertiaryDark = Color(0xFF4A2800)
private val TertiaryContainerDark = Color(0xFF693C00)
private val OnTertiaryContainerDark = Color(0xFFFFDCBE)

private val ErrorDark = Color(0xFFFFB4AB)
private val OnErrorDark = Color(0xFF690005)
private val ErrorContainerDark = Color(0xFF93000A)
private val OnErrorContainerDark = Color(0xFFFFDAD6)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
val VaultLightColorScheme = expressiveLightColorScheme().copy(
    primary = PrimaryLight,
    onPrimary = OnPrimaryLight,
    primaryContainer = PrimaryContainerLight,
    onPrimaryContainer = OnPrimaryContainerLight,
    secondary = SecondaryLight,
    onSecondary = OnSecondaryLight,
    secondaryContainer = SecondaryContainerLight,
    onSecondaryContainer = OnSecondaryContainerLight,
    tertiary = TertiaryLight,
    onTertiary = OnTertiaryLight,
    tertiaryContainer = TertiaryContainerLight,
    onTertiaryContainer = OnTertiaryContainerLight,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = Color(0xFFF6F9FC),
    onBackground = Color(0xFF171C20),
    surface = Color(0xFFF6F9FC),
    onSurface = Color(0xFF171C20),
    surfaceVariant = Color(0xFFDCE4EA),
    onSurfaceVariant = Color(0xFF40484E),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F4F8),
    surfaceContainer = Color(0xFFEAEFF4),
    surfaceContainerHigh = Color(0xFFE4E9EE),
    surfaceContainerHighest = Color(0xFFDEE3E8)
)

val VaultDarkColorScheme = darkColorScheme(
    primary = PrimaryDark,
    onPrimary = OnPrimaryDark,
    primaryContainer = PrimaryContainerDark,
    onPrimaryContainer = OnPrimaryContainerDark,
    secondary = SecondaryDark,
    onSecondary = OnSecondaryDark,
    secondaryContainer = SecondaryContainerDark,
    onSecondaryContainer = OnSecondaryContainerDark,
    tertiary = TertiaryDark,
    onTertiary = OnTertiaryDark,
    tertiaryContainer = TertiaryContainerDark,
    onTertiaryContainer = OnTertiaryContainerDark,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF0E141B),
    onBackground = Color(0xFFE0E6EC),
    surface = Color(0xFF0E141B),
    onSurface = Color(0xFFE0E6EC),
    surfaceVariant = Color(0xFF40484F),
    onSurfaceVariant = Color(0xFFC0C8D0),
    surfaceContainerLowest = Color(0xFF090F15),
    surfaceContainerLow = Color(0xFF161C23),
    surfaceContainer = Color(0xFF1A2028),
    surfaceContainerHigh = Color(0xFF252B33),
    surfaceContainerHighest = Color(0xFF30363E)
)

val VaultAmoledColorScheme = VaultDarkColorScheme.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A0E12),
    surfaceContainer = Color(0xFF10151B),
    surfaceContainerHigh = Color(0xFF181E26),
    surfaceContainerHighest = Color(0xFF222933)
)
