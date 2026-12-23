package com.zero7goat.taz.core

import android.os.Bundle
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.zero7goat.taz.core.security.AppLockManager
import com.zero7goat.taz.core.security.SecureWindow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Base of TAZ's small stand-alone screens (sharing, widget set-up). They follow the same auto-lock
 * rules as TAZ itself, and screenshots are always blocked.
 */
abstract class LockedActivity : FragmentActivity() {

    private lateinit var lock: AppLockManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        SecureWindow.blockOverlays(window)
        lock = AppContainer.lockManager(applicationContext)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(1_000)
                    lock.checkInactivity()
                }
            }
        }
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean =
        SecureWindow.refusesTouch(this, event) || super.dispatchTouchEvent(event)

    override fun onUserInteraction() {
        super.onUserInteraction()
        lock.onUserInteraction()
    }

    override fun onStart() {
        super.onStart()
        lock.onAppStarted()
    }

    override fun onStop() {
        if (!isChangingConfigurations) lock.onAppStopped()
        super.onStop()
    }
}
