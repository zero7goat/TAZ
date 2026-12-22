package com.zero7goat.taz.core

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Requests that arrive from the home-screen shortcut. A request is only remembered, never acted on
 * here: the app shows the new note after TAZ is unlocked, so the app lock is never bypassed.
 * A request that nobody has acted on for [MAX_AGE_MS] (for example the phone was left on the lock
 * screen) is ignored, so it cannot fire at some unrelated later visit.
 */
object AppShortcuts {

    const val ACTION_NEW_NOTE = "com.zero7goat.taz.action.NEW_NOTE"
    const val ACTION_OPEN_CODES = "com.zero7goat.taz.action.OPEN_CODES"
    const val MAX_AGE_MS = 2 * 60 * 1000L

    // The time the shortcut was used (epoch ms), or 0 when there is no pending request.
    private val _newNoteRequestedAt = MutableStateFlow(0L)
    val newNoteRequestedAt: StateFlow<Long> = _newNoteRequestedAt.asStateFlow()

    /** True if [intent] is the "New note" shortcut. */
    fun isNewNote(intent: Intent?): Boolean = intent?.action == ACTION_NEW_NOTE

    fun requestNewNote(now: Long = System.currentTimeMillis()) {
        _newNoteRequestedAt.value = now
    }

    // Same idea for the widget's "2FA codes" button.
    private val _codesRequestedAt = MutableStateFlow(0L)
    val codesRequestedAt: StateFlow<Long> = _codesRequestedAt.asStateFlow()

    fun isOpenCodes(intent: Intent?): Boolean = intent?.action == ACTION_OPEN_CODES

    fun requestCodes(now: Long = System.currentTimeMillis()) {
        _codesRequestedAt.value = now
    }

    fun clearCodes() {
        _codesRequestedAt.value = 0L
    }

    // And for "Search" on the icon, and a note tapped in a home-screen widget.
    const val ACTION_SEARCH = "com.zero7goat.taz.action.SEARCH"
    const val ACTION_OPEN_NOTE = "com.zero7goat.taz.action.OPEN_NOTE"
    const val EXTRA_NOTE_ID = "note_id"

    /** A note to open, asked for at [at]. */
    data class OpenNote(val id: String, val at: Long)

    private val _searchRequestedAt = MutableStateFlow(0L)
    val searchRequestedAt: StateFlow<Long> = _searchRequestedAt.asStateFlow()

    private val _openNote = MutableStateFlow<OpenNote?>(null)
    val openNote: StateFlow<OpenNote?> = _openNote.asStateFlow()

    fun requestSearch(now: Long = System.currentTimeMillis()) {
        _searchRequestedAt.value = now
    }

    fun clearSearch() {
        _searchRequestedAt.value = 0L
    }

    fun requestOpenNote(id: String, now: Long = System.currentTimeMillis()) {
        _openNote.value = OpenNote(id, now)
    }

    fun clearOpenNote() {
        _openNote.value = null
    }

    /** Remembers what [intent] asks for, if it is one of these requests. */
    fun accept(intent: Intent?) {
        when (intent?.action) {
            ACTION_NEW_NOTE -> requestNewNote()
            ACTION_OPEN_CODES -> requestCodes()
            ACTION_SEARCH -> requestSearch()
            ACTION_OPEN_NOTE -> intent.getStringExtra(EXTRA_NOTE_ID)?.let { requestOpenNote(it) }
        }
    }

    /** Called once the request has been shown (or when it is no longer wanted). */
    fun clearNewNote() {
        _newNoteRequestedAt.value = 0L
    }

    /** True if a request made at [requestedAt] should still be shown at [now]. */
    fun isFresh(requestedAt: Long, now: Long): Boolean =
        requestedAt > 0L && now - requestedAt in 0..MAX_AGE_MS
}
