package com.zero7goat.taz.features.settings.presentation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zero7goat.taz.ui.theme.AccentButton
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.TazLogo
import com.zero7goat.taz.core.update.AppUpdate
import com.zero7goat.taz.core.update.UpdateController
import com.zero7goat.taz.core.update.UpdateState

/**
 * The update sheet: shown while [UpdateController] is doing anything. Each step has its own view
 * (checking, up to date, new version, downloading, ready, problem) and moves to the next with a
 * short animation. Closing it cancels and clears any download; it can't be swiped away mid-download.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateDialog() {
    val context = LocalContext.current
    val state by UpdateController.state.collectAsStateWithLifecycle()
    if (state == UpdateState.Idle) return
    val close = { UpdateController.dismiss(context) }
    val busy = state is UpdateState.Downloading
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || UpdateController.state.value !is UpdateState.Downloading }
    )

    ModalBottomSheet(onDismissRequest = { if (!busy) close() }, sheetState = sheetState) {
        AnimatedContent(
            targetState = state,
            contentKey = { it::class },
            transitionSpec = { (fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.96f)) togetherWith fadeOut(tween(120)) },
            label = "update"
        ) { s ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 16.dp)
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (s) {
                    UpdateState.Idle -> Unit
                    UpdateState.Checking -> CheckingView(onCancel = close)
                    is UpdateState.UpToDate -> UpToDateView(version = s.version, onDone = close)
                    is UpdateState.Available -> AvailableView(
                        newVersion = s.release.versionName,
                        installed = AppUpdate.installedVersion(context),
                        sizeBytes = s.release.apkSize,
                        notes = AppUpdate.shortNotes(s.release.notes, maxLines = 20),
                        onUpdate = { UpdateController.download(context, s.release) },
                        onLater = close
                    )
                    is UpdateState.Downloading -> DownloadingView(
                        version = s.release.versionName,
                        progress = s.progress,
                        sizeBytes = s.release.apkSize,
                        onCancel = close
                    )
                    is UpdateState.Ready -> ReadyView(
                        version = s.release.versionName,
                        needsPermission = s.askedPermission,
                        onInstall = { UpdateController.install(context) },
                        onCancel = close
                    )
                    is UpdateState.Failed -> FailedView(
                        message = s.message,
                        onRetry = { UpdateController.check(context) },
                        onClose = close
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckingView(onCancel: () -> Unit) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val scale by pulse.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "scale"
    )
    Spacer(Modifier.height(8.dp))
    Box(contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.size(112.dp), strokeWidth = 3.dp)
        TazLogo(height = 52.dp, contentDescription = null, modifier = Modifier.scale(scale))
    }
    Spacer(Modifier.height(20.dp))
    Title("Checking for updates")
    Body("Asking GitHub for the newest version of TAZ. Nothing from your vault is sent.")
    Spacer(Modifier.height(16.dp))
    TextButton(onClick = onCancel) { Text("Cancel") }
}

@Composable
private fun UpToDateView(version: String, onDone: () -> Unit) {
    Spacer(Modifier.height(8.dp))
    StatusBadge(icon = TazIcons.Check, tint = Color(0xFF2E7D32), fill = Color(0x262E7D32))
    Spacer(Modifier.height(16.dp))
    Title("You're up to date")
    Body("TAZ $version is the newest version.")
    Spacer(Modifier.height(20.dp))
    AccentButton(onClick = onDone, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("Done") }
}

@Composable
private fun AvailableView(
    newVersion: String,
    installed: String,
    sizeBytes: Long,
    notes: String,
    onUpdate: () -> Unit,
    onLater: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Spacer(Modifier.height(4.dp))
    TazLogo(height = 56.dp, contentDescription = null)
    Spacer(Modifier.height(14.dp))
    Box(Modifier.background(scheme.primaryContainer, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text("New version", style = MaterialTheme.typography.labelMedium, color = scheme.onPrimaryContainer)
    }
    Spacer(Modifier.height(10.dp))
    Text(
        "TAZ $newVersion",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.semantics { heading() }
    )
    Body(buildString {
        append("You have $installed")
        if (sizeBytes > 0) append(" · %.1f MB download".format(sizeBytes / 1_048_576f))
    })
    if (notes.isNotBlank()) {
        Spacer(Modifier.height(16.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(scheme.surfaceVariant, RoundedCornerShape(18.dp))
                .heightIn(max = 300.dp)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("What's new", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            notes.lines().filter { it.isNotBlank() }.forEach { line ->
                if (line.startsWith("• ")) {
                    Row {
                        Text("•", modifier = Modifier.padding(end = 8.dp), color = scheme.primary, fontWeight = FontWeight.Bold)
                        Text(line.removePrefix("• "), style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    Text(line, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    Reassurance(TazIcons.Shield, "Your notes, passwords and files stay exactly as they are.")
    Reassurance(TazIcons.Check, "Checked against its published fingerprint and signature before it installs.")
    Spacer(Modifier.height(18.dp))
    AccentButton(onClick = onUpdate, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) {
        Icon(TazIcons.Download, null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Text("Update now")
    }
    TextButton(onClick = onLater, modifier = Modifier.padding(top = 4.dp)) { Text("Later") }
}

@Composable
private fun DownloadingView(version: String, progress: Float, sizeBytes: Long, onCancel: () -> Unit) {
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), tween(250), label = "progress")
    Spacer(Modifier.height(8.dp))
    Box(contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = { shown },
            modifier = Modifier.size(120.dp),
            strokeWidth = 8.dp,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Text("${(shown * 100).toInt()}%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(20.dp))
    Title("Downloading TAZ $version")
    Body(
        if (sizeBytes > 0) "%.1f of %.1f MB".format(sizeBytes * shown / 1_048_576f, sizeBytes / 1_048_576f)
        else "Keep TAZ open until it finishes."
    )
    Spacer(Modifier.height(12.dp))
    LinearProgressIndicator(progress = { shown }, modifier = Modifier.fillMaxWidth().height(6.dp))
    Spacer(Modifier.height(12.dp))
    TextButton(onClick = onCancel) { Text("Cancel download") }
}

@Composable
private fun ReadyView(version: String, needsPermission: Boolean, onInstall: () -> Unit, onCancel: () -> Unit) {
    Spacer(Modifier.height(8.dp))
    StatusBadge(icon = TazIcons.Check, tint = MaterialTheme.colorScheme.primary, fill = MaterialTheme.colorScheme.primaryContainer)
    Spacer(Modifier.height(16.dp))
    Title("TAZ $version is ready")
    if (needsPermission) {
        Body("Android needs your OK once before TAZ can update itself:")
        Spacer(Modifier.height(14.dp))
        Step(1, "Turn on \"Allow from this source\" for TAZ.")
        Step(2, "Come back to TAZ.")
        Step(3, "Tap Install below.")
    } else {
        Body("Downloaded and checked. Android will ask you to confirm the update.")
        Spacer(Modifier.height(10.dp))
        Reassurance(TazIcons.Shield, "Your notes, passwords and files stay exactly as they are.")
    }
    Spacer(Modifier.height(18.dp))
    AccentButton(onClick = onInstall, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("Install") }
    TextButton(onClick = onCancel, modifier = Modifier.padding(top = 4.dp)) { Text("Not now") }
}

@Composable
private fun FailedView(message: String, onRetry: () -> Unit, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Spacer(Modifier.height(8.dp))
    StatusBadge(icon = TazIcons.Info, tint = scheme.error, fill = scheme.errorContainer)
    Spacer(Modifier.height(16.dp))
    Title("Couldn't update")
    Body(message)
    Spacer(Modifier.height(20.dp))
    AccentButton(onClick = onRetry, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("Try again") }
    TextButton(onClick = onClose, modifier = Modifier.padding(top = 4.dp)) { Text("Close") }
}

@Composable
private fun Title(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() }
    )
}

@Composable
private fun Body(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 6.dp)
    )
}

@Composable
private fun StatusBadge(icon: ImageVector, tint: Color, fill: Color) {
    Box(Modifier.size(84.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(40.dp))
    }
}

@Composable
private fun Reassurance(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Step(number: Int, text: String) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).background(scheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Text("$number", style = MaterialTheme.typography.labelLarge, color = scheme.onSecondaryContainer)
        }
        Spacer(Modifier.size(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
