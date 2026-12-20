package com.vaultguard.applocker.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import com.vaultguard.applocker.VaultGuardApp

/**
 * Direct-Boot-aware boot receiver. Defers Credential-Encrypted storage access
 * until UserManager.isUserUnlocked is true (USER_UNLOCKED / BOOT_COMPLETED).
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val relevant = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_USER_UNLOCKED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (!relevant) return

        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
        val isUnlocked = userManager?.isUserUnlocked ?: false
        if (!isUnlocked) {
            // Wait for ACTION_USER_UNLOCKED before reading Room/DataStore.
            return
        }

        val app = context.applicationContext as? VaultGuardApp
        app?.container?.engineCoordinator?.startIfNeeded()
        AppMonitorForegroundService.startSafely(context.applicationContext)
    }
}
