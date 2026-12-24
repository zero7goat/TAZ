package com.zero7goat.taz

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.zero7goat.taz.core.AppContainer
import com.zero7goat.taz.core.AppShortcuts
import com.zero7goat.taz.core.backup.BackupService
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.tags.TagRepository
import com.zero7goat.taz.core.security.AppLockManager
import com.zero7goat.taz.core.security.SecureWindow
import com.zero7goat.taz.core.security.LockState
import com.zero7goat.taz.core.storage.FileAccess
import com.zero7goat.taz.core.storage.VaultFileMigrator
import com.zero7goat.taz.core.settings.FeaturePrefs
import com.zero7goat.taz.core.reminders.Reminders
import com.zero7goat.taz.core.ui.TazApp
import com.zero7goat.taz.features.trash.data.TrashRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * A FragmentActivity (still a ComponentActivity) because BiometricPrompt needs one. It feeds
 * the app lock the events it needs: touches, leaving and returning to the app, and a once-a-second
 * check for inactivity while the app is open.
 */
class TazActivity : FragmentActivity() {

    private lateinit var lockManager: AppLockManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = AppContainer.settings(applicationContext)
        lockManager = AppContainer.lockManager(applicationContext)

        // Secure until the saved "hide in recent apps" setting says otherwise.
        SecureWindow.refresh(window)
        SecureWindow.blockOverlays(window)
        enableEdgeToEdge()

        lifecycleScope.launch {
            settings.settings
                .map { it.hideInRecents }
                .distinctUntilChanged()
                .collect { SecureWindow.setSetting(window, it) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(1_000)
                    lockManager.checkInactivity()
                }
            }
        }

        // Finishes or undoes a backup restore that was interrupted (for example, the app was killed).
        lifecycleScope.launch {
            try {
                BackupService.create(applicationContext).recoverInterruptedRestore()
            } catch (e: Exception) {
                // Left for the next start; the restore journal stays in place.
            }
            // Decrypted viewing copies never outlive a session.
            try {
                com.zero7goat.taz.core.storage.TempFiles.cleanUpOnce(applicationContext)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Tried again next start.
            }
            // The same for notes and their pictures from before 2.9.
            try {
                com.zero7goat.taz.features.notes.data.NoteSealer.run(applicationContext)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Tried again next start; every note stays readable meanwhile.
            }
            // Files stored before 2.0 (or just restored) are encrypted in the background, one at a time.
            try {
                if (VaultFileMigrator.run(applicationContext) == 0) FeaturePrefs(applicationContext).setFilesEncrypted()
            } catch (e: Exception) {
                // Tried again next start; every file stays readable meanwhile.
            }
        }

        // Reminders and the daily check run on the phone; make sure they are scheduled.
        try {
            Reminders.scheduleCheck(applicationContext)
            com.zero7goat.taz.features.files.data.FileTextIndexer.schedule(applicationContext)
        } catch (e: Exception) {
            // WorkManager unavailable this time; tried again next start.
        }

        // Locking wipes decrypted viewing copies of files and the in-memory image previews.
        lifecycleScope.launch {
            lockManager.state.collect {
                if (it == LockState.Locked) {
                    FileAccess.clearViewCache(applicationContext)
                    com.zero7goat.taz.features.files.presentation.FileThumbnails.clear()
                    com.zero7goat.taz.core.ui.UndoOffers.clear()
                }
            }
        }

        // The home-screen "New note" shortcut. Only on a fresh start: a rotation must not repeat it.
        if (savedInstanceState == null) AppShortcuts.accept(intent)
        com.zero7goat.taz.core.NoteWidget.watch(applicationContext)
        lifecycleScope.launch { com.zero7goat.taz.core.settings.AppIcon.syncShareTarget(applicationContext, FeaturePrefs(applicationContext).current().disguise) }

        // Removes notes, logins and files that have been in the trash for more than 30 days.
        lifecycleScope.launch {
            try {
                TrashRepository.create(applicationContext).purgeExpired()
            } catch (e: Exception) {
                // Left for the next start; nothing is lost by waiting.
            }
            // Tag links of items that no longer exist at all (for example a new login that was never
            // saved). Links of items in the trash are kept so restoring brings their tags back.
            try {
                TagRepository(TazDatabase.getInstance(applicationContext).tagDao()).cleanupOrphans()
                TazDatabase.getInstance(applicationContext).attachmentDao().deleteOrphans()
            } catch (e: Exception) {
                // Harmless leftovers; tried again next start.
            }
        }

        setContent { TazApp(settingsRepository = settings, lock = lockManager) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        AppShortcuts.accept(intent)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean =
        SecureWindow.refusesTouch(this, event) || super.dispatchTouchEvent(event)

    override fun onUserInteraction() {
        super.onUserInteraction()
        lockManager.onUserInteraction()
    }

    override fun onStart() {
        super.onStart()
        lockManager.onAppStarted()
    }

    override fun onStop() {
        // Rotating the screen also stops the activity; that is not leaving the app.
        if (!isChangingConfigurations) lockManager.onAppStopped()
        super.onStop()
    }
}
