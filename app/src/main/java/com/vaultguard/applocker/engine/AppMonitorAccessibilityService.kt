package com.vaultguard.applocker.engine

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.vaultguard.applocker.VaultGuardApp
import com.vaultguard.applocker.domain.model.DetectionSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Primary zero-lag foreground app detector using TYPE_WINDOW_STATE_CHANGED only.
 * Minimum privilege: canRetrieveWindowContent=false (never reads screen text/UI trees).
 */
class AppMonitorAccessibilityService : AccessibilityService() {

    private var lastPackage: String? = null
    private var lastEventElapsedMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        _isConnected.value = true
        _lastHeartbeatElapsedMs.value = SystemClock.elapsedRealtime()
        val app = application as? VaultGuardApp ?: return
        app.container.engineCoordinator.startIfNeeded()
        AppMonitorForegroundService.startSafely(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        // Unconditional hard exclusion: never intercept VaultGuard's own UI/process.
        if (pkg == packageName) return

        val app = application as? VaultGuardApp ?: return
        if (app.container.engineCoordinator.isProtectionSuspended()) return

        val now = SystemClock.elapsedRealtime()
        _lastHeartbeatElapsedMs.value = now

        // Lightweight pre-filter before forwarding into the Mutex-serialized FSM.
        if (pkg == lastPackage && now - lastEventElapsedMs < SAME_PACKAGE_PREFILTER_MS) {
            return
        }
        lastPackage = pkg
        lastEventElapsedMs = now

        app.container.engineCoordinator.onForegroundAppDetected(
            packageName = pkg,
            source = DetectionSource.ACCESSIBILITY
        )
    }

    override fun onInterrupt() {
        _isConnected.value = false
    }

    override fun onUnbind(intent: Intent?): Boolean {
        _isConnected.value = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isConnected.value = false
        super.onDestroy()
    }

    companion object {
        private const val SAME_PACKAGE_PREFILTER_MS = 40L

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _lastHeartbeatElapsedMs = MutableStateFlow(0L)
        val lastHeartbeatElapsedMs: StateFlow<Long> = _lastHeartbeatElapsedMs.asStateFlow()
    }
}
