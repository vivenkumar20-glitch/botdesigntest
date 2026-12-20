package com.vaultguard.applocker

import android.app.Application
import android.os.UserManager
import com.vaultguard.applocker.core.util.NotificationChannels
import com.vaultguard.applocker.di.AppContainer
import com.vaultguard.applocker.engine.AppMonitorForegroundService

class VaultGuardApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationChannels.ensureCreated(this)

        // Direct Boot guard: only start DB/DataStore engine once Credential Encrypted storage is unlocked.
        val userManager = getSystemService(USER_SERVICE) as? UserManager
        if (userManager?.isUserUnlocked != false) {
            container.engineCoordinator.startIfNeeded()
            if (container.permissionChecker.isUsageAccessGranted() ||
                container.permissionChecker.isAccessibilityEnabled()
            ) {
                AppMonitorForegroundService.startSafely(this)
            }
        }
    }
}
