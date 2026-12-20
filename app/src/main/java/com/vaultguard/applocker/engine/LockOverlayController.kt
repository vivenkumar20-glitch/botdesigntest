package com.vaultguard.applocker.engine

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.ContextCompat

/**
 * Lightweight zero-frame FLAG_SECURE TYPE_APPLICATION_OVERLAY privacy shield displayed
 * strictly during the handoff window between foreground app launch and LockActivity onResume().
 * Uses a pure Android View (zero Compose/Lifecycle leaks) removed deterministically on hide/timeout.
 */
class LockOverlayController(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager: WindowManager?
        get() = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    @Volatile
    private var shieldView: View? = null

    private val autoDismissRunnable = Runnable {
        hideShieldInternal()
    }

    fun showShield() {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post {
            showShieldInternal()
        }
    }

    fun hideShield() {
        mainHandler.post {
            hideShieldInternal()
        }
    }

    private fun showShieldInternal() {
        mainHandler.removeCallbacks(autoDismissRunnable)
        // Safety cap ensures the transient shield can never remain stuck if LockActivity is aborted.
        mainHandler.postDelayed(autoDismissRunnable, MAX_SHIELD_DURATION_MS)
        if (shieldView != null) return

        val wm = windowManager ?: return
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_SECURE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.OPAQUE
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        val view = FrameLayout(context).apply {
            setBackgroundColor(ContextCompat.getColor(context, com.vaultguard.applocker.R.color.window_dark_bg))
            isClickable = false
            isFocusable = false
        }

        try {
            wm.addView(view, params)
            shieldView = view
        } catch (_: Exception) {
            shieldView = null
        }
    }

    private fun hideShieldInternal() {
        mainHandler.removeCallbacks(autoDismissRunnable)
        val view = shieldView ?: return
        shieldView = null
        try {
            windowManager?.removeViewImmediate(view)
        } catch (_: Exception) {
            // Window may already be detached.
        }
    }

    companion object {
        private const val MAX_SHIELD_DURATION_MS = 1_200L
    }
}
