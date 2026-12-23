package com.zero7goat.taz.core.security

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.Window
import android.view.WindowManager
import android.widget.Toast

/**
 * Decides whether the window is marked FLAG_SECURE (no screenshots, blank recent-apps preview).
 * It is secure when the "hide in recent apps" setting is on, or while any sensitive screen
 * (such as a saved login) has asked for it. Call from the main thread only.
 */
object SecureWindow {

    private var settingOn = true
    private var screenRequests = 0

    fun setSetting(window: Window, on: Boolean) {
        settingOn = on
        apply(window)
    }

    /** Re-applies the current state to a new window (after the activity is recreated). */
    fun refresh(window: Window) = apply(window)

    fun acquire(window: Window) {
        screenRequests++
        apply(window)
    }

    fun release(window: Window) {
        if (screenRequests > 0) screenRequests--
        apply(window)
    }

    /**
     * Android 12 and later: other apps' windows are hidden while a TAZ window is on screen, so
     * nothing can be drawn over it to catch a passcode or a tap. Older versions can only refuse
     * taps that went through such a window: see [refusesTouch].
     */
    fun blockOverlays(window: Window) {
        if (Build.VERSION.SDK_INT < 31) return
        try {
            window.setHideOverlayWindows(true)
        } catch (e: SecurityException) {
            // The permission is granted at install; some phones may still refuse.
        }
    }

    private var toldAt = 0L

    /** Before Android 12: true for a touch while another app covers TAZ. Says why now and then. */
    fun refusesTouch(context: Context, event: MotionEvent): Boolean {
        if (Build.VERSION.SDK_INT >= 31 || event.flags and MotionEvent.FLAG_WINDOW_IS_OBSCURED == 0) return false
        val now = SystemClock.elapsedRealtime()
        if (event.actionMasked == MotionEvent.ACTION_DOWN && now - toldAt > 4_000) {
            toldAt = now
            Toast.makeText(context, "Another app is drawing over TAZ. Close it to go on.", Toast.LENGTH_LONG).show()
        }
        return true
    }

    private fun apply(window: Window) {
        if (settingOn || screenRequests > 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
