package com.zero7goat.taz.features.passwords.presentation

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zero7goat.taz.core.fields.CustomField
import com.zero7goat.taz.core.transfer.qrBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The password one big character at a time, numbered, for typing it on another device. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LargePasswordDialog(password: String, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            FlowRow(
                Modifier.verticalScroll(rememberScrollState()).semantics { contentDescription = password.toList().joinToString(" ") },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                password.forEachIndexed { i, char ->
                    Column(
                        Modifier.widthIn(min = 38.dp).background(scheme.surfaceContainerHighest, RoundedCornerShape(8.dp)).padding(vertical = 6.dp).clearAndSetSemantics { },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            if (char == ' ') "␣" else char.toString(),
                            style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace),
                            // Digits and symbols stand out, so 0 and O or 1 and l can't be mixed up.
                            color = when {
                                char.isDigit() -> scheme.primary
                                char.isLetter() -> scheme.onSurface
                                else -> scheme.error
                            }
                        )
                        Text("${i + 1}", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

/** A QR code that another phone's camera reads to join the Wi-Fi network. */
@Composable
internal fun WifiQrDialog(name: String, text: String, onDismiss: () -> Unit) {
    val bitmap by produceState<Bitmap?>(null, text) {
        value = withContext(Dispatchers.Default) { runCatching { qrBitmap(text) }.getOrNull() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Join $name", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(240.dp).background(Color.White), contentAlignment = Alignment.Center) {
                    val b = bitmap
                    if (b == null) CircularProgressIndicator() else Image(b.asImageBitmap(), contentDescription = "Wi-Fi QR code", modifier = Modifier.size(240.dp))
                }
                Text(
                    "Point another phone's camera at this code to join. The code contains the Wi-Fi password.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

/** A payment card drawn as a card. The number shows only while its field is revealed; tapping switches that. */
@Composable
internal fun CardFace(name: String, fields: List<CustomField>, color: Color, revealed: Set<String>, onToggleReveal: (String) -> Unit) {
    fun named(word: String) = fields.firstOrNull { it.label.contains(word, ignoreCase = true) && it.value.isNotBlank() }
    val number = named("card number") ?: return
    val shown = number.id in revealed || !number.isHidden
    val digits = number.value.filter { !it.isWhitespace() }
    val text = if (shown) digits.chunked(4).joinToString("  ") else "••••  ••••  ••••  ••••"
    // Dark enough for white text whatever colour was picked.
    val base = lerp(color, Color(0xFF15171F), 0.55f)
    Column(
        Modifier
            .padding(top = 16.dp)
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .aspectRatio(1.7f)
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(base, lerp(base, Color.Black, 0.35f))))
            .clickable(onClickLabel = if (shown) "Hide the number" else "Show the number") { onToggleReveal(number.id) }
            .padding(20.dp)
    ) {
        Text(name, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        Text(text, color = Color.White, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium), maxLines = 1)
        Spacer(Modifier.weight(1f))
        Row {
            Text(
                named("cardholder")?.takeIf { !it.isHidden }?.value.orEmpty(),
                color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            Text(named("expiry")?.takeIf { !it.isHidden }?.value.orEmpty(), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
