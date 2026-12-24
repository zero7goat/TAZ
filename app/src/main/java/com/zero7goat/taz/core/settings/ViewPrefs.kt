package com.zero7goat.taz.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

// DO NOT RENAME: the 2.1 view options live in filesDir/datastore/taz_view.preferences_pb.
private val Context.viewPreferences: DataStore<Preferences> by preferencesDataStore(name = "taz_view")

/** The three list pages. [key] is stored and must never change. */
enum class ListPage(val key: String) { NOTES("notes"), PASSWORDS("passwords"), FILES("files") }

/** Order of notes and logins. Files have their own, richer sort (FileSort). [key] is stored. */
enum class ItemSort(val key: String, val label: String, val short: String) {
    RECENT("recent", "Recently changed", "Edited"),
    NAME("name", "Name", "Name"),
    CREATED("created", "Date created", "Created");

    companion object {
        fun fromKey(key: String?, fallback: ItemSort) = entries.firstOrNull { it.key == key } ?: fallback
    }
}

/**
 * How a list page looks: list or grid, the sort order and whether tags show in the list.
 * Only layout choices, never content, so they are kept out of backups and need no encryption.
 */
data class ViewOptions(
    val grid: Boolean = false,
    /** A stored sort key ([ItemSort.key] or a FileSort name), or empty for the page's default. */
    val sort: String = "",
    val showTags: Boolean = false
)

class ViewPrefs(context: Context) {
    private val store = context.applicationContext.viewPreferences

    /** The last options read for [page] in this process, so a page redraws in its own layout at once. */
    fun lastKnown(page: ListPage): ViewOptions = cache[page] ?: ViewOptions()

    fun options(page: ListPage): Flow<ViewOptions> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            ViewOptions(
                grid = prefs[gridKey(page)] ?: false,
                sort = prefs[sortKey(page)] ?: "",
                showTags = prefs[tagsKey(page)] ?: false
            )
        }
        .onEach { cache[page] = it }
        .distinctUntilChanged()

    suspend fun setGrid(page: ListPage, grid: Boolean) {
        store.edit { it[gridKey(page)] = grid }
    }

    suspend fun setSort(page: ListPage, sort: String) {
        store.edit { it[sortKey(page)] = sort }
    }

    suspend fun setShowTags(page: ListPage, show: Boolean) {
        store.edit { it[tagsKey(page)] = show }
    }

    private companion object {
        val cache = java.util.concurrent.ConcurrentHashMap<ListPage, ViewOptions>()
    }

    private fun gridKey(page: ListPage) = booleanPreferencesKey("${page.key}_grid")
    private fun sortKey(page: ListPage) = stringPreferencesKey("${page.key}_sort")
    private fun tagsKey(page: ListPage) = booleanPreferencesKey("${page.key}_tags")
}
