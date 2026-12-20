package com.vaultguard.applocker.engine

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.vaultguard.applocker.R
import com.vaultguard.applocker.VaultGuardApp
import com.vaultguard.applocker.core.util.NotificationChannels
import com.vaultguard.applocker.domain.model.DetectionSource
import com.vaultguard.applocker.ui.main.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Resilient UsageStatsManager fallback monitor running inside a specialUse Foreground Service.
 * Suspends polling during screen-off and relaxes cadence when AccessibilityService is healthy.
 */
class AppMonitorForegroundService : LifecycleService() {

    private var pollJob: Job? = null
    private var lastQueryEndWallMs: Long = 0L
    private var lastDetectedPackage: String? = null
    private var isScreenInteractive: Boolean = true
    private var screenReceiverRegistered: Boolean = false
    private var packageReceiverRegistered: Boolean = false
    private val packageChangeReceiver = PackageChangeReceiver()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val app = application as? VaultGuardApp ?: return
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    app.container.engineCoordinator.onScreenStateChanged(isScreenOn = false)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    app.container.engineCoordinator.onScreenStateChanged(isScreenOn = true)
                    // Force immediate check when returning to an unlocked screen.
                    lastDetectedPackage = null
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        _isRunning.value = true
        NotificationChannels.ensureCreated(this)

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenInteractive = pm?.isInteractive ?: true
        lastQueryEndWallMs = System.currentTimeMillis() - INITIAL_LOOKBACK_MS

        registerScreenReceiver()
        registerPackageReceiver()
        promoteToForeground()

        val app = application as? VaultGuardApp
        app?.container?.engineCoordinator?.startIfNeeded()
        startMonitoringLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_PAUSE_PROTECTION -> handleProtectionAction(enabled = false)
            ACTION_RESUME_PROTECTION -> handleProtectionAction(enabled = true)
        }
        promoteToForeground()
        if (pollJob?.isActive != true) {
            startMonitoringLoop()
        }
        return Service.START_STICKY
    }

    private fun handleProtectionAction(enabled: Boolean) {
        val app = application as? VaultGuardApp ?: return
        app.container.engineCoordinator.setProtectionEnabledImmediately(enabled)
        lifecycleScope.launch(Dispatchers.IO) {
            app.container.settingsRepository.setProtectionEnabled(enabled)
            if (enabled) {
                app.container.settingsRepository.setQuickPause(
                    durationMs = null,
                    nowEpochMs = System.currentTimeMillis(),
                    nowElapsedMs = android.os.SystemClock.elapsedRealtime()
                )
            }
            updateMonitorNotification()
        }
        updateMonitorNotification()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        startSafely(applicationContext)
    }

    override fun onDestroy() {
        pollJob?.cancel()
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            screenReceiverRegistered = false
        }
        if (packageReceiverRegistered) {
            runCatching { unregisterReceiver(packageChangeReceiver) }
            packageReceiverRegistered = false
        }
        _isRunning.value = false
        super.onDestroy()
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        screenReceiverRegistered = true
    }

    private fun registerPackageReceiver() {
        if (packageReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            this,
            packageChangeReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        packageReceiverRegistered = true
    }

    private fun promoteToForeground() {
        val notification = buildMonitorNotification()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(
                this,
                NotificationChannels.MONITOR_NOTIFICATION_ID,
                notification,
                fgsType
            )
        } catch (_: Exception) {
            postResumeNotification(this)
        }
    }

    private fun startMonitoringLoop() {
        pollJob?.cancel()
        pollJob = lifecycleScope.launch(Dispatchers.Default) {
            var lastAccessibilityHealthy = false
            var lastPausedState = false
            var lastProtectionEnabled = true
            while (isActive) {
                val app = application as? VaultGuardApp ?: break
                val coordinator = app.container.engineCoordinator
                val accessibilityHealthy = AppMonitorAccessibilityService.isConnected.value
                val protectionEnabled = coordinator.isProtectionEnabled()
                val paused = coordinator.isCurrentlyPaused()

                if (accessibilityHealthy != lastAccessibilityHealthy ||
                    paused != lastPausedState ||
                    protectionEnabled != lastProtectionEnabled
                ) {
                    lastAccessibilityHealthy = accessibilityHealthy
                    lastPausedState = paused
                    lastProtectionEnabled = protectionEnabled
                    updateMonitorNotification()
                }

                if (!isScreenInteractive) {
                    delay(SCREEN_OFF_IDLE_MS)
                    continue
                }

                if (!accessibilityHealthy &&
                    protectionEnabled &&
                    !paused &&
                    app.container.permissionChecker.isUsageAccessGranted()
                ) {
                    pollLatestForegroundPackage()?.let { pkg ->
                        if (pkg != packageName && pkg != lastDetectedPackage) {
                            lastDetectedPackage = pkg
                            coordinator.onForegroundAppDetected(pkg, DetectionSource.USAGE_STATS)
                        }
                    }
                    delay(FALLBACK_POLL_INTERVAL_MS)
                } else {
                    delay(WATCHDOG_INTERVAL_MS)
                }
            }
        }
    }

    private fun pollLatestForegroundPackage(): String? {
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
            val now = System.currentTimeMillis()
            val begin = (lastQueryEndWallMs - QUERY_OVERLAP_MS).coerceAtLeast(now - MAX_LOOKBACK_MS)
            val events = usm.queryEvents(begin, now) ?: return null
            val event = UsageEvents.Event()
            var latestPkg: String? = null
            var latestTs = 0L

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isForeground = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                } else {
                    @Suppress("DEPRECATION")
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                }
                if (isForeground && event.timeStamp >= latestTs && !event.packageName.isNullOrBlank()) {
                    latestTs = event.timeStamp
                    latestPkg = event.packageName
                }
            }
            lastQueryEndWallMs = now
            // Unconditional hard exclusion: never dispatch VaultGuard's own package.
            if (latestPkg == packageName) {
                lastDetectedPackage = packageName
                return null
            }
            latestPkg
        } catch (_: Exception) {
            null
        }
    }

    private fun buildMonitorNotification(): Notification {
        val app = application as? VaultGuardApp
        val protectionEnabled = app?.container?.engineCoordinator?.isProtectionEnabled() ?: true
        val paused = app?.container?.engineCoordinator?.isCurrentlyPaused() == true
        val suspended = !protectionEnabled || paused
        val accessibilityLive = AppMonitorAccessibilityService.isConnected.value
        val titleRes = if (suspended) {
            R.string.notif_monitor_title_paused
        } else {
            R.string.notif_monitor_title
        }
        val textRes = when {
            suspended -> R.string.notif_monitor_text_paused
            accessibilityLive -> R.string.notif_monitor_text_accessibility
            else -> R.string.notif_monitor_text_fallback
        }

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntentCompat.getActivity(
            this,
            NotificationChannels.MONITOR_NOTIFICATION_ID,
            intent,
            0,
            false
        )

        val actionIntent = Intent(this, AppMonitorForegroundService::class.java).apply {
            action = if (suspended) ACTION_RESUME_PROTECTION else ACTION_PAUSE_PROTECTION
        }
        val actionPi = PendingIntentCompat.getService(
            this,
            if (suspended) REQUEST_CODE_RESUME else REQUEST_CODE_PAUSE,
            actionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT,
            false
        )
        val actionLabel = getString(
            if (suspended) R.string.notif_action_resume else R.string.notif_action_pause
        )

        return NotificationCompat.Builder(this, NotificationChannels.MONITOR_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(getString(titleRes))
            .setContentText(getString(textRes))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentIntent(pi)
            .addAction(R.drawable.ic_stat_shield, actionLabel, actionPi)
            .build()
    }

    private fun updateMonitorNotification() {
        runCatching {
            NotificationManagerCompat.from(this)
                .notify(NotificationChannels.MONITOR_NOTIFICATION_ID, buildMonitorNotification())
        }
    }

    companion object {
        const val ACTION_PAUSE_PROTECTION = "com.vaultguard.applocker.action.PAUSE_PROTECTION"
        const val ACTION_RESUME_PROTECTION = "com.vaultguard.applocker.action.RESUME_PROTECTION"
        private const val REQUEST_CODE_PAUSE = 2001
        private const val REQUEST_CODE_RESUME = 2002

        private const val FALLBACK_POLL_INTERVAL_MS = 250L
        private const val WATCHDOG_INTERVAL_MS = 2_500L
        private const val SCREEN_OFF_IDLE_MS = 1_500L
        private const val INITIAL_LOOKBACK_MS = 5_000L
        private const val QUERY_OVERLAP_MS = 1_000L
        private const val MAX_LOOKBACK_MS = 10_000L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun startSafely(context: Context) {
            val intent = Intent(context, AppMonitorForegroundService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                ) {
                    postResumeNotification(context)
                }
            }
        }

        private fun postResumeNotification(context: Context) {
            NotificationChannels.ensureCreated(context)
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntentCompat.getActivity(
                context,
                NotificationChannels.RESUME_NOTIFICATION_ID,
                intent,
                0,
                false
            )
            val notif = NotificationCompat.Builder(context, NotificationChannels.SECURITY_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_shield)
                .setContentTitle(context.getString(R.string.notif_resume_title))
                .setContentText(context.getString(R.string.notif_resume_text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            runCatching {
                NotificationManagerCompat.from(context)
                    .notify(NotificationChannels.RESUME_NOTIFICATION_ID, notif)
            }
        }
    }
}
