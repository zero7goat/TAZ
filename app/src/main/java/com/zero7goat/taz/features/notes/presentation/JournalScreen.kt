package com.zero7goat.taz.features.notes.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zero7goat.taz.ui.theme.AccentButton
import com.zero7goat.taz.core.ui.CardPanel
import com.zero7goat.taz.core.ui.CardPlace
import com.zero7goat.taz.core.ui.PageSpacing
import com.zero7goat.taz.core.ui.SubPageBar
import com.zero7goat.taz.core.ui.cardSlice
import com.zero7goat.taz.core.ui.FolderLockGate
import com.zero7goat.taz.core.ui.LocalSnackbar
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.notes.domain.Journal
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import kotlinx.coroutines.launch

/**
 * The journal: a month at a time, with a mark on every day that has an entry. Entries are normal
 * notes in the Journal folder, so they are searched, locked, backed up and shared like any note.
 */
@Composable
fun JournalScreen(viewModel: NotesViewModel, onOpenNote: (String) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onClose)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val notes by viewModel.allNotes.collectAsStateWithLifecycle(emptyMap())
    val today = LocalDate.now()
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val month = YearMonth.parse(monthText)
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val open: (LocalDate) -> Unit = { day ->
        viewModel.openJournal(day) { id, restored ->
            onOpenNote(id)
            if (restored) scope.launch { snackbar?.showSnackbar("This entry was in the trash. It is back now.") }
        }
    }
    // The folder can have its own lock; the journal then asks for the passcode like the folder does.
    val folder = state.allFolders.firstOrNull { it.parentId == null && it.name.equals(Journal.FOLDER, ignoreCase = true) }

    Column(modifier.fillMaxSize().systemBarsPadding()) {
        SubPageBar("Journal", onClose)
        if (state.isLoading) return@Column
        FolderLockGate(state.allFolders, folder?.id) {
            val entries = remember(notes, monthText) {
                (1..month.lengthOfMonth()).map { month.atDay(it) }.mapNotNull { day -> notes[Journal.idFor(day)]?.let { day to it } }
            }
            val written = entries.mapTo(HashSet()) { it.first }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = PageSpacing.edge)) {
                CardPanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        month.format(DateTimeFormatter.ofPattern("LLLL yyyy")),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { monthText = month.minusMonths(1).toString() }) { Icon(TazIcons.ChevronLeft, contentDescription = "Previous month") }
                    IconButton(onClick = { monthText = month.plusMonths(1).toString() }, enabled = month < YearMonth.from(today)) {
                        Icon(TazIcons.ChevronRight, contentDescription = "Next month")
                    }
                }
                MonthGrid(month, today, written, open)
                }
                Spacer(Modifier.height(16.dp))
                if (month == YearMonth.from(today)) {
                    AccentButton(onClick = { open(today) }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (today in written) "Open today's entry" else "Write today's entry")
                    }
                    Spacer(Modifier.height(16.dp))
                }
                val newestFirst = remember(entries) { entries.asReversed() }
                newestFirst.forEachIndexed { index, (day, note) ->
                    Row(Modifier.fillMaxWidth().cardSlice(CardPlace.of(index, newestFirst.size)).clickable { open(day) }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 16.dp))
                        Text(
                            if (note.isLocked) "Locked note"
                            else note.body.lineSequence().firstOrNull { it.isNotBlank() }?.let { plainInline(it.trimStart('#', ' ')).text } ?: note.title,
                            style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun MonthGrid(month: YearMonth, today: LocalDate, written: Set<LocalDate>, onOpen: (LocalDate) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val firstDay = WeekFields.of(locale).firstDayOfWeek
    val lead = (month.atDay(1).dayOfWeek.value - firstDay.value + 7) % 7
    Row(Modifier.fillMaxWidth()) {
        (0L..6L).forEach { offset ->
            Text(
                firstDay.plus(offset).getDisplayName(TextStyle.NARROW_STANDALONE, locale),
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant
            )
        }
    }
    val cells = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    cells.chunked(7).forEach { week ->
        Row(Modifier.fillMaxWidth()) {
            week.forEach { day ->
                if (day == null) {
                    Spacer(Modifier.weight(1f))
                } else {
                    val has = day in written
                    val future = day.isAfter(today)
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(if (has) scheme.primaryContainer else Color.Transparent)
                            .then(if (day == today) Modifier.border(1.5.dp, scheme.primary, CircleShape) else Modifier)
                            .clickable(enabled = !future) { onOpen(day) }
                            .semantics { contentDescription = journalTitle(day) + if (has) ", written" else "" },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            day.dayOfMonth.toString(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (has) FontWeight.SemiBold else null,
                            color = when {
                                has -> scheme.onPrimaryContainer
                                future -> scheme.onSurface.copy(alpha = 0.35f)
                                else -> scheme.onSurface
                            }
                        )
                    }
                }
            }
            repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
