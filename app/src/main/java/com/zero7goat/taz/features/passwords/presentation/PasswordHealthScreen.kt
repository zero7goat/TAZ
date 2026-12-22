package com.zero7goat.taz.features.passwords.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zero7goat.taz.core.ui.CardPanel
import com.zero7goat.taz.core.ui.CardPlace
import com.zero7goat.taz.core.ui.CardRow
import com.zero7goat.taz.core.ui.IconBadge
import com.zero7goat.taz.core.ui.PageSpacing
import com.zero7goat.taz.core.ui.RowBadge
import com.zero7goat.taz.core.ui.SubPageBar
import com.zero7goat.taz.core.ui.softBadge
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.zero7goat.taz.core.ui.EmptyState
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.passwords.domain.HealthEntry
import com.zero7goat.taz.features.passwords.domain.HealthReport
import com.zero7goat.taz.features.passwords.domain.ReusedGroup
import com.zero7goat.taz.features.passwords.domain.PasswordHealth

/**
 * Shows which logins have weak or reused passwords, or passwords that have not changed for a year.
 * The check runs entirely on this device. Tapping a login opens it so the password can be changed.
 */
@Composable
fun PasswordHealthScreen(
    onClose: () -> Unit,
    onOpenLogin: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel: PasswordHealthViewModel =
        viewModel(factory = PasswordHealthViewModel.factory(LocalContext.current.applicationContext))
    val state by viewModel.state.collectAsStateWithLifecycle()

    // Logins may have been edited since the last visit, so check again every time this opens.
    LaunchedEffect(Unit) { viewModel.refresh() }
    BackHandler(onBack = onClose)

    Column(modifier = modifier.systemBarsPadding()) {
        SubPageBar("Password health", onClose)

        when (val current = state) {
            HealthState.Loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            HealthState.Failed -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = TazIcons.Lock,
                    title = "Couldn't run the check",
                    message = "Your logins could not be read. Nothing was changed.",
                    actionLabel = "Try again",
                    onAction = viewModel::refresh
                )
            }
            is HealthState.Ready -> ReportContent(
                report = current.report,
                onOpenLogin = onOpenLogin,
                modifier = Modifier.weight(1f),
                onMerge = { group -> viewModel.merge(group) { } }
            )
        }
    }
}

@Composable
private fun ReportContent(
    report: HealthReport,
    onOpenLogin: (String) -> Unit,
    modifier: Modifier = Modifier,
    onMerge: (ReusedGroup) -> Unit = {}
) {
    if (report.checked == 0 && report.unreadable == 0) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            EmptyState(
                icon = TazIcons.Lock,
                title = "No logins to check",
                message = "Add some logins and TAZ will tell you which passwords are weak, reused or old."
            )
        }
        return
    }

    LazyColumn(modifier = modifier.fillMaxSize(), contentPadding = PaddingValues(start = PageSpacing.edge, end = PageSpacing.edge, bottom = 32.dp)) {
        item(key = "summary") {
            CardPanel(Modifier.padding(top = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(
                        if (report.isAllGood) TazIcons.Check else TazIcons.Shield, size = 44.dp,
                        container = MaterialTheme.colorScheme.primaryContainer, tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(
                            text = if (report.isAllGood) "No problems found" else if (report.issueCount == 1) "1 thing to look at" else "${report.issueCount} things to look at",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Checked ${report.checked} login${if (report.checked == 1) "" else "s"}, only on this device.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                if (report.unreadable > 0) {
                    Text(
                        text = if (report.unreadable == 1) "1 login could not be decrypted and was not checked."
                        else "${report.unreadable} logins could not be decrypted and were not checked.",
                        modifier = Modifier.padding(top = 12.dp),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        if (report.weak.isNotEmpty()) {
            item { SectionHeader("Weak passwords", "Short, common or easy to guess", report.weak.size) }
            entryRows(report.weak, onOpenLogin)
        }
        if (report.leaked.isNotEmpty()) {
            item { SectionHeader("Commonly leaked", "In published password leaks, or close to one that is", report.leaked.size) }
            entryRows(report.leaked, onOpenLogin)
        }
        if (report.reused.isNotEmpty()) {
            item { SectionHeader("Reused passwords", "Each card shares one password", report.reusedLoginCount) }
            report.reused.forEachIndexed { index, group ->
                if (index > 0) item { Spacer(Modifier.height(10.dp)) }
                entryRows(group.logins, onOpenLogin)
            }
        }
        if (report.duplicates.isNotEmpty()) {
            item { SectionHeader("Duplicate logins", "Same site and username saved more than once", report.duplicates.sumOf { it.logins.size }) }
            report.duplicates.forEach { group ->
                entryRows(group.logins, onOpenLogin)
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { onMerge(group) }) { Text("Merge these ${group.logins.size}") }
                    }
                }
            }
        }
        if (report.old.isNotEmpty()) {
            item { SectionHeader("Not changed in a year", "Last edited over ${PasswordHealth.OLD_AFTER_DAYS} days ago", report.old.size) }
            entryRows(report.old, onOpenLogin)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.entryRows(entries: List<HealthEntry>, onOpenLogin: (String) -> Unit) {
    itemsIndexed(entries, contentType = { _, _ -> "entry" }) { index, entry ->
        val name = entry.serviceName.ifBlank { "Untitled" }
        CardRow(
            title = name,
            place = CardPlace.of(index, entries.size),
            leading = {
                val (container, content) = softBadge(name)
                RowBadge(container, content, text = initialOf(name))
            },
            onClick = { onOpenLogin(entry.id) }
        )
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String, count: Int) {
    Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 24.dp, bottom = 8.dp)) {
        Text(
            text = "$title · $count",
            modifier = Modifier.semantics { heading() },
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall
        )
        Text(text = subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}
