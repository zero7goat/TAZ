package com.zero7goat.taz.core.update

import android.content.Context
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val version: String) : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(val release: ReleaseInfo, val progress: Float) : UpdateState
    data class Ready(val release: ReleaseInfo, val apk: File, val askedPermission: Boolean = false) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Holds the update check for the life of the app process, so it carries on if the screen is
 * rebuilt or TAZ locks while the user is in Android's "install unknown apps" screen.
 * Nothing here runs unless the user taps "Check for updates".
 */
object UpdateController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var job: Job? = null

    fun check(context: Context) {
        val app = context.applicationContext
        job?.cancel()
        _state.value = UpdateState.Checking
        job = scope.launch {
            _state.value = try {
                val installed = AppUpdate.installedVersion(app)
                val latest = AppUpdate.fetchLatest()
                when {
                    latest == null -> UpdateState.Failed("No downloadable update was found. Try again later.")
                    AppUpdate.isNewer(latest.versionName, installed) -> UpdateState.Available(latest)
                    else -> UpdateState.UpToDate(installed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateState.Failed(messageFor(e))
            }
        }
    }

    fun download(context: Context, release: ReleaseInfo) {
        val app = context.applicationContext
        job?.cancel()
        _state.value = UpdateState.Downloading(release, 0f)
        job = scope.launch {
            _state.value = try {
                val apk = AppUpdate.download(app, release) { progress ->
                    scope.launch { if (_state.value is UpdateState.Downloading) _state.value = UpdateState.Downloading(release, progress) }
                }
                UpdateState.Ready(release, apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateState.Failed(messageFor(e))
            }
        }
    }

    /** Opens Android's installer, or first its "allow TAZ to install apps" screen. */
    fun install(context: Context) {
        val ready = _state.value as? UpdateState.Ready ?: return
        if (!ready.apk.exists()) {
            _state.value = UpdateState.Available(ready.release)
            return
        }
        try {
            if (AppUpdate.canInstall(context)) {
                AppUpdate.install(context, ready.apk)
            } else {
                _state.value = ready.copy(askedPermission = true)
                AppUpdate.openInstallPermission(context)
            }
        } catch (e: Exception) {
            _state.value = UpdateState.Failed("Android's installer couldn't be opened.")
        }
    }

    fun dismiss(context: Context) {
        job?.cancel()
        job = null
        _state.value = UpdateState.Idle
        AppUpdate.clearDownloads(context.applicationContext)
    }

    private fun messageFor(e: Exception): String = when (e) {
        is UpdateException -> e.message ?: "The update couldn't be checked."
        is IOException -> "Couldn't reach GitHub. Check your internet connection and try again."
        else -> "Something went wrong while checking for updates."
    }
}
