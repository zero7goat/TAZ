package com.zero7goat.taz.features.files.presentation

import android.content.pm.ActivityInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.zero7goat.taz.ui.theme.AccentButton
import com.zero7goat.taz.core.storage.FileAccess
import com.zero7goat.taz.core.storage.VaultFileStore
import com.zero7goat.taz.core.storage.VaultPaths
import com.zero7goat.taz.core.storage.sanitizeFileName
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.findFragmentActivity
import com.zero7goat.taz.features.files.data.FileRepository
import com.zero7goat.taz.features.files.domain.VoiceLevels
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class VoiceStep { READY, RECORDING, PAUSED, REVIEW }

/** Finishes saving a recording even when the page it was made on is gone. */
private val rescueScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Records a voice note (AAC in .m4a) into a private temporary file: with pauses, a moving picture of
 * the sound, and a chance to listen and name it before it is saved. If TAZ locks or closes half-way,
 * what was recorded is saved in Files instead of being lost.
 */
@Composable
fun VoiceRecorderDialog(onCaptured: (File) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    // Made now, so an interrupted recording ends up in the vault it was made in.
    val vault = remember {
        FileRepository(TazDatabase.getInstance(app).fileDao(), VaultFileStore(VaultPaths.root(app)), app, cipher = FileAccess.cipher())
    }
    var step by remember { mutableStateOf(VoiceStep.READY) }
    val recorder = remember { arrayOfNulls<MediaRecorder>(1) }
    var file by remember { mutableStateOf<File?>(null) }
    val levels = remember { mutableStateListOf<Float>() }
    var recordedMs by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val playback = rememberAudioPlayback()

    com.zero7goat.taz.core.ui.InUseWhile(step == VoiceStep.RECORDING)

    fun start() {
        val target = captureFile(context, "Voice note", "m4a")
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(96_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(target.absolutePath)
            r.prepare()
            r.start()
            recorder[0] = r
            file = target
            levels.clear()
            recordedMs = 0
            error = null
            name = "Voice note " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM HH.mm"))
            step = VoiceStep.RECORDING
        } catch (e: Exception) {
            r.release()
            target.delete()
            error = "The microphone couldn't be used. Another app may be using it."
        }
    }

    fun pause() {
        if (step != VoiceStep.RECORDING) return
        try {
            recorder[0]?.pause()
            step = VoiceStep.PAUSED
        } catch (e: IllegalStateException) {
            error = "Recording can't be paused right now."
        }
    }

    fun resume() {
        try {
            recorder[0]?.resume()
            step = VoiceStep.RECORDING
        } catch (e: IllegalStateException) {
            error = "Recording couldn't go on. Tap Done to keep what you have."
        }
    }

    /** Ends the recording; false if there was too little to keep. */
    fun finish(): Boolean {
        val r = recorder[0] ?: return file != null
        recorder[0] = null
        val ok = try { r.stop(); true } catch (e: Exception) { false }
        r.release()
        if (!ok) {
            file?.delete()
            file = null
        }
        return ok
    }

    fun discard() {
        playback.release()
        finish()
        file?.delete()
        file = null
    }

    fun review() {
        if (finish()) {
            step = VoiceStep.REVIEW
            file?.let { playback.load("recording", it, start = false) }
        } else {
            step = VoiceStep.READY
            error = "That was too short to keep."
        }
    }

    /** Gives the recording its name and hands it over. */
    fun named(source: File): File {
        val clean = sanitizeFileName(name.trim().replace('/', '-').replace('\\', '-').ifEmpty { "Voice note" }).removeSuffix(".m4a")
        val target = File(source.parentFile, "$clean.m4a")
        return if (target == source || (!target.exists() && source.renameTo(target))) target else source
    }

    fun save() {
        val source = file ?: return
        playback.release()
        file = null
        onCaptured(named(source))
    }

    // Levels and time, while recording.
    LaunchedEffect(step) {
        if (step != VoiceStep.RECORDING) return@LaunchedEffect
        val from = SystemClock.elapsedRealtime() - recordedMs
        while (true) {
            delay(VoiceLevels.STEP_MS)
            recordedMs = (SystemClock.elapsedRealtime() - from).toInt()
            levels += VoiceLevels.level(try { recorder[0]?.maxAmplitude ?: 0 } catch (e: IllegalStateException) { 0 })
        }
    }
    // Android gives apps in the background only silence.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { pause() }
    // Turning the phone would close this page: it stays as it is until the recording is done.
    val activity = remember(context) { context.findFragmentActivity() }
    DisposableEffect(step == VoiceStep.READY) {
        val before = activity?.requestedOrientation
        if (step != VoiceStep.READY) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        onDispose { if (before != null) activity.requestedOrientation = before }
    }
    DisposableEffect(Unit) {
        onDispose {
            finish()
            // Neither saved nor discarded: TAZ locked or was closed. Keep it.
            file?.let { left ->
                file = null
                val keep = named(left)
                rescueScope.launch { try { vault.importUri(android.net.Uri.fromFile(keep), folderId = null) } finally { keep.delete() } }
            }
        }
    }

    fun leave() {
        if (step == VoiceStep.READY) onDismiss() else { pause(); playback.pause(); confirmDiscard = true }
    }

    Dialog(onDismissRequest = { leave() }, properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(16.dp).widthIn(max = 460.dp).fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    when {
                        confirmDiscard -> "Discard this recording?"
                        step == VoiceStep.READY -> "Voice note"
                        step == VoiceStep.RECORDING -> "Recording"
                        step == VoiceStep.PAUSED -> "Paused"
                        else -> "Listen and save"
                    },
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    clockLabel(if (step == VoiceStep.REVIEW && playback.position > 0) playback.position else recordedMs),
                    modifier = Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.displayMedium
                )
                LevelBars(
                    levels = if (step == VoiceStep.REVIEW) VoiceLevels.overview(levels, BARS) else levels.takeLast(BARS),
                    played = if (step == VoiceStep.REVIEW && playback.duration > 0) playback.position / playback.duration.toFloat() else 1f,
                    color = if (step == VoiceStep.RECORDING) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).height(56.dp)
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 8.dp))
                }
                if (confirmDiscard) {
                    Text(
                        "It hasn't been saved.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { discard(); onDismiss() }) { Text("Discard", color = MaterialTheme.colorScheme.error) }
                        AccentButton(onClick = { confirmDiscard = false }) { Text("Keep it") }
                    }
                } else when (step) {
                    VoiceStep.READY -> {
                        FilledIconButton(
                            onClick = { start() },
                            modifier = Modifier.size(80.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
                        ) { Icon(TazIcons.Mic, contentDescription = "Record", modifier = Modifier.size(34.dp)) }
                        Text("Tap to record", modifier = Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = onDismiss, modifier = Modifier.padding(top = 8.dp)) { Text("Cancel") }
                    }
                    VoiceStep.RECORDING, VoiceStep.PAUSED -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            val recording = step == VoiceStep.RECORDING
                            FilledTonalButton(onClick = { if (recording) pause() else resume() }) {
                                Icon(if (recording) TazIcons.Pause else TazIcons.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
                                Text(if (recording) "Pause" else "Go on", modifier = Modifier.padding(start = 8.dp))
                            }
                            AccentButton(onClick = { review() }) {
                                Icon(TazIcons.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                                Text("Done", modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                        TextButton(onClick = { leave() }, modifier = Modifier.padding(top = 8.dp)) { Text("Discard") }
                    }
                    VoiceStep.REVIEW -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilledIconButton(onClick = playback::toggle, enabled = playback.duration > 0) {
                                Icon(if (playback.playing) TazIcons.Pause else TazIcons.Play, contentDescription = if (playback.playing) "Pause" else "Play")
                            }
                            Slider(
                                value = playback.position.toFloat(),
                                onValueChange = { playback.seekTo(it.toInt()) },
                                valueRange = 0f..playback.duration.coerceAtLeast(1).toFloat(),
                                modifier = Modifier.weight(1f).padding(start = 12.dp)
                            )
                        }
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            label = { Text("Name") },
                            singleLine = true
                        )
                        Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { leave() }) { Text("Discard") }
                            Spacer(Modifier.weight(1f))
                            AccentButton(onClick = { save() }) { Text("Save") }
                        }
                    }
                }
            }
        }
        BackHandler { if (confirmDiscard) confirmDiscard = false else leave() }
    }
}

private const val BARS = 48

/** A small picture of how loud it was; the part already played is in full colour. */
@Composable
private fun LevelBars(levels: List<Float>, played: Float, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val slot = size.width / BARS
        val width = slot * 0.55f
        for (i in 0 until BARS) {
            // The newest sound is on the right.
            val level = levels.getOrNull(i - (BARS - levels.size)) ?: 0f
            val height = (size.height * level).coerceAtLeast(width)
            val shown = (i + 0.5f) / BARS <= played && level > 0f
            drawRoundRect(
                color = color.copy(alpha = if (shown) 1f else 0.25f),
                topLeft = Offset(i * slot + (slot - width) / 2, (size.height - height) / 2),
                size = Size(width, height),
                cornerRadius = CornerRadius(width / 2)
            )
        }
    }
}
