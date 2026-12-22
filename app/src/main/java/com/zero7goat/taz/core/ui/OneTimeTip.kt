package com.zero7goat.taz.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zero7goat.taz.core.settings.FeaturePrefs
import kotlinx.coroutines.launch

/**
 * A short hint shown where it helps, until "Got it" is tapped; then never again. [key] is stored.
 * Only for full-screen pages: the three main lists stay free of hints.
 */
@Composable
fun OneTimeTip(key: String, text: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { FeaturePrefs(context) }
    val features by prefs.settings.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    val seen = features?.seenTips ?: return
    if (key in seen) return
    Row(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(14.dp))
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text, modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer
        )
        TextButton(onClick = { scope.launch { prefs.setTipSeen(key) } }) { Text("Got it") }
    }
}
