package com.zero7goat.taz.features.files.presentation

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zero7goat.taz.core.ui.countsAsUse
import com.zero7goat.taz.core.ui.TazIcons
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What can be added to Files. */
enum class AddKind { IMPORT, PHOTO, VIDEO, SCAN, VOICE, FOLDER }

/** The "+" sheet of Files: import from the phone, or capture straight into the vault. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFileSheet(onPick: (AddKind) -> Unit, onDismiss: () -> Unit, folderLocation: String? = null) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(
                "Captured photos, videos, scans and recordings go straight into TAZ, encrypted. They never appear in your gallery.",
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
            SheetRow(TazIcons.Import, "Import from phone") { onPick(AddKind.IMPORT) }
            SheetRow(TazIcons.Camera, "Take a photo") { onPick(AddKind.PHOTO) }
            SheetRow(TazIcons.Camera, "Record a video") { onPick(AddKind.VIDEO) }
            SheetRow(TazIcons.Page, "Scan a document (PDF)") { onPick(AddKind.SCAN) }
            SheetRow(TazIcons.Phone, "Record a voice note") { onPick(AddKind.VOICE) }
            if (folderLocation != null) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SheetRow(TazIcons.FolderPlus, "New folder in $folderLocation") { onPick(AddKind.FOLDER) }
            }
        }
    }
}

@Composable
private fun SheetRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick)
    )
}

/** A private, temporary folder for captures; each file is moved into the vault and deleted. */
fun captureFile(context: Context, prefix: String, extension: String): File {
    val dir = File(context.cacheDir, "capture").also { it.mkdirs() }
    val stamp = SimpleDateFormat("yyyy-MM-dd HHmmss", Locale.US).format(Date())
    return File(dir, "$prefix $stamp.$extension")
}

fun clearCaptures(context: Context) {
    File(context.cacheDir, "capture").deleteRecursively()
}

/** Asks for the permissions [kind] needs, then calls [onReady]. */
@Composable
fun rememberCapturePermissions(onDenied: (String) -> Unit, onReady: (AddKind) -> Unit): (AddKind) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<AddKind?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val kind = pending ?: return@rememberLauncherForActivityResult
        pending = null
        val needed = permissionsFor(kind)
        // Video still works without the microphone (silent); everything else needs its permission.
        val ok = if (kind == AddKind.VIDEO) result[Manifest.permission.CAMERA] == true else needed.all { result[it] == true }
        if (ok) onReady(kind) else onDenied(if (kind == AddKind.VOICE) "Microphone access is needed to record." else "Camera access is needed for this.")
    }
    return { kind ->
        val needed = permissionsFor(kind)
        if (needed.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) {
            onReady(kind)
        } else {
            pending = kind
            launcher.launch(needed.toTypedArray())
        }
    }
}

private fun permissionsFor(kind: AddKind): List<String> = when (kind) {
    AddKind.PHOTO, AddKind.SCAN -> listOf(Manifest.permission.CAMERA)
    AddKind.VIDEO -> listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    AddKind.VOICE -> listOf(Manifest.permission.RECORD_AUDIO)
    AddKind.IMPORT, AddKind.FOLDER -> emptyList()
}

// ---------- camera ----------

@Composable
internal fun FullScreen(onDismiss: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().countsAsUse().background(Color.Black)) { content() }
    }
}

/** Binds the back camera to [previewView] with [useCases] while shown. */
@Composable
internal fun BindCamera(previewView: PreviewView, vararg useCases: androidx.camera.core.UseCase) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            val p = try { future.get() } catch (e: Exception) { return@addListener }
            provider = p
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            try {
                p.unbindAll()
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, *useCases)
            } catch (e: Exception) {
                // No usable camera.
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose { provider?.unbindAll() }
    }
}

@Composable
internal fun ShutterButton(enabled: Boolean, recording: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .size(76.dp)
            .border(4.dp, Color.White, CircleShape)
            .padding(8.dp)
            .background(if (recording) Color(0xFFE53935) else Color.White.copy(alpha = if (enabled) 1f else 0.4f), if (recording) RoundedCornerShape(8.dp) else CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
    )
}

/** Takes one photo into a private temporary file. */
@Composable
fun PhotoCaptureDialog(onCaptured: (File) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val previewView = remember { PreviewView(context) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build() }
    var busy by remember { mutableStateOf(false) }
    FullScreen(onDismiss) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        BindCamera(previewView, capture)
        CloseButton(onDismiss)
        Box(Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(28.dp)) {
            ShutterButton(enabled = !busy) {
                busy = true
                val file = captureFile(context, "Photo", "jpg")
                capture.takePicture(
                    ImageCapture.OutputFileOptions.Builder(file).build(),
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(output: ImageCapture.OutputFileResults) = onCaptured(file)
                        override fun onError(exception: ImageCaptureException) {
                            busy = false
                            file.delete()
                        }
                    }
                )
            }
        }
    }
}

/** Records a video (with sound when the microphone is allowed) into a private temporary file. */
@SuppressLint("MissingPermission")
@Composable
fun VideoCaptureDialog(onCaptured: (File) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val previewView = remember { PreviewView(context) }
    val recorder = remember { Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD)).build() }
    val video = remember { VideoCapture.withOutput(recorder) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var seconds by remember { mutableIntStateOf(0) }
    com.zero7goat.taz.core.ui.InUseWhile(recording != null)
    LaunchedEffect(recording) {
        seconds = 0
        while (recording != null) { delay(1000); seconds++ }
    }
    DisposableEffect(Unit) { onDispose { recording?.stop() } }
    FullScreen({ recording?.stop(); onDismiss() }) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        BindCamera(previewView, video)
        CloseButton { recording?.stop(); onDismiss() }
        Column(Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (recording != null) Text(formatSeconds(seconds), color = Color.White, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.size(12.dp))
            ShutterButton(enabled = true, recording = recording != null) {
                val current = recording
                if (current != null) {
                    current.stop()
                    recording = null
                } else {
                    val file = captureFile(context, "Video", "mp4")
                    val micAllowed = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    val pending = recorder.prepareRecording(context, FileOutputOptions.Builder(file).build())
                        .let { if (micAllowed) it.withAudioEnabled() else it }
                    recording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                        if (event is VideoRecordEvent.Finalize) {
                            if (event.hasError() && event.error != VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE) file.delete() else onCaptured(file)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CloseButton(onClick: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        IconButton(onClick = onClick, modifier = Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(8.dp)) {
            Icon(TazIcons.Close, contentDescription = "Close", tint = Color.White)
        }
    }
}

private fun formatSeconds(total: Int) = "%d:%02d".format(total / 60, total % 60)
