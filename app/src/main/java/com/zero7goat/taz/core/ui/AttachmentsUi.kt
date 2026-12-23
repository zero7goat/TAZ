package com.zero7goat.taz.core.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.AppContainer
import com.zero7goat.taz.core.database.AttachmentEntity
import com.zero7goat.taz.core.database.AttachmentOwner
import com.zero7goat.taz.core.database.FolderAccess
import com.zero7goat.taz.core.database.FolderModule
import com.zero7goat.taz.core.database.FolderTree
import com.zero7goat.taz.core.database.TazDatabase
import com.zero7goat.taz.core.storage.FileAccess
import com.zero7goat.taz.core.storage.VaultFileStore
import com.zero7goat.taz.core.storage.VaultPaths
import com.zero7goat.taz.features.files.data.FileEntity
import com.zero7goat.taz.features.files.data.FileRepository
import com.zero7goat.taz.features.files.data.ImportResult
import com.zero7goat.taz.features.files.domain.formatFileSize
import com.zero7goat.taz.features.files.domain.FileCategory
import com.zero7goat.taz.features.files.domain.fileCategory
import com.zero7goat.taz.features.files.presentation.clockLabel
import kotlinx.coroutines.async
import com.zero7goat.taz.features.files.presentation.fileIconFor
import kotlinx.coroutines.launch

/**
 * The files attached to a note or login, with a button to attach more. Attaching only links a file
 * that lives in Files (or is added to Files first), so removing an attachment never deletes it.
 * A file in a locked folder that is not open shows no name and asks for the passcode to open.
 */
@Composable
fun AttachmentsSection(
    owner: AttachmentOwner,
    itemId: String,
    onOpenFile: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** False while the item cannot be changed (not saved yet, say): the list still shows. */
    canAttach: Boolean = true
) {
    val context = LocalContext.current
    val database = remember(context) { TazDatabase.getInstance(context.applicationContext) }
    val dao = remember(database) { database.attachmentDao() }
    val attached by remember(owner, itemId) { dao.observeFiles(owner.key, itemId) }.collectAsStateWithLifecycle(emptyList())
    val folders by remember(database) { database.folderDao().observeByModule(FolderModule.FILES.name) }.collectAsStateWithLifecycle(emptyList())
    val access = rememberFolderAccess()
    val lock = remember(context) { AppContainer.lockManager(context) }
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var picking by remember { mutableStateOf(false) }
    var unlockFor by remember { mutableStateOf<FileEntity?>(null) }

    // Recordings play right here, one at a time.
    val playback = com.zero7goat.taz.features.files.presentation.rememberAudioPlayback()
    val resolve = remember(context) {
        val app = context.applicationContext
        val repository = FileRepository(database.fileDao(), VaultFileStore(VaultPaths.root(app)), app, cipher = FileAccess.cipher())
        repository::resolveBlob
    }

    if (attached.isEmpty() && !canAttach) return

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(TazIcons.Paperclip, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(8.dp))
            Text(
                if (attached.isEmpty()) "Attachments" else "Attachments · ${attached.size}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (canAttach) TextButton(onClick = { picking = true }) { Text("Attach") }
        }
        attached.forEach { file ->
            val hidden = access.hides(folders, file.folderId)
            AttachmentRow(
                file = file,
                hidden = hidden,
                playback = playback.takeIf { !hidden && !file.isLocked && fileCategory(file.mimeType, file.displayName) == FileCategory.AUDIO },
                onPlay = {
                    if (playback.key == file.id && !playback.failed) playback.toggle()
                    else scope.launch {
                        val blob = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { resolve(file) }
                        if (blob == null) snackbar?.showSnackbar("The stored copy of this recording is missing") else playback.load(file.id, blob)
                    }
                },
                onOpen = { if (hidden) unlockFor = file else onOpenFile(file.id) },
                onRemove = if (canAttach) {
                    {
                        scope.launch {
                            dao.delete(owner.key, itemId, file.id)
                            snackbar?.showSnackbar("Attachment removed. The file is still in Files.")
                        }
                    }
                } else null
            )
        }
    }

    unlockFor?.let { file ->
        val blocker = FolderTree.lockedBy(folders, file.folderId, access::isOpened)
        PasscodeCheckDialog(
            title = "Open attachment",
            message = "This file is in a locked folder. Enter your passcode to open it.",
            onVerified = {
                blocker?.let { lock.markItemUnlocked(FolderAccess.key(it.id)) }
                unlockFor = null
                onOpenFile(file.id)
            },
            onDismiss = { unlockFor = null }
        )
    }

    if (picking) {
        AttachPicker(
            canRecord = owner == AttachmentOwner.NOTE,
            alreadyAttached = attached.mapTo(HashSet()) { it.id },
            onPick = { fileId ->
                picking = false
                scope.launch { dao.upsert(AttachmentEntity(owner.key, itemId, fileId, System.currentTimeMillis())) }
            },
            onDismiss = { picking = false }
        )
    }
}

@Composable
private fun AttachmentRow(
    file: FileEntity,
    hidden: Boolean,
    onOpen: () -> Unit,
    onRemove: (() -> Unit)?,
    /** For a sound that can play in its row. */
    playback: com.zero7goat.taz.features.files.presentation.AudioPlayback? = null,
    onPlay: () -> Unit = {}
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceVariant)
            .clickable(onClickLabel = "Open", onClick = onOpen)
            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val current = playback != null && playback.key == file.id
        if (playback != null) {
            androidx.compose.material3.FilledIconButton(onClick = onPlay, modifier = Modifier.size(40.dp)) {
                Icon(
                    if (current && playback.playing) TazIcons.Pause else TazIcons.Play,
                    contentDescription = if (current && playback.playing) "Pause" else "Play",
                    modifier = Modifier.size(20.dp)
                )
            }
        } else Box(
            modifier = Modifier.size(36.dp).background(scheme.secondaryContainer, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (hidden) TazIcons.Lock else fileIconFor(file.mimeType, file.displayName),
                null,
                modifier = Modifier.size(20.dp),
                tint = scheme.onSecondaryContainer
            )
        }
        Spacer(Modifier.size(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                if (hidden) "File in a locked folder" else file.displayName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurface
            )
            Text(
                when {
                    hidden -> "Tap and enter your passcode to open"
                    current && playback.failed -> "This recording can't be played here"
                    current && playback.duration > 0 -> clockLabel(playback.position) + " / " + clockLabel(playback.duration)
                    else -> formatFileSize(file.sizeBytes)
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            if (current && playback.duration > 0) {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { playback.position / playback.duration.toFloat() },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 8.dp, bottom = 2.dp),
                    drawStopIndicator = {}
                )
            }
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove) {
                Icon(TazIcons.Close, contentDescription = "Remove attachment", tint = scheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Picks a file to attach: one already in Files (not in the trash, not hidden by a locked folder),
 * or one from the phone, which is added to Files first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttachPicker(canRecord: Boolean, alreadyAttached: Set<String>, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val database = remember(context) { TazDatabase.getInstance(context.applicationContext) }
    val allFiles by remember(database) { database.fileDao().observeAll() }.collectAsStateWithLifecycle(emptyList())
    val folders by remember(database) { database.folderDao().observeByModule(FolderModule.FILES.name) }.collectAsStateWithLifecycle(emptyList())
    val access = rememberFolderAccess()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val query = rememberTextFieldState()
    var importing by remember { mutableStateOf(false) }

    fun import(uri: Uri, cleanup: () -> Unit = {}) {
        importing = true
        scope.launch {
            val app = context.applicationContext
            val repository = FileRepository(database.fileDao(), VaultFileStore(VaultPaths.root(app)), app, cipher = FileAccess.cipher())
            try {
                when (val result = repository.importUri(uri, folderId = null)) {
                is ImportResult.Imported -> onPick(result.file.id)
                is ImportResult.Failed -> {
                    importing = false
                    snackbar?.showSnackbar("Couldn't add that file. Try another one.")
                }
                }
            } finally {
                cleanup() // also when the sheet is closed half-way
            }
        }
    }
    val importFromPhone = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> uri?.let { import(it) } }
    var recording by remember { mutableStateOf(false) }
    val askToRecord = com.zero7goat.taz.features.files.presentation.rememberCapturePermissions(
        onDenied = { message -> scope.launch { snackbar?.showSnackbar(message) } },
        onReady = { recording = true }
    )
    if (recording) {
        com.zero7goat.taz.features.files.presentation.VoiceRecorderDialog(
            onCaptured = { file -> recording = false; import(Uri.fromFile(file)) { file.delete() } },
            onDismiss = { recording = false }
        )
    }

    val needle = query.text.toString().trim()
    val choices = remember(allFiles, folders, access, needle, alreadyAttached) {
        allFiles.filter { file ->
            file.deletedAt == null && file.id !in alreadyAttached && !access.hides(folders, file.folderId) &&
                (needle.isEmpty() || file.displayName.contains(needle, ignoreCase = true))
        }.sortedByDescending { it.updatedAt }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.padding(horizontal = 20.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Attach a file", style = MaterialTheme.typography.titleLarge)
            Text(
                "The file stays in Files. Removing it here later never deletes it.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = { importFromPhone.launch(arrayOf("*/*")) },
                enabled = !importing
            ) {
                Icon(TazIcons.Import, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(if (importing) "Adding…" else "Add from this phone")
            }
            if (canRecord) {
                TextButton(onClick = { askToRecord(com.zero7goat.taz.features.files.presentation.AddKind.VOICE) }, enabled = !importing) {
                    Icon(TazIcons.Mic, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Record a voice note")
                }
            }
            OutlinedTextField(
                state = query,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search your files") },
                leadingIcon = { Icon(TazIcons.Search, null) },
                lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine
            )
            if (choices.isEmpty()) {
                Text(
                    if (needle.isEmpty()) "No files to attach yet. Add one from this phone." else "No files match \"$needle\".",
                    modifier = Modifier.padding(vertical = 24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(choices, key = { it.id }) { file ->
                        AttachmentRow(file = file, hidden = false, onOpen = { onPick(file.id) }, onRemove = null)
                    }
                }
            }
            Spacer(Modifier.size(12.dp))
        }
    }
}

/**
 * Records a voice note for the note [itemId] and attaches it. The recording is kept in Files. It is
 * saved even when the note is closed straight away.
 */
@Composable
fun rememberVoiceNoteAttacher(itemId: String, onAttached: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var recording by remember { mutableStateOf(false) }
    val ask = com.zero7goat.taz.features.files.presentation.rememberCapturePermissions(
        onDenied = { message -> scope.launch { snackbar?.showSnackbar(message) } },
        onReady = { recording = true }
    )
    if (recording) {
        com.zero7goat.taz.features.files.presentation.VoiceRecorderDialog(
            onCaptured = { file ->
                recording = false
                val app = context.applicationContext
                val database = TazDatabase.getInstance(app)
                val repository = FileRepository(database.fileDao(), VaultFileStore(VaultPaths.root(app)), app, cipher = FileAccess.cipher())
                val saved = savingScope.async {
                    try {
                        val result = repository.importUri(Uri.fromFile(file), folderId = null)
                        if (result is ImportResult.Imported) {
                            database.attachmentDao().upsert(AttachmentEntity(AttachmentOwner.NOTE.key, itemId, result.file.id, System.currentTimeMillis()))
                        }
                        result is ImportResult.Imported
                    } catch (e: Exception) {
                        false
                    } finally {
                        file.delete()
                    }
                }
                scope.launch {
                    if (saved.await()) onAttached()
                    snackbar?.showSnackbar(if (saved.await()) "Voice note attached" else "The recording couldn't be saved")
                }
            },
            onDismiss = { recording = false }
        )
    }
    return { ask(com.zero7goat.taz.features.files.presentation.AddKind.VOICE) }
}

private val savingScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
