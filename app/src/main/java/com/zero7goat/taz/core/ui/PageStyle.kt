package com.zero7goat.taz.core.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.database.FolderTree
import com.zero7goat.taz.core.database.FolderEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

// ---------- folders as tiles ----------

private val TileShape = RoundedCornerShape(PageSpacing.cardRadius)

/**
 * The folders of the open level as one row of small tiles, so a few folders never push the items
 * off the screen. [count] is how many items and subfolders each holds. A long-press offers New
 * subfolder, Rename, Move and Delete.
 */
fun LazyGridScope.folderStrip(
    folders: List<FolderEntity>,
    enabled: Boolean,
    count: (FolderEntity) -> Int,
    actions: FolderActions
) {
    item(key = "folder-strip", span = { GridItemSpan(maxLineSpan) }, contentType = "folder-strip") {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(folders, key = { it.id }, contentType = { "folder" }) { folder ->
                FolderTile(folder, count(folder), enabled, actions)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderTile(folder: FolderEntity, count: Int, enabled: Boolean, actions: FolderActions) {
    var menuOpen by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val look = lookColors(folder.color)
    val picked = ItemLooks.iconVector(folder.icon)
    Box(modifier = if (enabled) Modifier else Modifier.alpha(0.45f)) {
        Column(
            modifier = Modifier
                .width(124.dp)
                .clip(TileShape)
                .background(look?.first ?: scheme.surface)
                .combinedClickable(
                    enabled = enabled,
                    onClick = { actions.onOpen(folder) },
                    onLongClick = { menuOpen = true },
                    onLongClickLabel = "Folder options"
                )
                .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    picked ?: TazIcons.Folder,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = look?.second ?: scheme.primary
                )
                Spacer(Modifier.weight(1f))
                if (folder.isLocked) {
                    Icon(TazIcons.Lock, "Locked folder", modifier = Modifier.size(15.dp), tint = look?.second ?: scheme.onSurfaceVariant)
                }
            }
            Text(
                text = folder.name,
                modifier = Modifier.padding(top = 10.dp),
                color = look?.second ?: scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = if (count == 0) "Empty" else count.toString(),
                color = look?.second ?: scheme.onSurfaceVariant,
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall
            )
        }
        TazMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(text = { Text("Open") }, leadingIcon = { Icon(TazIcons.Folder, null) }, onClick = { menuOpen = false; actions.onOpen(folder) })
            DropdownMenuItem(text = { Text("New subfolder") }, leadingIcon = { Icon(TazIcons.FolderPlus, null) }, onClick = { menuOpen = false; actions.onNewSubfolder(folder) })
            DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(TazIcons.Edit, null) }, onClick = { menuOpen = false; actions.onRename(folder) })
            DropdownMenuItem(text = { Text("Move") }, leadingIcon = { Icon(TazIcons.FolderMove, null) }, onClick = { menuOpen = false; actions.onMove(folder) })
            if (actions.onChangeLook != null) {
                DropdownMenuItem(text = { Text("Icon and colour") }, leadingIcon = { Icon(TazIcons.Palette, null) }, onClick = { menuOpen = false; actions.onChangeLook.invoke(folder) })
            }
            if (actions.onToggleLock != null) {
                DropdownMenuItem(
                    text = { Text(if (folder.isLocked) "Remove lock" else "Lock folder") },
                    leadingIcon = { Icon(TazIcons.Lock, null) },
                    onClick = { menuOpen = false; actions.onToggleLock?.invoke(folder) }
                )
            }
            DropdownMenuItem(text = { Text("Delete folder") }, leadingIcon = { Icon(TazIcons.Trash, null) }, onClick = { menuOpen = false; actions.onDelete(folder) })
        }
    }
}

// ---------- row details ----------

/** A short time or date at the end of a row ("10:42", "Yesterday", "3 Dec"). */
@Composable
fun RowMeta(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 10.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        style = MaterialTheme.typography.labelMedium
    )
}

/** A small round dot in a note's colour, in front of its title. */
@Composable
fun ColorDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(9.dp).background(color, CircleShape))
}

/** A soft, coloured badge background and its text colour. Picked by [seed], so a name keeps its colour. */
@Composable
fun softBadge(seed: String): Pair<Color, Color> {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val hue = BadgeHues[(seed.trim().lowercase().hashCode() and Int.MAX_VALUE) % BadgeHues.size]
    return if (dark) hue.darkFill to hue.darkText else hue.lightFill to hue.lightText
}

private class BadgeHue(val lightFill: Color, val lightText: Color, val darkFill: Color, val darkText: Color)

private val BadgeHues = listOf(
    BadgeHue(Color(0xFFEEEDFE), Color(0xFF3C3489), Color(0xFF2E2A5E), Color(0xFFCECBF6)), // violet
    BadgeHue(Color(0xFFE1F5EE), Color(0xFF085041), Color(0xFF173B33), Color(0xFF9FE1CB)), // teal
    BadgeHue(Color(0xFFFAECE7), Color(0xFF712B13), Color(0xFF4A2418), Color(0xFFF5C4B3)), // coral
    BadgeHue(Color(0xFFFBEAF0), Color(0xFF72243E), Color(0xFF4B1F2E), Color(0xFFF4C0D1)), // pink
    BadgeHue(Color(0xFFE6F1FB), Color(0xFF0C447C), Color(0xFF1A3350), Color(0xFFB5D4F4)), // blue
    BadgeHue(Color(0xFFEAF3DE), Color(0xFF27500A), Color(0xFF26391A), Color(0xFFC0DD97)), // green
    BadgeHue(Color(0xFFFAEEDA), Color(0xFF633806), Color(0xFF45301A), Color(0xFFFAC775))  // amber
)

// ---------- dates ----------

/** Pure date helpers for list pages. [now] and [zone] are parameters so tests are exact. */
object ListDates {
    /** The group a time falls in: "Today", "Yesterday", "Previous 7 days", "Earlier this year" or the year. */
    fun section(millis: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val day = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(day, today)
        return when {
            days <= 0L -> "Today"
            days == 1L -> "Yesterday"
            days < 7L -> "Previous 7 days"
            day.year == today.year -> "Earlier this year"
            else -> day.year.toString()
        }
    }

    /** A short label for a row: the time today, "Yesterday", the weekday this week, else the date. */
    fun short(millis: Long, now: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val time = Instant.ofEpochMilli(millis).atZone(zone)
        val day: LocalDate = time.toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(day, today)
        return when {
            days <= 0L -> time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
            days == 1L -> "Yesterday"
            days < 7L -> time.format(DateTimeFormatter.ofPattern("EEE", locale))
            day.year == today.year -> time.format(DateTimeFormatter.ofPattern("d MMM", locale))
            else -> time.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale))
        }
    }
}

/** The current time for "Today" and "Yesterday", read again whenever the page comes back to the front. */
@Composable
fun rememberListNow(key: Any?): Long {
    var resumed by remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        resumed = System.currentTimeMillis()
        onPauseOrDispose { }
    }
    return remember(key, resumed) { System.currentTimeMillis() }
}

/** Folder paths for rows, each worked out once per folder instead of once per row. */
@Composable
fun rememberFolderLabels(folders: List<FolderEntity>, rootLabel: String): (String?) -> String {
    val known = remember(folders, rootLabel) { HashMap<String?, String>() }
    return remember(known) { { id -> known.getOrPut(id) { folderPathLabel(folders, id, rootLabel) } } }
}

/** How many items and subfolders each shown folder holds. */
@Composable
fun rememberFolderCounts(shown: List<FolderEntity>, all: List<FolderEntity>, itemsByFolder: Map<String?, Int>): Map<String, Int> =
    remember(shown, all, itemsByFolder) { shown.associate { it.id to FolderTree.entryCount(all, it.id, itemsByFolder) } }
