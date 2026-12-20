package com.vaultguard.applocker.core.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.inputmethod.InputMethodManager

/**
 * Resolves transient/system packages that must never trigger infinite lock loops
 * or prematurely clear an active app unlock lease (SystemUI, IME keyboards, launchers).
 */
class PackageExclusions(private val context: Context) {

    @Volatile
    private var cachedLaunchers: Set<String> = emptySet()

    @Volatile
    private var cachedImes: Set<String> = emptySet()

    @Volatile
    private var lastRefreshMs: Long = 0L

    fun getExcludedTransientPackages(nowElapsedMs: Long): Set<String> {
        if (nowElapsedMs - lastRefreshMs > REFRESH_INTERVAL_MS || cachedLaunchers.isEmpty()) {
            refresh(nowElapsedMs)
        }
        return buildSet {
            addAll(STATIC_SYSTEM_TRANSIENT)
            addAll(cachedImes)
            // Note: Launchers are NOT excluded as transient (so returning Home revokes IMMEDIATE leases),
            // but getExcludedFromLockingPackages() strictly prevents them from ever being locked.
        }
    }

    fun getExcludedFromLockingPackages(nowElapsedMs: Long): Set<String> {
        if (nowElapsedMs - lastRefreshMs > REFRESH_INTERVAL_MS || cachedLaunchers.isEmpty()) {
            refresh(nowElapsedMs)
        }
        return buildSet {
            add(context.packageName)
            addAll(STATIC_SYSTEM_TRANSIENT)
            addAll(cachedImes)
            addAll(cachedLaunchers)
        }
    }

    fun getHomeLaunchers(nowElapsedMs: Long): Set<String> {
        if (nowElapsedMs - lastRefreshMs > REFRESH_INTERVAL_MS || cachedLaunchers.isEmpty()) {
            refresh(nowElapsedMs)
        }
        return cachedLaunchers
    }

    fun isUnselectableSystemCore(packageName: String): Boolean {
        return packageName == context.packageName ||
            packageName in STATIC_SYSTEM_TRANSIENT ||
            packageName in cachedImes ||
            packageName in cachedLaunchers ||
            packageName in PACKAGE_INSTALLER_PACKAGES ||
            packageName in SYSTEM_SETTINGS_PACKAGES
    }

    fun refresh(nowElapsedMs: Long) {
        cachedLaunchers = queryLauncherPackages()
        cachedImes = queryEnabledImePackages()
        lastRefreshMs = nowElapsedMs
    }

    private fun queryLauncherPackages(): Set<String> {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val pm = context.packageManager
            val resolves = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            resolves.mapNotNull { it.activityInfo?.packageName }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun queryEnabledImePackages(): Set<String> {
        return try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                ?: return emptySet()
            imm.enabledInputMethodList.mapNotNull { it.packageName }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    companion object {
        private const val REFRESH_INTERVAL_MS = 30_000L

        val SYSTEM_SETTINGS_PACKAGES: Set<String> = setOf(
            "com.android.settings"
        )

        val PACKAGE_INSTALLER_PACKAGES: Set<String> = setOf(
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller",
            "com.oplus.packageinstaller",
            "com.coloros.packageinstaller",
            "com.vivo.packageinstaller",
            "com.huawei.packageinstaller"
        )

        val PROTECTED_SETTINGS_PACKAGES: Set<String> = SYSTEM_SETTINGS_PACKAGES + PACKAGE_INSTALLER_PACKAGES

        private val STATIC_SYSTEM_TRANSIENT: Set<String> = setOf(
            "com.android.systemui",
            "com.android.server.telecom",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.biometric",
            "com.samsung.android.biometrics.app.setting",
            "com.android.intentresolver",
            "android",
            "com.google.android.gms.ui"
        )
    }
}
