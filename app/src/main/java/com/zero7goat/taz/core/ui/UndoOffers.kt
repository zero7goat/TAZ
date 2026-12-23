package com.zero7goat.taz.core.ui

import android.os.SystemClock
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Something that was just done and can be taken back. */
class UndoOffer(
    val message: String,
    /** Done while closing a page: shown on the list behind it, not on the page that is going away. */
    val onList: Boolean,
    val undo: () -> Unit
) {
    val at: Long = SystemClock.elapsedRealtime()
}

/**
 * The last thing that can be undone, wherever it was done (a list, a dialog, an open file). Shown
 * once, by the page that is on screen, and only while it is still fresh.
 */
object UndoOffers {
    private const val FRESH_MS = 10_000L
    private val _latest = MutableStateFlow<UndoOffer?>(null)
    val latest: StateFlow<UndoOffer?> = _latest.asStateFlow()

    fun offer(message: String, onList: Boolean = false, undo: () -> Unit) {
        _latest.value = UndoOffer(message, onList, undo)
    }

    /** True for the first page that asks: it shows the offer. */
    fun claim(offer: UndoOffer): Boolean =
        _latest.compareAndSet(offer, null) && SystemClock.elapsedRealtime() - offer.at < FRESH_MS

    /** Forgets the offer (TAZ locked: its message may name something private). */
    fun clear() {
        _latest.value = null
    }
}

/** Shows offers in [host]. [isList] is true for the pages with the tabs, which outlive an open item. */
@Composable
fun ShowUndoOffers(host: SnackbarHostState, isList: Boolean) {
    val offer by UndoOffers.latest.collectAsStateWithLifecycle()
    // Its own scope: the message must not be cut off when the offer is taken off the shelf.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(offer) {
        val current = offer ?: return@LaunchedEffect
        if (current.onList && !isList) return@LaunchedEffect
        if (UndoOffers.claim(current)) scope.showUndo(host, current.message, current.undo)
    }
}

/** "Name" in quotes, short enough for one line. */
fun quoted(name: String, empty: String = "Untitled"): String =
    name.trim().ifEmpty { return empty }.let { "\"" + (if (it.length > 28) it.take(27).trimEnd() + "…" else it) + "\"" }
