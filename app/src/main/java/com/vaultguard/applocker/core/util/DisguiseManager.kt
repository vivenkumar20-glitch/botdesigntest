package com.vaultguard.applocker.core.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.vaultguard.applocker.domain.model.DisguiseMode

class DisguiseManager(private val context: Context) {

    fun applyDisguise(target: DisguiseMode) {
        val pm = context.packageManager
        DisguiseMode.entries.forEach { mode ->
            val component = ComponentName(context.packageName, mode.aliasClassName)
            val newState = if (mode == target) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            if (pm.getComponentEnabledSetting(component) != newState) {
                pm.setComponentEnabledSetting(
                    component,
                    newState,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }
}
