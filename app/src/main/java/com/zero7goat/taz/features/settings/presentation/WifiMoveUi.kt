package com.zero7goat.taz.features.settings.presentation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zero7goat.taz.ui.theme.AccentButton
import com.zero7goat.taz.core.AppContainer
import com.zero7goat.taz.core.backup.BackupError
import com.zero7goat.taz.core.backup.BackupException
import com.zero7goat.taz.core.backup.BackupPhase
import com.zero7goat.taz.core.backup.BackupService
import com.zero7goat.taz.core.totp.QrScannerDialog
import com.zero7goat.taz.core.transfer.MoveException
import com.zero7goat.taz.core.transfer.MoveInvite
import com.zero7goat.taz.core.transfer.MoveLink
import com.zero7goat.taz.core.transfer.qrBitmap
import com.zero7goat.taz.core.ui.InUseWhile
import com.zero7goat.taz.core.ui.PasscodeCheckDialog
import java.io.Closeable
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a move over Wi-Fi stands. */
sealed interface MoveState {
    data object Idle : MoveState
    data object Starting : MoveState
    /** The old phone waits for its code to be scanned. */
    class Showing(val code: String, val unreadable: Int) : MoveState
    class Working(val message: String, val done: Long = 0, val about: Long = 0, val canCancel: Boolean = true) : MoveState
    class Finished(val title: String, val message: String) : MoveState
    class Failed(val message: String) : MoveState
}

/**
 * Copies everything straight from one phone to another on the same Wi-Fi. What travels is a normal
 * encrypted TAZ backup with a one-time key, and the new phone treats it like one: it is checked from
 * start to end before anything there is replaced.
 */
class WifiMoveViewModel(private val app: Context) : ViewModel() {
    private val _state = MutableStateFlow<MoveState>(MoveState.Idle)
    val state: StateFlow<MoveState> = _state.asStateFlow()

    private var job: Job? = null
    private val open = AtomicReference<Closeable?>(null)

    private fun hold(next: Closeable?) = open.set(next)

    /** Old phone: shows a code and sends everything to the phone that scans it. */
    fun send() = start {
        val backups = BackupService.create(app) // the vault that is open now, whatever happens later
        val addresses = MoveLink.localAddresses()
        if (addresses.isEmpty()) {
            throw MoveException("This phone isn't on a Wi-Fi network. Connect both phones to the same Wi-Fi, or turn on the hotspot of one and connect the other to it.")
        }
        val unreadable = backups.unreadableLoginCount()
        val about = backups.approximateSize()
        val secret = ByteArray(MoveInvite.SECRET_BYTES).also { SecureRandom().nextBytes(it) }
        ServerSocket(0, 4).use { server ->
            hold(server)
            _state.value = MoveState.Showing(MoveInvite(addresses, server.localPort, secret).encode(), unreadable)
            val link = MoveLink.accept(server, secret)
            hold(Closeable { link.close() })
            server.close() // one code, one phone
            secret.fill(0)
            _state.value = MoveState.Working("Connected. Preparing your data...")
            val key = link.passphrase()
            try {
                val output = CountingOutput(link.startSending(about)) { sent ->
                    _state.value = MoveState.Working("Sending to the new phone...", sent, about)
                }
                val summary = backups.sendBackup(output, key) {}
                _state.value = MoveState.Working("Sent. The new phone is checking and saving it...", about, about)
                link.awaitSaved()
                val gaps = summary.missingFiles + summary.missingNoteImages + summary.skippedLogins
                MoveState.Finished(
                    "Everything is on the new phone",
                    "${summary.notes} notes, ${summary.logins} logins and ${summary.files} files were copied." +
                        (if (gaps > 0) " $gaps ${if (gaps == 1) "item" else "items"} couldn't be read on this phone and ${if (gaps == 1) "was" else "were"} left out." else "") +
                        "\n\nNothing was removed here. Check the new phone before you erase this one. Passkeys stay on this phone."
                )
            } finally {
                key.fill('\u0000')
                link.close()
            }
        }
    }

    /** New phone: connects to the phone showing [code] and replaces what is in TAZ here. */
    fun receive(code: String) = start {
        val invite = MoveInvite.decode(code) ?: throw MoveException("That isn't a TAZ move code. On the old phone, open Settings → Backup and transfer → Move to a new phone.")
        val backups = BackupService.create(app)
        _state.value = MoveState.Working("Connecting to the old phone...")
        val link = MoveLink.connect(invite, opened = { hold(it) })
        hold(Closeable { link.close() })
        invite.secret.fill(0)
        val key = link.passphrase()
        try {
            val (about, source) = link.startReceiving()
            val summary = try {
                backups.restoreFrom(key, { phase ->
                    if (phase == BackupPhase.APPLYING) _state.value = MoveState.Working("Saving it on this phone...", canCancel = false)
                }) {
                    CountingInput(source) { got -> _state.value = MoveState.Working("Copying from the old phone...", got, about) }
                }
            } catch (e: BackupException) {
                runCatching { link.confirm(false) }
                throw e
            }
            // The data is saved here, even if the old phone has gone meanwhile.
            runCatching { link.confirm(true) }
            MoveState.Finished(
                "Your data has arrived",
                restoreMessage(summary) + "\n\nNext, set up the app lock, fingerprint and autofill on this phone. Passkeys don't move: add new ones on the websites that use them."
            )
        } finally {
            key.fill('\u0000')
            link.close()
        }
    }

    private fun start(block: suspend () -> MoveState) {
        if (job?.isActive == true) return
        _state.value = MoveState.Starting
        job = viewModelScope.launch {
            val end = try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: CancellationException) {
                MoveState.Idle
            } catch (e: MoveException) {
                MoveState.Failed(e.userMessage)
            } catch (e: BackupException) {
                MoveState.Failed(
                    when (e.error) {
                        BackupError.NOT_ENOUGH_STORAGE, BackupError.UNSUPPORTED_VERSION -> failureMessage(e.error).replace("This backup", "This data")
                        else -> LOST
                    }
                )
            } catch (e: IOException) {
                MoveState.Failed(LOST)
            } catch (e: Exception) {
                // No details: they may involve private data.
                MoveState.Failed("Something went wrong. Nothing was changed on either phone.")
            }
            withContext(NonCancellable) { hold(null) }
            _state.value = if (cancelled) MoveState.Idle else end
            cancelled = false
        }
    }

    @Volatile private var cancelled = false

    /** Stops the move, unless the new phone is already saving. */
    fun cancel() {
        if ((_state.value as? MoveState.Working)?.canCancel == false) return
        if (job?.isActive == true) {
            cancelled = true
            job?.cancel()
            // Waiting on a socket only ends when it is closed.
            closeInBackground(open.getAndSet(null))
        } else {
            _state.value = MoveState.Idle
        }
    }

    /** Leaving the page ends a code nobody has scanned yet; a copy that is running goes on. */
    fun leave() {
        if (_state.value is MoveState.Showing || _state.value is MoveState.Starting) cancel()
    }

    fun dismiss() {
        if (job?.isActive != true) _state.value = MoveState.Idle
    }

    override fun onCleared() = closeInBackground(open.getAndSet(null))

    private fun closeInBackground(target: Closeable?) {
        if (target != null) Thread { runCatching { target.close() } }.start()
    }

    companion object {
        private const val LOST = "The connection was lost, so nothing was changed on the new phone. Keep the phones close together with TAZ open, and try again with a new code."

        fun factory(context: Context): ViewModelProvider.Factory {
            val app = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = WifiMoveViewModel(app) as T
            }
        }
    }
}

private const val REPORT_EVERY = 256 * 1024L

private class CountingOutput(out: OutputStream, private val onCount: (Long) -> Unit) : FilterOutputStream(out) {
    private var count = 0L
    private var told = 0L
    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        count += len
        if (count - told >= REPORT_EVERY) {
            told = count
            onCount(count)
        }
    }
}

private class CountingInput(input: InputStream, private val onCount: (Long) -> Unit) : FilterInputStream(input) {
    private var count = 0L
    private var told = -REPORT_EVERY
    override fun read(): Int = super.read().also { if (it >= 0) add(1) }
    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) add(it) }
    private fun add(n: Int) {
        count += n
        if (count - told >= REPORT_EVERY) {
            told = count
            onCount(count)
        }
    }
}

// ---------- screens ----------

private enum class MoveStep { CHOOSE, OLD_PASSCODE, NEW_CONFIRM, SCANNING }

/** "Move to a new phone": over Wi-Fi, or with a backup file when that isn't possible. */
@Composable
fun MoveToNewPhone(onUseFile: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val model: WifiMoveViewModel = viewModel(factory = remember { WifiMoveViewModel.factory(context) })
    val state by model.state.collectAsStateWithLifecycle()
    val lock = remember { AppContainer.lockManager(context) }
    val hasPasscode by lock.hasPasscode.collectAsStateWithLifecycle()
    var step by remember { mutableStateOf(MoveStep.CHOOSE) }
    var note by remember { mutableStateOf<String?>(null) }
    var afterNetwork by remember { mutableStateOf<(() -> Unit)?>(null) }
    DisposableEffect(model) { onDispose { model.leave() } }

    // Android 17 asks before an app may talk to other devices on the Wi-Fi.
    val askNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val next = afterNetwork
        afterNetwork = null
        if (ok) next?.invoke() else note = "TAZ needs access to nearby devices to reach your other phone. You can allow it in Android's settings, or use a backup file."
    }
    fun withNetwork(next: () -> Unit) {
        note = null
        val allowed = Build.VERSION.SDK_INT < 37 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
        if (allowed) next() else {
            afterNetwork = next
            askNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) step = MoveStep.SCANNING else note = "The camera is needed to scan the code on the old phone."
    }

    if (state !is MoveState.Idle) {
        MoveProgress(state, onCancel = model::cancel, onDone = { step = MoveStep.CHOOSE; val ended = state is MoveState.Finished; model.dismiss(); if (ended) onDismiss() })
        return
    }
    when (step) {
        MoveStep.CHOOSE -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Move to a new phone") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Copies everything directly from one phone to the other, encrypted, without the internet. " +
                            "Install TAZ on both and connect them to the same Wi-Fi or hotspot.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    AccentButton(onClick = { withNetwork { if (hasPasscode) step = MoveStep.OLD_PASSCODE else model.send() } }, modifier = Modifier.fillMaxWidth()) { Text("This is my old phone") }
                    OutlinedButton(onClick = { withNetwork { step = MoveStep.NEW_CONFIRM } }, modifier = Modifier.fillMaxWidth()) { Text("This is my new phone") }
                    note?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
            dismissButton = { TextButton(onClick = onUseFile) { Text("Use a file instead") } }
        )
        MoveStep.OLD_PASSCODE -> PasscodeCheckDialog(
            title = "Copy everything to another phone",
            message = "Enter your passcode to continue.",
            onVerified = { step = MoveStep.CHOOSE; model.send() },
            onDismiss = { step = MoveStep.CHOOSE }
        )
        MoveStep.NEW_CONFIRM -> {
            val empty by produceState<Boolean?>(null) { value = runCatching { BackupService.create(context).isEmpty() }.getOrDefault(false) }
            var confirmed by remember { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = { step = MoveStep.CHOOSE },
                title = { Text("Copy to this phone") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("On the old phone, open Settings → Backup and transfer → Move to a new phone, and tap \"This is my old phone\". Then scan the code it shows.", style = MaterialTheme.typography.bodyMedium)
                        if (empty == false) {
                            Text("TAZ on this phone already holds something. It will be replaced by what is on the old phone.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                            Row(
                                Modifier.fillMaxWidth().toggleable(value = confirmed, role = Role.Checkbox, onValueChange = { confirmed = it }),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = confirmed, onCheckedChange = null)
                                Spacer(Modifier.size(8.dp))
                                Text("Replace what is on this phone", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        note?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    }
                },
                confirmButton = {
                    TextButton(enabled = empty == true || confirmed, onClick = {
                        note = null
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) step = MoveStep.SCANNING
                        else askCamera.launch(Manifest.permission.CAMERA)
                    }) { Text("Scan the code") }
                },
                dismissButton = { TextButton(onClick = { step = MoveStep.CHOOSE }) { Text("Back") } }
            )
        }
        MoveStep.SCANNING -> QrScannerDialog(
            onResult = { step = MoveStep.CHOOSE; model.receive(it) },
            onDismiss = { step = MoveStep.CHOOSE },
            hint = "Point the camera at the code on your old phone."
        )
    }
}

@Composable
private fun MoveProgress(state: MoveState, onCancel: () -> Unit, onDone: () -> Unit) {
    val running = state is MoveState.Starting || state is MoveState.Showing || state is MoveState.Working
    val canCancel = running && (state as? MoveState.Working)?.canCancel != false
    if (running) {
        // The phones lie side by side untouched: neither the screen nor the app lock may cut in.
        InUseWhile(true)
        val view = LocalView.current
        DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!running) onDone() },
        properties = DialogProperties(dismissOnBackPress = !running, dismissOnClickOutside = !running),
        title = {
            Text(
                when (state) {
                    is MoveState.Showing -> "Scan with the new phone"
                    is MoveState.Finished -> state.title
                    is MoveState.Failed -> "The move didn't finish"
                    else -> "Moving to the new phone"
                }
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (state) {
                    is MoveState.Showing -> {
                        val bitmap by produceState<Bitmap?>(null, state.code) {
                            value = withContext(Dispatchers.Default) { runCatching { qrBitmap(state.code) }.getOrNull() }
                        }
                        Box(Modifier.size(240.dp).background(Color.White), contentAlignment = Alignment.Center) {
                            val b = bitmap
                            if (b == null) CircularProgressIndicator() else Image(b.asImageBitmap(), contentDescription = "Code for the new phone", modifier = Modifier.size(240.dp))
                        }
                        Text(
                            "On the new phone, open TAZ → Settings → Backup and transfer → Move to a new phone → This is my new phone. " +
                                "Whoever scans this code gets everything, so show it only to your own phone.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (state.unreadable > 0) Text(
                            "${state.unreadable} ${if (state.unreadable == 1) "login" else "logins"} can't be read on this phone and will be left out.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    is MoveState.Working -> {
                        Text(state.message, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium)
                        if (state.about > 0 && state.done > 0) LinearProgressIndicator(progress = { (state.done.toFloat() / state.about).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Keep TAZ open on both phones.", Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    is MoveState.Finished -> Text(state.message)
                    is MoveState.Failed -> Text(state.message)
                    else -> LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            if (canCancel) TextButton(onClick = onCancel) { Text("Cancel") }
            else if (!running) TextButton(onClick = onDone) { Text("OK") }
        }
    )
}
