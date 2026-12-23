package com.zero7goat.taz.features.files.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.zero7goat.taz.core.ui.TazMenu
import com.zero7goat.taz.features.files.domain.formatFileSize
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
 * A sound or video file, playing. Long recordings start where they were left, and the speed can be
 * changed.
 */
@Composable
internal fun MediaPlayerScreen(
    file: FileEntity,
    audioOnly: Boolean,
    resolveBlob: (FileEntity) -> File?,
    onClose: () -> Unit,
    /** False when coming back from the details: it waits for Play. */
    autoPlay: Boolean,
    tools: List<FileTool>,
    menu: @Composable () -> Unit
) {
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
    val keepPlace: (Int, Int) -> Unit = { at, duration ->
        val worth = duration > 3 * WORTH_REMEMBERING_MS && at > WORTH_REMEMBERING_MS && at < duration - WORTH_REMEMBERING_MS
        if (duration > 0) CoroutineScope(Dispatchers.IO).launch { prefs.setPlaybackPosition(file.id, at.takeIf { worth }) }
    }
    val loaded = source
    when {
        loaded == null -> Box(Modifier.fillMaxSize()) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
        loaded.first == null -> PlainFilePage(file, TazIcons.Music, "The stored copy of this file is missing, so it can't be played.", null, onClose, tools, menu)
        audioOnly -> AudioPage(file, loaded.first!!, loaded.second, autoPlay, keepPlace, onClose, tools, menu)
        else -> VideoPage(file, loaded.first!!, loaded.second, autoPlay, keepPlace, onClose, tools, menu)
    }
}

@Composable
private fun AudioPage(
    file: FileEntity,
    blob: File,
    leftAt: Int,
    autoPlay: Boolean,
    onLeave: (Int, Int) -> Unit,
    onClose: () -> Unit,
    tools: List<FileTool>,
    menu: @Composable () -> Unit
) {
    val playback = rememberAudioPlayback()
    var resumedAt by remember { mutableIntStateOf(leftAt) }
    LaunchedEffect(blob) { playback.load(file.id, blob, from = leftAt, start = autoPlay) }
    DisposableEffect(Unit) { onDispose { onLeave(playback.position, playback.duration) } }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        ViewerBar(file.displayName, formatFileSize(file.sizeBytes), onClose, Color.Transparent, menu)
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                Modifier.size(132.dp).background(scheme.primaryContainer, RoundedCornerShape(40.dp)),
                contentAlignment = Alignment.Center
            ) { Icon(TazIcons.Music, contentDescription = null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(56.dp)) }
            Text(
                file.displayName.substringBeforeLast('.').ifBlank { file.displayName },
                modifier = Modifier.padding(top = 24.dp),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (playback.failed) {
            Text(
                "This file can't be played here. Try opening it in another app.",
                modifier = Modifier.fillMaxWidth().padding(32.dp),
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        } else {
            PlayerControls(
                position = playback.position,
                duration = playback.duration,
                playing = playback.playing,
                speed = playback.speed,
                resumedAt = resumedAt,
                onStartOver = { resumedAt = 0; playback.seekTo(0); playback.play() },
                onToggle = playback::toggle,
                onSeek = { resumedAt = 0; playback.seekTo(it) },
                onSpeed = playback::changeSpeed,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
        ViewerTools(tools, Color.Transparent)
    }
}

@Composable
private fun VideoPage(
    file: FileEntity,
    blob: File,
    leftAt: Int,
    autoPlay: Boolean,
    onLeave: (Int, Int) -> Unit,
    onClose: () -> Unit,
    tools: List<FileTool>,
    menu: @Composable () -> Unit
) {
    var view by remember { mutableStateOf<VideoView?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(1f) }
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
    fun play() {
        if (position >= duration) { view?.seekTo(0); position = 0 }
        view?.start()
        playing = true
        applySpeed()
    }
    fun pause() { view?.pause(); playing = false }

    DarkStageBars()
    com.zero7goat.taz.core.ui.InUseWhile(playing)
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { if (playing) pause() }
    LaunchedEffect(playing) {
        while (playing) {
            view?.let { position = it.currentPosition }
            delay(250)
        }
    }
    // The controls step aside while the video plays.
    LaunchedEffect(playing, controls) {
        if (playing && controls) {
            delay(4_000)
            controls = false
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            onLeave(position, duration)
            player = null
            view?.stopPlayback()
        }
    }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (failed) {
                Text(
                    "This video can't be played here. Try opening it in another app.",
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp)
                )
            } else {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setOnPreparedListener { prepared ->
                                val first = player == null
                                player = prepared
                                duration = getDuration().coerceAtLeast(0)
                                if (first) {
                                    if (leftAt in 1 until duration) {
                                        position = leftAt
                                        resumedAt = leftAt
                                    }
                                    // Even when not playing yet, a first picture is shown.
                                    seekTo(position.coerceAtLeast(1))
                                    if (autoPlay) play()
                                } else {
                                    // Back from another app: the same place, waiting for Play.
                                    seekTo(position.coerceIn(1, duration.coerceAtLeast(1)))
                                }
                            }
                            setOnCompletionListener { playing = false; position = duration; controls = true }
                            setOnErrorListener { _, _, _ -> failed = true; controls = true; true }
                            setVideoPath(blob.absolutePath)
                            view = this
                        }
                    },
                    modifier = Modifier.align(Alignment.Center).fillMaxSize()
                )
            }
            Box(
                Modifier.fillMaxSize().clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClickLabel = if (controls) "Hide controls" else "Show controls"
                ) { controls = !controls }
            )
            AnimatedVisibility(visible = controls, enter = fadeIn(), exit = fadeOut()) {
                ViewerBar(file.displayName, formatFileSize(file.sizeBytes), onClose, Color.Black.copy(alpha = 0.55f), menu)
            }
            AnimatedVisibility(visible = controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                Column(Modifier.background(Color.Black.copy(alpha = 0.55f))) {
                    if (duration > 0 && !failed) {
                        PlayerControls(
                            position = position,
                            duration = duration,
                            playing = playing,
                            speed = speed,
                            resumedAt = resumedAt,
                            onStartOver = { resumedAt = 0; view?.seekTo(0); position = 0; play() },
                            onToggle = { if (playing) pause() else play() },
                            onSeek = { resumedAt = 0; position = it; view?.seekTo(it) },
                            onSpeed = { speed = it; applySpeed() },
                            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp)
                        )
                    }
                    ViewerTools(tools, Color.Transparent)
                }
            }
        }
    }
}

/** Where it is, ten seconds back, play, ten seconds on, and the speed. */
@Composable
internal fun PlayerControls(
    position: Int,
    duration: Int,
    playing: Boolean,
    speed: Float,
    resumedAt: Int,
    onStartOver: () -> Unit,
    onToggle: () -> Unit,
    onSeek: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var dragged by remember { mutableStateOf<Int?>(null) }
    var speedMenu by remember { mutableStateOf(false) }
    val shown = dragged ?: position
    Column(modifier.fillMaxWidth()) {
        if (resumedAt > 0) {
            TextButton(onClick = onStartOver, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Continuing from ${clockLabel(resumedAt)} · Start over", color = LocalContentColor.current)
            }
        }
        Slider(
            value = shown.coerceIn(0, duration.coerceAtLeast(1)).toFloat(),
            onValueChange = { dragged = it.toInt() },
            onValueChangeFinished = { dragged?.let(onSeek); dragged = null },
            valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
            enabled = duration > 0,
            modifier = Modifier.semantics { contentDescription = "Place in the recording" }
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Text(clockLabel(shown), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text(clockLabel(duration), style = MaterialTheme.typography.labelMedium)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Spacer(Modifier.width(64.dp))
            TextButton(onClick = { onSeek((position - SKIP_MS).coerceAtLeast(0)) }, enabled = duration > 0) {
                Text("−10 s", color = LocalContentColor.current)
            }
            FilledIconButton(onClick = onToggle, enabled = duration > 0, modifier = Modifier.padding(horizontal = 12.dp).size(64.dp)) {
                Icon(if (playing) TazIcons.Pause else TazIcons.Play, contentDescription = if (playing) "Pause" else "Play", modifier = Modifier.size(28.dp))
            }
            TextButton(onClick = { onSeek((position + SKIP_MS).coerceAtMost(duration)) }, enabled = duration > 0) {
                Text("+10 s", color = LocalContentColor.current)
            }
            Box(Modifier.width(64.dp), contentAlignment = Alignment.CenterEnd) {
                TextButton(onClick = { speedMenu = true }) { Text(speedLabel(speed), color = LocalContentColor.current, maxLines = 1) }
                TazMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                    Speeds.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(speedLabel(option)) },
                            leadingIcon = { if (option == speed) Icon(TazIcons.Check, null) },
                            onClick = { speedMenu = false; onSpeed(option) }
                        )
                    }
                }
            }
        }
    }
}

private const val SKIP_MS = 10_000

private fun speedLabel(speed: Float) = (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()) + "×"
