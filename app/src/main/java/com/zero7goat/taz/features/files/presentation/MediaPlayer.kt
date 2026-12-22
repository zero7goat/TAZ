package com.zero7goat.taz.features.files.presentation

import com.zero7goat.taz.core.ui.TazMenu
import android.media.MediaPlayer
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.zero7goat.taz.core.settings.FeaturePrefs
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.files.data.FileEntity
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
private const val WORTH_REMEMBERING_MS = 10_000

/**
 * Plays an audio or video file from its private viewing copy. Long recordings start where they
 * were left, and the speed can be changed.
 */
@Composable
fun MediaPlayerScreen(file: FileEntity, audioOnly: Boolean, resolveBlob: (FileEntity) -> File?, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val prefs = remember(context) { FeaturePrefs(context) }
    // The file and where it was left (0 = from the start).
    val source by produceState<Pair<File?, Int>?>(null, file.id) {
        value = withContext(Dispatchers.IO) {
            val left = prefs.current().playbackPositions.firstOrNull { it.startsWith(file.id + "|") }?.substringAfter('|')?.toIntOrNull() ?: 0
            resolveBlob(file) to left
        }
    }
    var view by remember { mutableStateOf<VideoView?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var speedMenu by remember { mutableStateOf(false) }
    var resumedAt by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }

    fun applySpeed() {
        // Setting it while paused would start playback on some phones.
        val p = player ?: return
        try {
            if (p.isPlaying) p.playbackParams = p.playbackParams.setSpeed(speed)
        } catch (e: Exception) {
            speed = 1f // this file can't be played at another speed
        }
    }
    fun play() { view?.start(); playing = true; applySpeed() }
    fun pause() { view?.pause(); playing = false }

    com.zero7goat.taz.core.ui.InUseWhile(playing)
    LaunchedEffect(playing) {
        while (playing) {
            if (!dragging) view?.let { position = it.currentPosition }
            delay(250)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            val at = position
            val worth = duration > 3 * WORTH_REMEMBERING_MS && at > WORTH_REMEMBERING_MS && at < duration - WORTH_REMEMBERING_MS
            if (duration > 0) CoroutineScope(Dispatchers.IO).launch { prefs.setPlaybackPosition(file.id, at.takeIf { worth }) }
            player = null
            view?.stopPlayback()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val loaded = source
        val blob = loaded?.first
        when {
            loaded == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            blob == null || failed -> Text("This file can't be played here.", color = Color.White, modifier = Modifier.align(Alignment.Center))
            else -> AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setOnPreparedListener { prepared ->
                            player = prepared
                            this@apply.also { view = it }
                            duration = getDuration().coerceAtLeast(0)
                            if (loaded.second in 1 until duration) {
                                seekTo(loaded.second)
                                position = loaded.second
                                resumedAt = loaded.second
                            }
                            play()
                        }
                        setOnCompletionListener { playing = false; position = duration; controls = true }
                        setOnErrorListener { _, _, _ -> failed = true; true }
                        setVideoPath(blob.absolutePath)
                        view = this
                    }
                },
                modifier = Modifier.align(Alignment.Center).fillMaxSize()
            )
        }
        if (!audioOnly) {
            Box(
                Modifier.fillMaxSize().clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClickLabel = if (controls) "Hide controls" else "Show controls"
                ) { controls = !controls }
            )
        } else {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(TazIcons.Music, contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
                Text(file.displayName, color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
            }
        }
        if ((controls || audioOnly) && duration > 0 && !failed) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .systemBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                if (resumedAt > 0) {
                    TextButton(onClick = { view?.seekTo(0); position = 0; resumedAt = 0; play() }) {
                        Text("Continuing from ${clock(resumedAt)} · Start over", color = Color.White)
                    }
                }
                Slider(
                    value = position.coerceIn(0, duration).toFloat(),
                    onValueChange = { dragging = true; position = it.toInt() },
                    onValueChangeFinished = { view?.seekTo(position); dragging = false; resumedAt = 0 },
                    valueRange = 0f..duration.toFloat()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        if (playing) pause() else {
                            if (position >= duration) { view?.seekTo(0); position = 0 }
                            play()
                        }
                    }) {
                        Icon(if (playing) TazIcons.Pause else TazIcons.Play, contentDescription = if (playing) "Pause" else "Play", tint = Color.White)
                    }
                    Text("${clock(position)} / ${clock(duration)}", color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    Box {
                        TextButton(onClick = { speedMenu = true }) { Text(speedLabel(speed), color = Color.White) }
                        TazMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                            Speeds.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(speedLabel(option)) },
                                    leadingIcon = { if (option == speed) Icon(TazIcons.Check, null) },
                                    onClick = { speed = option; speedMenu = false; applySpeed() }
                                )
                            }
                        }
                    }
                }
            }
        }
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(8.dp)) {
            Icon(TazIcons.Close, contentDescription = "Close player", tint = Color.White)
        }
    }
}

private fun speedLabel(speed: Float) = (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()) + "×"

private fun clock(ms: Int): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
