package com.vaultguard.applocker.domain.model

enum class PermissionKind {
    ACCESSIBILITY,
    USAGE_ACCESS,
    OVERLAY,
    BATTERY_OPTIMIZATION,
    NOTIFICATIONS,
    CAMERA
}

data class PermissionHealthItem(
    val kind: PermissionKind,
    val title: String,
    val description: String,
    val isGranted: Boolean,
    val isCritical: Boolean,
    val actionLabel: String
)

data class OemGuidance(
    val manufacturer: String,
    val title: String,
    val steps: List<String>
)

data class PermissionHealthSnapshot(
    val items: List<PermissionHealthItem>,
    val isSideloadedInstall: Boolean,
    val needsRestrictedSettingsGuide: Boolean,
    val accessibilityConnectedLive: Boolean,
    val fallbackServiceRunning: Boolean,
    val oemGuidance: OemGuidance
) {
    val allCriticalGranted: Boolean
        get() = items.filter { it.isCritical }.all { it.isGranted }
}
