package com.zero7goat.taz.features.settings.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.ui.CardPanel
import com.zero7goat.taz.core.ui.GroupLabel
import com.zero7goat.taz.core.ui.PageSpacing
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.TazLogo
import com.zero7goat.taz.core.ui.WhatsNewList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The logo and version at the top of About. */
@Composable
internal fun AboutHeader(version: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TazLogo(height = 72.dp, contentDescription = "TAZ")
        Spacer(Modifier.height(12.dp))
        Text("Version $version", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun WhatsNewPage() {
    CardPanel(Modifier.padding(horizontal = PageSpacing.edge)) { WhatsNewList() }
}

/** How TAZ handles data, in short points. Keep it true: change it with the app. */
@Composable
internal fun PrivacyPage() {
    CardPanel(Modifier.padding(horizontal = PageSpacing.edge)) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Point(TazIcons.Phone, "It all stays on your phone", "No account, no cloud, no ads, no tracking.")
            Point(TazIcons.Download, "Offline, with one exception", "TAZ goes online only when you tap Check for updates. It asks GitHub for the newest version and sends nothing about you.")
            Point(TazIcons.QrScan, "Moving to a new phone", "Goes straight from phone to phone on your own Wi-Fi, encrypted.")
            Point(TazIcons.Lock, "Encrypted", "Notes, logins, files, and their names, folders and tags. The key never leaves this phone.")
        }
    }
    GroupLabel("Good to know")
    CardPanel(Modifier.padding(horizontal = PageSpacing.edge)) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Point(TazIcons.Backup, "A lost phone means lost data", "Unless you keep a backup. TAZ can't get your data back without one.")
            Point(TazIcons.Page, "What isn't hidden", "A note in the home screen widget can be read there. Dates, sizes, types and the apps a login was used in are not encrypted.")
        }
    }
}

@Composable
private fun Point(icon: ImageVector, title: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.size(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun LicencesPage() {
    val app = LocalContext.current.applicationContext
    val fonts by produceState("") {
        value = withContext(Dispatchers.IO) {
            try { app.assets.open("licenses/fonts.txt").bufferedReader().use { it.readText() } } catch (e: java.io.IOException) { "" }
        }
    }
    CardPanel(Modifier.padding(horizontal = PageSpacing.edge)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("TAZ is open source, under the MIT License.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "Android Jetpack, Kotlin, ZXing, Tesseract with its English data, and PdfBox-Android are under the Apache License 2.0.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
    GroupLabel("Fonts")
    CardPanel(Modifier.padding(horizontal = PageSpacing.edge)) {
        Text(fonts, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
