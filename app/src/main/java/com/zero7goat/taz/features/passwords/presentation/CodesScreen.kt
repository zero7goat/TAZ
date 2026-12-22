package com.zero7goat.taz.features.passwords.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.style.TextOverflow
import com.zero7goat.taz.core.ui.CardPlace
import com.zero7goat.taz.core.ui.EmptyState
import com.zero7goat.taz.core.ui.LocalSnackbar
import com.zero7goat.taz.core.ui.PageSpacing
import com.zero7goat.taz.core.ui.RowTitle
import com.zero7goat.taz.core.ui.SubPageBar
import com.zero7goat.taz.core.ui.cardSlice
import kotlinx.coroutines.launch
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.fields.CustomField
import com.zero7goat.taz.core.fields.FieldType
import com.zero7goat.taz.core.security.ClipboardGuard
import com.zero7goat.taz.core.security.KeystoreFieldCipher
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.TotpCodeView
import com.zero7goat.taz.features.passwords.data.CredentialRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

private class CodeRow(val loginId: String, val name: String, val account: String, val field: CustomField)

/**
 * Every two-factor code in TAZ on one screen, like an authenticator app. Logins with their own
 * lock are left out (open them to see their code). Keys are decrypted only while this is shown.
 */
@Composable
fun CodesScreen(onClose: () -> Unit, onOpenLogin: (String) -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var rows by remember { mutableStateOf<List<CodeRow>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val database = TazDatabase.getInstance(context)
        // Read again whenever a login changes, so an edited or deleted code never stays on screen.
        database.credentialDao().observeListRows().collectLatest {
            try {
                rows = withContext(Dispatchers.Default) { readCodes(database) }
                failed = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            }
        }
    }
    Column(modifier.systemBarsPadding()) {
        SubPageBar("Two-factor codes", onClose)
        val list = rows
        when {
            failed -> Box(Modifier.fillMaxSize().padding(bottom = 64.dp), contentAlignment = Alignment.Center) {
                EmptyState(icon = TazIcons.Timer, title = "Codes can't be read", message = "Something went wrong reading your codes. Go back and open this page again.")
            }
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() -> Box(Modifier.fillMaxSize().padding(bottom = 64.dp), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = TazIcons.Timer,
                    title = "No two-factor codes yet",
                    message = "Open a login, add a field and choose \"Two-factor code\", or import them from Google Authenticator in Settings."
                )
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = PageSpacing.edge, end = PageSpacing.edge, top = 4.dp, bottom = 32.dp)) {
                itemsIndexed(list, key = { _, it -> it.loginId + it.field.id }) { index, row ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .cardSlice(CardPlace.of(index, list.size))
                            .clickable { onOpenLogin(row.loginId) }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        RowTitle(row.name.ifBlank { "Untitled" })
                        if (row.account.isNotBlank()) {
                            Text(
                                row.account, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        Column(Modifier.padding(top = 6.dp)) {
                            TotpCodeView(row.field) { code ->
                                ClipboardGuard.copySensitive(context, code)
                                scope.launch { snackbar?.showSnackbar("Code copied") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun readCodes(database: TazDatabase): List<CodeRow> =
    CredentialRepository(database.credentialDao(), KeystoreFieldCipher()).decryptAllForBackup().first
        .filterNot { it.isLocked }
        .flatMap { login ->
            login.fields.filter { it.type == FieldType.TOTP && it.value.isNotBlank() }
                .map { CodeRow(login.id, login.serviceName, login.username, it) }
        }
        .sortedBy { it.name.lowercase() }
