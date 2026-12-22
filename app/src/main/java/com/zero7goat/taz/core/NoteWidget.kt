package com.zero7goat.taz.core

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.text.SpannableString
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.core.net.toUri
import com.zero7goat.taz.R
import com.zero7goat.taz.TazActivity
import com.zero7goat.taz.core.database.FolderModule
import com.zero7goat.taz.core.database.FolderTree
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.security.LockState
import com.zero7goat.taz.core.security.VaultMode
import com.zero7goat.taz.core.settings.FeaturePrefs
import com.zero7goat.taz.features.notes.data.NoteEntity
import com.zero7goat.taz.features.notes.data.NoteRepository
import com.zero7goat.taz.features.notes.domain.Checklists
import com.zero7goat.taz.features.notes.domain.WidgetRow
import com.zero7goat.taz.features.notes.domain.WidgetRows
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A home-screen widget with one note the user picked, whose checklist can be ticked there. The
 * user chose to have it readable while TAZ is locked, so it only ever shows notes without a lock of
 * their own that are not in a locked folder. Opening the decoy vault or erasing TAZ empties it.
 */
class NoteWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = async(context) { refresh(it) }

    override fun onDeleted(context: Context, ids: IntArray) = async(context) { FeaturePrefs(it).setWidgetNote(ids.toList(), null) }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TICK) return super.onReceive(context, intent)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val line = intent.getIntExtra(EXTRA_LINE, -1)
        val source = intent.getStringExtra(EXTRA_SOURCE) ?: return
        async(context) { tick(it, widgetId, line, source) }
    }

    private fun async(context: Context, block: suspend (Context) -> Unit) {
        val pending = goAsync()
        val app = context.applicationContext
        scope.launch {
            try {
                block(app)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The widget keeps what it showed; the next change tries again.
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private const val ACTION_TICK = "com.zero7goat.taz.action.WIDGET_TICK"
        private const val EXTRA_LINE = "line"
        private const val EXTRA_SOURCE = "source"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val ticking = Mutex()
        private var watching = false

        private val _changed = MutableSharedFlow<String>(extraBufferCapacity = 8)

        /** Ids of notes changed from the home screen, so an open editor can catch up. */
        val changed = _changed.asSharedFlow()

        /** The note with [id] if a widget may show it: not locked, not in a locked folder, not in the trash. */
        suspend fun showable(context: Context, id: String): NoteEntity? {
            val database = TazDatabase.getInstance(context)
            val note = database.noteDao().getById(id) ?: return null
            if (note.deletedAt != null || note.isLocked) return null
            val folders = database.folderDao().getByModule(FolderModule.NOTES.name)
            return note.takeIf { FolderTree.lockedBy(folders, it.folderId) { false } == null }
        }

        /** What the widget [widgetId] shows, or null when it has no note it may show. */
        internal suspend fun noteFor(context: Context, widgetId: Int): NoteEntity? {
            if (VaultMode.isDecoy) return null
            val settings = FeaturePrefs(context).current()
            if (settings.widgetsHidden) return null
            return settings.widgetNotes[widgetId]?.let { showable(context, it) }
        }

        /** Keeps every note widget up to date for as long as TAZ runs. Safe to call again. */
        @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
        @Synchronized
        fun watch(context: Context) {
            if (watching) return
            watching = true
            val app = context.applicationContext
            scope.launch {
                VaultMode.generation
                    .flatMapLatest {
                        if (VaultMode.isDecoy) emptyFlow()
                        else TazDatabase.getInstance(app).invalidationTracker.createFlow("notes", "folders")
                    }
                    .debounce(600)
                    .collect { quietly { refresh(app) } }
            }
            scope.launch {
                // Remembered on disk: after the decoy vault, only a real unlock brings the notes back.
                AppContainer.lockManager(app).state.collect { state ->
                    if (state == LockState.Unlocked) quietly {
                        val prefs = FeaturePrefs(app)
                        if (prefs.current().widgetsHidden != VaultMode.isDecoy) {
                            prefs.setWidgetsHidden(VaultMode.isDecoy)
                            refresh(app)
                        }
                    }
                }
            }
        }

        private suspend fun quietly(block: suspend () -> Unit) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A closed database while erasing, or no launcher: nothing to update.
            }
        }

        private fun ids(context: Context, manager: AppWidgetManager): IntArray =
            manager.getAppWidgetIds(ComponentName(context, NoteWidget::class.java))

        suspend fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            ids(context, manager).forEach { id -> show(context, manager, id, noteFor(context, id)) }
        }

        /** Empties every note widget at once, without reading anything. For erasing TAZ. */
        fun clear(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            ids(context, manager).forEach { show(context, manager, it, null) }
        }

        @Suppress("DEPRECATION") // The replacements need Android 12 or later.
        private fun show(context: Context, manager: AppWidgetManager, widgetId: Int, note: NoteEntity?) {
            val views = RemoteViews(context.packageName, R.layout.widget_note)
            val unique = "taz-widget://note/$widgetId".toUri()
            val choose = PendingIntent.getActivity(
                context, widgetId,
                Intent(context, NoteWidgetSetupActivity::class.java).setData(unique).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setViewVisibility(R.id.widget_note_empty, if (note == null) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_note_content, if (note == null) View.GONE else View.VISIBLE)
            views.setOnClickPendingIntent(R.id.widget_note_empty, choose)
            if (note != null) {
                views.setTextViewText(R.id.widget_note_title, note.title.ifBlank { "Note" })
                views.setOnClickPendingIntent(
                    R.id.widget_note_title,
                    PendingIntent.getActivity(
                        context, widgetId,
                        Intent(context, TazActivity::class.java).setAction(AppShortcuts.ACTION_OPEN_NOTE).setData(unique)
                            .putExtra(AppShortcuts.EXTRA_NOTE_ID, note.id)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                )
                views.setRemoteAdapter(
                    R.id.widget_note_list,
                    Intent(context, NoteWidgetRowsService::class.java).setData(unique).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                )
                // Mutable because each row fills in its line; explicit, so it only reaches this class.
                views.setPendingIntentTemplate(
                    R.id.widget_note_list,
                    PendingIntent.getBroadcast(
                        context, widgetId,
                        Intent(context, NoteWidget::class.java).setAction(ACTION_TICK).setData(unique).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
                        PendingIntent.FLAG_UPDATE_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    )
                )
            }
            manager.updateAppWidget(widgetId, views)
            manager.notifyAppWidgetViewDataChanged(widgetId, R.id.widget_note_list)
        }

        internal fun tickIntent(row: WidgetRow): Intent = Intent().putExtra(EXTRA_LINE, row.line).putExtra(EXTRA_SOURCE, row.source)

        private suspend fun tick(context: Context, widgetId: Int, line: Int, source: String) = ticking.withLock {
            val note = noteFor(context, widgetId)
            // Only if that line still says what the widget showed; otherwise just show the note as it is now.
            if (note != null && note.body.split('\n').getOrNull(line) == source) {
                val body = Checklists.toggle(note.body, line, FeaturePrefs(context).current().tickedToBottom)
                val database = TazDatabase.getInstance(context)
                NoteRepository(database.noteDao(), history = database.noteHistoryDao()).save(note.copy(body = body))
                _changed.tryEmit(note.id)
            }
            refresh(context)
        }
    }
}

/** Gives the launcher the lines of the note, one row each. */
class NoteWidgetRowsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Rows(applicationContext, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0))

    private class Rows(private val context: Context, private val widgetId: Int) : RemoteViewsFactory {
        private var rows: List<WidgetRow> = emptyList()

        override fun onCreate() = Unit
        override fun onDestroy() = Unit

        // Called on a background (binder) thread, where waiting is expected.
        override fun onDataSetChanged() {
            rows = try {
                runBlocking { NoteWidget.noteFor(context, widgetId) }?.let { WidgetRows.of(it.body) }.orEmpty()
            } catch (e: Exception) {
                emptyList()
            }
        }

        override fun getViewAt(position: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_note_row)
            val row = rows.getOrNull(position) ?: return views
            val done = row.kind == WidgetRow.Kind.DONE_TASK
            val task = done || row.kind == WidgetRow.Kind.OPEN_TASK
            val text = SpannableString(row.text)
            if (done) text.setSpan(StrikethroughSpan(), 0, text.length, 0)
            if (row.kind == WidgetRow.Kind.HEADING) text.setSpan(StyleSpan(Typeface.BOLD), 0, text.length, 0)
            views.setTextViewText(R.id.widget_row_text, text)
            views.setInt(R.id.widget_row_text, "setTextColor", if (done) 0x99FFFFFF.toInt() else 0xFFFFFFFF.toInt())
            views.setViewVisibility(R.id.widget_row_box, if (task) View.VISIBLE else View.GONE)
            if (task) {
                views.setImageViewResource(R.id.widget_row_box, if (done) R.drawable.ic_widget_box_checked else R.drawable.ic_widget_box)
                views.setContentDescription(R.id.widget_row_box, if (done) "Done" else "To do")
                views.setOnClickFillInIntent(R.id.widget_row, NoteWidget.tickIntent(row))
            }
            return views
        }

        override fun getCount(): Int = rows.size
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount(): Int = 1
        override fun getItemId(position: Int): Long = position.toLong()
        override fun hasStableIds(): Boolean = false
    }
}
