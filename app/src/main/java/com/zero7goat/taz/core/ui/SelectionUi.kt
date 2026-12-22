@file:OptIn(ExperimentalFoundationApi::class)

package com.zero7goat.taz.core.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zero7goat.taz.core.database.FolderEntity

/**
 * Lists, selection and the toolbar shared by Notes, Passwords and Files, so the three screens
 * look and behave the same way.
 *
 * Selection works like other Android apps: long-press an item to start selecting, tap to add or
 * remove items, and use the bar at the top for the selected items. Tapping an item outside
 * selection mode opens it.
 */

/** One extra action in the selection bar's overflow menu. */
class SelectionAction(val label: String, val enabled: Boolean = true, val onClick: () -> Unit)

/** Opens the vault-wide search. Provided by the app shell; null where search is not offered. */
val LocalOpenSearch = staticCompositionLocalOf<(() -> Unit)?> { null }

/** The round check shown in front of each item while selecting. */
@Composable
internal fun SelectionMark(selected: Boolean, modifier: Modifier) {
    Box(
        modifier = modifier
            .size(24.dp)
            .then(
                if (selected) {
                    Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
                } else {
                    Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(visible = selected, enter = scaleIn(tween(120)), exit = scaleOut(tween(90))) {
            Icon(
                imageVector = TazIcons.Check,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onPrimary
            )
        }
    }
}

/** A small trailing status icon in a row (pinned, favorite). */
@Composable
fun RowStatusIcon(icon: ImageVector, description: String) {
    Icon(
        imageVector = icon,
        contentDescription = description,
        modifier = Modifier
            .padding(start = 10.dp)
            .size(16.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/**
 * Keeps a selection limited to items that are still on screen: when the list changes (search,
 * filter, another folder, an item deleted elsewhere) anything no longer visible drops out.
 */
fun Set<String>.keepVisible(visibleIds: Collection<String>): Set<String> {
    if (isEmpty()) return this
    val visible = visibleIds.toHashSet()
    return if (all { it in visible }) this else filterTo(LinkedHashSet()) { it in visible }
}

/** The selected item ids, kept across rotation and process recreation (ids only, never content). */
@Composable
fun rememberSelection(): MutableState<Set<String>> =
    rememberSaveable(
        saver = Saver<MutableState<Set<String>>, ArrayList<String>>(
            save = { ArrayList(it.value) },
            restore = { mutableStateOf(it.toSet()) }
        )
    ) { mutableStateOf(emptySet()) }
