package com.zero7goat.taz.features.settings.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zero7goat.taz.core.update.AppUpdate
import com.zero7goat.taz.core.update.UpdateController
import com.zero7goat.taz.core.update.UpdateState

private const val KEEPS_DATA = "Your notes, passwords and files stay exactly as they are."

/** Shown while [UpdateController] is doing anything; closing it cancels and clears the download. */
@Composable
fun UpdateDialog() {
    val context = LocalContext.current
    val state by UpdateController.state.collectAsStateWithLifecycle()
    val close = { UpdateController.dismiss(context) }

    when (val s = state) {
        UpdateState.Idle -> Unit

        UpdateState.Checking -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Checking for updates") },
            text = { CircularProgressIndicator() },
            confirmButton = {},
            dismissButton = { TextButton(onClick = close) { Text("Cancel") } }
        )

        is UpdateState.UpToDate -> AlertDialog(
            onDismissRequest = close,
            title = { Text("You're up to date") },
            text = { Text("TAZ ${s.version} is the latest version.") },
            confirmButton = { TextButton(onClick = close) { Text("OK") } }
        )

        is UpdateState.Available -> AlertDialog(
            onDismissRequest = close,
            title = { Text("TAZ ${s.release.versionName} is available") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text("You have ${AppUpdate.installedVersion(context)}. $KEEPS_DATA")
                    val notes = AppUpdate.shortNotes(s.release.notes)
                    if (notes.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (s.release.apkSize > 0) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Download size: %.1f MB".format(s.release.apkSize / 1_048_576f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { UpdateController.download(context, s.release) }) { Text("Update") } },
            dismissButton = { TextButton(onClick = close) { Text("Later") } }
        )

        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Downloading TAZ ${s.release.versionName}") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("${(s.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = close) { Text("Cancel") } }
        )

        is UpdateState.Ready -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Ready to install") },
            text = {
                Text(
                    if (s.askedPermission) {
                        "Turn on \"Allow from this source\" for TAZ, come back, then tap Install. You only need to do this once."
                    } else {
                        "The update was downloaded and checked. Android will ask you to confirm it. $KEEPS_DATA"
                    }
                )
            },
            confirmButton = { TextButton(onClick = { UpdateController.install(context) }) { Text("Install") } },
            dismissButton = { TextButton(onClick = close) { Text("Cancel") } }
        )

        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = close,
            title = { Text("Update not available") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = { UpdateController.check(context) }) { Text("Try again") } },
            dismissButton = { TextButton(onClick = close) { Text("Close") } }
        )
    }
}
