package com.vaultguard.applocker.core.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.vaultguard.applocker.R

object NotificationChannels {
    const val MONITOR_CHANNEL_ID = "vaultguard_monitor"
    const val SECURITY_CHANNEL_ID = "vaultguard_security"

    const val MONITOR_NOTIFICATION_ID = 1001
    const val RESUME_NOTIFICATION_ID = 1002
    const val INTRUDER_NOTIFICATION_ID = 1003

    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val monitorChannel = NotificationChannel(
            MONITOR_CHANNEL_ID,
            context.getString(R.string.channel_monitor_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_monitor_desc)
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_SECRET
        }

        val securityChannel = NotificationChannel(
            SECURITY_CHANNEL_ID,
            context.getString(R.string.channel_security_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_security_desc)
            setShowBadge(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        }

        manager.createNotificationChannel(monitorChannel)
        manager.createNotificationChannel(securityChannel)
    }
}
