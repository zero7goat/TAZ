package com.zero7goat.taz.features.files.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.core.ui.FolderNameDialog
import com.zero7goat.taz.features.files.domain.keepExtension
import com.zero7goat.taz.features.files.domain.keywordList
import com.zero7goat.taz.features.files.domain.stemLength

/** Edit a file's name, keywords and description. */
@Composable
fun EditFileDetailsDialog(
    file: FileEntity,
    onSave: (name: String, keywords: String, description: String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(file.id) { mutableStateOf(file.displayName) }
    var keywords by remember(file.id) { mutableStateOf(keywordList(file.keywords).joinToString(", ")) }
    var description by remember(file.id) { mutableStateOf(file.description) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit details") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Name") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = keywords,
                    onValueChange = { keywords = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Keywords") },
                    placeholder = { Text("work, invoice, 2024") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Description") },
                    maxLines = 4
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, keywords, description) }, enabled = name.isNotBlank()) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Changes only a file's name. The ending (".pdf") is kept when it is left out. */
@Composable
fun RenameFileDialog(file: FileEntity, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    FolderNameDialog(
        title = "Rename file",
        initialName = file.displayName,
        confirmLabel = "Rename",
        fieldLabel = "File name",
        // Typing replaces the name and leaves the ending alone.
        selectUntil = stemLength(file.displayName),
        onConfirm = { onRename(keepExtension(file.displayName, it)) },
        onDismiss = onDismiss
    )
}
