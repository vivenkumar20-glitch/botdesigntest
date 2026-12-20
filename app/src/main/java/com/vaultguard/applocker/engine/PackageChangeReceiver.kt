package com.vaultguard.applocker.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vaultguard.applocker.VaultGuardApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PackageChangeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val packageName = intent.data?.schemeSpecificPart ?: return
        val app = context.applicationContext as? VaultGuardApp ?: return
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        scope.launch {
            try {
                when (action) {
                    Intent.ACTION_PACKAGE_REMOVED -> {
                        val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                        if (!replacing) {
                            app.container.engineCoordinator.onPackageRemoved(packageName)
                        }
                    }
                    Intent.ACTION_PACKAGE_ADDED -> {
                        app.container.engineCoordinator.onPackageAdded()
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
