package com.zero7goat.taz.features.files.presentation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.io.File
import kotlinx.coroutines.delay

/**
 * Plays one sound at a time, without a page of its own: the audio page, the voice recorder and the
 * attachments of a note all use it. Other apps' sound pauses while it plays, and it stops when
 * TAZ is left.
 */
@Stable
class AudioPlayback(context: Context) {

    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null

    /** What is loaded (a file id, say), or null. */
    var key by mutableStateOf<String?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var position by mutableIntStateOf(0)
        private set
    var duration by mutableIntStateOf(0)
        private set
    var failed by mutableStateOf(false)
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    /** Loads [file] and, with [start], plays it from [from]. Anything playing before stops. */
    fun load(newKey: String, file: File, from: Int = 0, start: Boolean = true) {
        release()
        key = newKey
        val p = MediaPlayer()
        player = p
        try {
            p.setAudioAttributes(attributes)
            p.setDataSource(file.absolutePath)
            p.setOnPreparedListener {
                if (player !== p) return@setOnPreparedListener
                duration = p.duration.coerceAtLeast(0)
                if (from in 1 until duration) {
                    p.seekTo(from)
                    position = from
                }
                if (start) play()
            }
            p.setOnCompletionListener {
                playing = false
                position = duration
                dropFocus()
            }
            p.setOnErrorListener { _, _, _ -> fail(); true }
            p.prepareAsync()
        } catch (e: Exception) {
            fail()
        }
    }

    fun toggle() = if (playing) pause() else play()

    fun play() {
        val p = player ?: return
        if (duration <= 0 || !takeFocus()) return
        try {
            if (position >= duration) { p.seekTo(0); position = 0 }
            p.start()
            playing = true
            applySpeed()
        } catch (e: IllegalStateException) {
            fail()
        }
    }

    fun pause() {
        try {
            player?.takeIf { playing }?.pause()
        } catch (e: IllegalStateException) {
            // Already stopped.
        }
        playing = false
        dropFocus()
    }

    fun seekTo(ms: Int) {
        val to = ms.coerceIn(0, duration)
        try {
            player?.takeIf { duration > 0 }?.seekTo(to)
            position = to
        } catch (e: IllegalStateException) {
            fail()
        }
    }

    fun skip(ms: Int) = seekTo(position + ms)

    fun changeSpeed(value: Float) {
        speed = value
        applySpeed()
    }

    private fun applySpeed() {
        val p = player ?: return
        // Setting it while paused would start playback on some phones.
        if (!playing) return
        try {
            p.playbackParams = p.playbackParams.setSpeed(speed)
        } catch (e: Exception) {
            speed = 1f // this file can't be played at another speed
        }
    }

    internal fun readPosition() {
        try {
            if (playing) player?.let { position = it.currentPosition }
        } catch (e: IllegalStateException) {
            // Between two files.
        }
    }

    private fun fail() {
        playing = false
        failed = true
        dropFocus()
    }

    fun release() {
        dropFocus()
        player?.release()
        player = null
        key = null
        playing = false
        failed = false
        position = 0
        duration = 0
    }

    private fun takeFocus(): Boolean {
        if (focus != null) return true
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause()
            }
            .build()
        val granted = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (granted) focus = request
        return granted
    }

    private fun dropFocus() {
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }

    private companion object {
        val attributes: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }
}

/** A player that lives as long as this part of the screen, and keeps TAZ open while it plays. */
@Composable
fun rememberAudioPlayback(): AudioPlayback {
    val context = LocalContext.current
    val playback = remember { AudioPlayback(context.applicationContext) }
    com.zero7goat.taz.core.ui.InUseWhile(playback.playing)
    LaunchedEffect(playback.playing) {
        while (playback.playing) {
            playback.readPosition()
            delay(100)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { playback.pause() }
    DisposableEffect(playback) { onDispose { playback.release() } }
    return playback
}

/** "0:07", "12:30" or "1:02:03". */
fun clockLabel(ms: Int): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
