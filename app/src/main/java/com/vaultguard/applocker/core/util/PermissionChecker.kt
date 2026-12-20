package com.vaultguard.applocker.core.util

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.vaultguard.applocker.domain.model.OemGuidance
import com.vaultguard.applocker.domain.model.PermissionHealthItem
import com.vaultguard.applocker.domain.model.PermissionHealthSnapshot
import com.vaultguard.applocker.domain.model.PermissionKind
import com.vaultguard.applocker.engine.AppMonitorAccessibilityService
import com.vaultguard.applocker.engine.AppMonitorForegroundService

class PermissionChecker(private val context: Context) {

    fun snapshot(): PermissionHealthSnapshot {
        val accessibilityEnabled = isAccessibilityEnabled()
        val usageAccessGranted = isUsageAccessGranted()
        val overlayGranted = isOverlayGranted()
        val batteryIgnored = isBatteryOptimizationIgnored()
        val notificationsGranted = isNotificationsGranted()
        val cameraGranted = isCameraGranted()
        val sideloaded = isSideloadedInstall()

        val items = listOf(
            PermissionHealthItem(
                kind = PermissionKind.ACCESSIBILITY,
                title = "Accessibility Service",
                description = "Primary zero-lag foreground app detector (window content reading disabled).",
                isGranted = accessibilityEnabled,
                isCritical = true,
                actionLabel = if (accessibilityEnabled) "Manage" else "Enable"
            ),
            PermissionHealthItem(
                kind = PermissionKind.USAGE_ACCESS,
                title = "Usage Access",
                description = "Powers the resilient fallback detection engine when Accessibility pauses.",
                isGranted = usageAccessGranted,
                isCritical = true,
                actionLabel = if (usageAccessGranted) "Manage" else "Grant"
            ),
            PermissionHealthItem(
                kind = PermissionKind.OVERLAY,
                title = "Display Over Other Apps",
                description = "Enables an instant FLAG_SECURE privacy shield during app transitions.",
                isGranted = overlayGranted,
                isCritical = false,
                actionLabel = if (overlayGranted) "Manage" else "Allow"
            ),
            PermissionHealthItem(
                kind = PermissionKind.BATTERY_OPTIMIZATION,
                title = "Unrestricted Battery",
                description = "Prevents Doze and OEM battery managers from stopping protection.",
                isGranted = batteryIgnored,
                isCritical = true,
                actionLabel = if (batteryIgnored) "Active" else "Exempt"
            ),
            PermissionHealthItem(
                kind = PermissionKind.NOTIFICATIONS,
                title = "Notifications",
                description = "Shows persistent monitor status and alerts on failed unlock attempts.",
                isGranted = notificationsGranted,
                isCritical = false,
                actionLabel = if (notificationsGranted) "Active" else "Allow"
            ),
            PermissionHealthItem(
                kind = PermissionKind.CAMERA,
                title = "Camera (Intruder Selfie)",
                description = "Optional front-camera capture after consecutive failed unlock attempts.",
                isGranted = cameraGranted,
                isCritical = false,
                actionLabel = if (cameraGranted) "Granted" else "Allow"
            )
        )

        val needsRestrictedGuide =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sideloaded && !accessibilityEnabled

        return PermissionHealthSnapshot(
            items = items,
            isSideloadedInstall = sideloaded,
            needsRestrictedSettingsGuide = needsRestrictedGuide,
            accessibilityConnectedLive = AppMonitorAccessibilityService.isConnected.value,
            fallbackServiceRunning = AppMonitorForegroundService.isRunning.value,
            oemGuidance = buildOemGuidance()
        )
    }

    fun isAccessibilityEnabled(): Boolean {
        val expectedComponent = ComponentName(context, AppMonitorAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: ""
        val inSecureSettings = enabledServices
            .split(':')
            .any { ComponentName.unflattenFromString(it) == expectedComponent }
        if (inSecureSettings) return true

        return try {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                ?: return false
            am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { it.resolveInfo.serviceInfo.packageName == context.packageName }
        } catch (_: Exception) {
            false
        }
    }

    fun isUsageAccessGranted(): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
                ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    fun isOverlayGranted(): Boolean = Settings.canDrawOverlays(context)

    fun isBatteryOptimizationIgnored(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isNotificationsGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun isCameraGranted(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isSideloadedInstall(): Boolean {
        return try {
            val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(context.packageName)
            }
            installer != PLAY_STORE_PACKAGE
        } catch (_: Exception) {
            true
        }
    }

    fun accessibilitySettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun usageAccessSettingsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun overlaySettingsIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun appDetailsSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun batteryOptimizationIntent(): Intent {
        return Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun batterySettingsFallbackIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun notificationSettingsIntent(): Intent {
        return Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun buildOemGuidance(): OemGuidance {
        val mfr = Build.MANUFACTURER.orEmpty().lowercase()
        return when {
            mfr.contains("xiaomi") || mfr.contains("redmi") || mfr.contains("poco") -> OemGuidance(
                manufacturer = Build.MANUFACTURER,
                title = "MIUI / HyperOS Persistence",
                steps = listOf(
                    "Enable Autostart for VaultGuard in Security → Permissions → Autostart.",
                    "Set Battery Saver to \"No restrictions\".",
                    "Open Recents, long-press VaultGuard, and tap the padlock icon to keep it pinned."
                )
            )
            mfr.contains("samsung") -> OemGuidance(
                manufacturer = Build.MANUFACTURER,
                title = "Samsung OneUI Persistence",
                steps = listOf(
                    "Set Battery usage to \"Unrestricted\" in App Info → Battery.",
                    "Add VaultGuard to \"Never sleeping apps\" under Device Care → Battery → Background usage limits.",
                    "Disable \"Remove permissions if app is unused\"."
                )
            )
            mfr.contains("oppo") || mfr.contains("realme") || mfr.contains("oneplus") -> OemGuidance(
                manufacturer = Build.MANUFACTURER,
                title = "ColorOS / OxygenOS Persistence",
                steps = listOf(
                    "Enable \"Allow background activity\" and \"Allow auto-launch\" in App Info → Battery usage.",
                    "Disable Sleep Standby Optimization for VaultGuard.",
                    "Lock VaultGuard in Recents view."
                )
            )
            mfr.contains("vivo") || mfr.contains("iqoo") -> OemGuidance(
                manufacturer = Build.MANUFACTURER,
                title = "FuntouchOS / OriginOS Persistence",
                steps = listOf(
                    "Enable High background power consumption in Settings → Battery.",
                    "Enable Autostart in iManager → App Manager.",
                    "Pin VaultGuard in the Recents switcher."
                )
            )
            else -> OemGuidance(
                manufacturer = Build.MANUFACTURER.ifBlank { "Android" },
                title = "Background Resilience Tips",
                steps = listOf(
                    "Keep Unrestricted Battery enabled for VaultGuard.",
                    "Avoid force-stopping VaultGuard from App Info.",
                    "Keep both Accessibility Service and Usage Access enabled for hybrid fallback."
                )
            )
        }
    }

    companion object {
        private const val PLAY_STORE_PACKAGE = "com.android.vending"
    }
}
