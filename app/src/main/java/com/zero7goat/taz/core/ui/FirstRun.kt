package com.zero7goat.taz.core.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** The versionCode whose "What's new" this build shows. */
const val WHATS_NEW_VERSION = 9

private class Page(val icon: ImageVector, val title: String, val text: String)

/** First start on a new install: what TAZ is, in three short pages. */
@Composable
fun WelcomeScreen(onDone: (setUpLock: Boolean) -> Unit) {
    val pages = remember {
        listOf(
            Page(TazIcons.Shield, "Welcome to TAZ", "One private place for your notes, passwords, two-factor codes and files."),
            Page(TazIcons.Lock, "Everything stays on this phone", "TAZ works offline. No account, no cloud, no tracking. It only goes online if you tap Check for updates in Settings, and never sends your data. Your data is encrypted with a key that never leaves the phone."),
            Page(TazIcons.Backup, "Keep a backup", "Because nothing is in the cloud, a lost phone means lost data unless you keep a backup. Turn on automatic encrypted backups in Settings, and print the emergency sheet.")
        )
    }
    var index by remember { mutableIntStateOf(0) }
    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.weight(1f))
        AnimatedContent(targetState = index, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) }, label = "welcome") { i ->
            val page = pages[i]
            Column(Modifier.widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (i == 0) TazLogo(height = 96.dp, contentDescription = "TAZ") else Icon(page.icon, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(24.dp))
                Text(page.title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(page.text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 16.dp)) {
            pages.indices.forEach { i ->
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .size(if (i == index) 22.dp else 8.dp, 8.dp)
                        .background(
                            if (i == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(4.dp)
                        )
                )
            }
        }
        if (index < pages.lastIndex) {
            Button(onClick = { index++ }, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)) { Text("Next") }
            TextButton(onClick = { onDone(false) }) { Text("Skip") }
        } else {
            Button(onClick = { onDone(true) }, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)) { Text("Set up app lock") }
            TextButton(onClick = { onDone(false) }) { Text("Maybe later") }
        }
    }
}

/** Shown once after updating to 2.5. */
@Composable
fun WhatsNewScreen(onDone: () -> Unit) {
    val items = remember {
        listOf(
            Page(TazIcons.Pen, "Draw in notes", "Tap the pen in a note's toolbar to sketch or write by hand, on plain, lined, grid or dotted paper. Works with a finger or a stylus; tap a sketch to change it."),
            Page(TazIcons.Paperclip, "Attach files", "Add files to a note or a login, like a scanned card next to its login. Attached files stay in Files too."),
            Page(TazIcons.Palette, "Icons and colours", "Give folders and logins their own icon and colour. Long-press a folder, or tap a login's icon."),
            Page(TazIcons.Storage, "Storage", "Settings > Organise > Storage shows what takes space and frees some up in a tap."),
            Page(TazIcons.Download, "Nicer updates", "Check for updates now shows what's new and walks you through each step."),
            Page(TazIcons.Lock, "More private", "Items in locked folders stay hidden in the trash, the move picker and reminder notifications."),
            Page(TazIcons.Info, "Coming from 2.3 or older?", "2.4 added folder locks, a notes archive and alerts after a wrong passcode.")
        )
    }
    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("What's new in TAZ 2.5", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(vertical = 16.dp))
        Column(
            Modifier
                .weight(1f)
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            items.forEach { item ->
                Row(verticalAlignment = Alignment.Top) {
                    Icon(item.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.size(16.dp))
                    Column {
                        Text(item.title, style = MaterialTheme.typography.titleMedium)
                        Text(item.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Button(onClick = onDone, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().height(52.dp).padding(top = 4.dp), shape = RoundedCornerShape(14.dp)) { Text("Continue") }
    }
}
