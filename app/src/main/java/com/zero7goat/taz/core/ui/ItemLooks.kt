package com.zero7goat.taz.core.ui

import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The icons and colours a folder or login can be given (TAZ 2.5). The database and backups store
 * only an icon key and a colour index, so keys never change and colours are only ever added at
 * the end. An unknown key or index (from a newer backup, say) simply shows the default look.
 */
object ItemLooks {

    /** Icon keys in the order the picker shows them. */
    val iconKeys: List<String> = listOf(
        "folder", "home", "work", "bank", "card", "cart", "id", "key", "lock", "shield",
        "wifi", "globe", "mail", "phone", "travel", "car", "health", "heart", "school", "game",
        "music", "code", "star", "file", "image", "note", "archive", "tag"
    )

    /** Spoken colour names by index; index 0 is "Default". */
    val colorNames: List<String> = listOf(
        "Default", "Violet", "Teal", "Coral", "Pink", "Blue", "Green", "Amber", "Slate"
    )

    /** [key] if it is a known icon key, else null (the default look). */
    fun safeIcon(key: String?): String? = key?.takeIf { it in iconKeys }

    /** [index] if it is a known colour, else 0 (the default look). */
    fun safeColor(index: Int): Int = if (index in colorNames.indices) index else 0

    fun iconVector(key: String?): ImageVector? = when (key) {
        "folder" -> TazIcons.Folder
        "home" -> TazIcons.Home
        "work" -> TazIcons.Briefcase
        "bank" -> TazIcons.Bank
        "card" -> TazIcons.Card
        "cart" -> TazIcons.Cart
        "id" -> TazIcons.IdCard
        "key" -> TazIcons.Key
        "lock" -> TazIcons.Lock
        "shield" -> TazIcons.Shield
        "wifi" -> TazIcons.Wifi
        "globe" -> TazIcons.Globe
        "mail" -> TazIcons.Mail
        "phone" -> TazIcons.Phone
        "travel" -> TazIcons.Plane
        "car" -> TazIcons.Car
        "health" -> TazIcons.Health
        "heart" -> TazIcons.Heart
        "school" -> TazIcons.School
        "game" -> TazIcons.Gamepad
        "music" -> TazIcons.Music
        "code" -> TazIcons.Code
        "star" -> TazIcons.Star
        "file" -> TazIcons.File
        "image" -> TazIcons.Image
        "note" -> TazIcons.Notes
        "archive" -> TazIcons.Archive
        "tag" -> TazIcons.Tag
        else -> null
    }

    fun iconName(key: String): String = when (key) {
        "work" -> "Work"
        "id" -> "ID"
        "travel" -> "Travel"
        "game" -> "Games"
        else -> key.replaceFirstChar { it.uppercase() }
    }
}

private class LookHue(val lightFill: Color, val lightText: Color, val darkFill: Color, val darkText: Color)

/** Index 1 and up; the same soft hues as the letter badges, so a picked colour fits the pages. */
private val LookHues = listOf(
    LookHue(Color(0xFFEEEDFE), Color(0xFF3C3489), Color(0xFF2E2A5E), Color(0xFFCECBF6)), // violet
    LookHue(Color(0xFFE1F5EE), Color(0xFF085041), Color(0xFF173B33), Color(0xFF9FE1CB)), // teal
    LookHue(Color(0xFFFAECE7), Color(0xFF712B13), Color(0xFF4A2418), Color(0xFFF5C4B3)), // coral
    LookHue(Color(0xFFFBEAF0), Color(0xFF72243E), Color(0xFF4B1F2E), Color(0xFFF4C0D1)), // pink
    LookHue(Color(0xFFE6F1FB), Color(0xFF0C447C), Color(0xFF1A3350), Color(0xFFB5D4F4)), // blue
    LookHue(Color(0xFFEAF3DE), Color(0xFF27500A), Color(0xFF26391A), Color(0xFFC0DD97)), // green
    LookHue(Color(0xFFFAEEDA), Color(0xFF633806), Color(0xFF45301A), Color(0xFFFAC775)), // amber
    LookHue(Color(0xFFECEFF3), Color(0xFF2F3A48), Color(0xFF2A313B), Color(0xFFC8D1DC))  // slate
)

/** Fill and content colours for colour [index], or null for the default look. */
@Composable
@ReadOnlyComposable
fun lookColors(index: Int): Pair<Color, Color>? {
    val hue = LookHues.getOrNull(index - 1) ?: return null
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return if (dark) hue.darkFill to hue.darkText else hue.lightFill to hue.lightText
}

/** A round badge showing a picked icon in a picked colour (falls back to the theme's colours). */
@Composable
fun LookBadge(icon: ImageVector, color: Int, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val (fill, content) = lookColors(color)
        ?: (MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer)
    Box(modifier = modifier.size(size).background(fill, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(size * 0.5f))
    }
}

/**
 * Picks an icon and a colour. [defaultIcon] is what "no icon" looks like (the folder icon, or the
 * login's letter), shown first. [onSave] gets the icon key (null = default) and colour index.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookPickerDialog(
    title: String,
    initialIcon: String?,
    initialColor: Int,
    defaultIcon: @Composable (Modifier) -> Unit,
    onSave: (icon: String?, color: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var icon by remember { mutableStateOf(ItemLooks.safeIcon(initialIcon)) }
    var color by remember { mutableIntStateOf(ItemLooks.safeColor(initialColor)) }
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Preview of the result.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val vector = ItemLooks.iconVector(icon)
                    if (vector != null) LookBadge(vector, color, size = 48.dp) else LookDefaultBadge(color, defaultIcon)
                    Text(
                        if (icon == null && color == 0) "Default look" else listOfNotNull(
                            icon?.let { ItemLooks.iconName(it) }, ItemLooks.colorNames[color].takeIf { color != 0 }
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
                Text("Colour", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ItemLooks.colorNames.indices.forEach { index ->
                        val fill = lookColors(index)?.first ?: scheme.surfaceVariant
                        val picked = index == color
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(fill)
                                .border(if (picked) 2.5.dp else 1.dp, if (picked) scheme.primary else scheme.outlineVariant, CircleShape)
                                .clickable(role = Role.RadioButton) { color = index }
                                .semantics { contentDescription = ItemLooks.colorNames[index]; selected = picked },
                            contentAlignment = Alignment.Center
                        ) {
                            if (picked) Icon(TazIcons.Check, null, modifier = Modifier.size(18.dp), tint = lookColors(index)?.second ?: scheme.onSurfaceVariant)
                        }
                    }
                }
                Text("Icon", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LookIconCell(picked = icon == null, description = "Default", onClick = { icon = null }) { defaultIcon(Modifier.size(22.dp)) }
                    ItemLooks.iconKeys.forEach { key ->
                        val vector = ItemLooks.iconVector(key) ?: return@forEach
                        LookIconCell(picked = icon == key, description = ItemLooks.iconName(key), onClick = { icon = key }) {
                            Icon(vector, null, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(icon, color) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun LookDefaultBadge(color: Int, defaultIcon: @Composable (Modifier) -> Unit) {
    val (fill, _) = lookColors(color)
        ?: (MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer)
    Box(Modifier.size(48.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) { defaultIcon(Modifier.size(24.dp)) }
}

@Composable
private fun LookIconCell(picked: Boolean, description: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(shape)
            .background(if (picked) scheme.secondaryContainer else Color.Transparent)
            .border(1.dp, if (picked) scheme.primary else scheme.outlineVariant, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = description; selected = picked }
            .padding(10.dp),
        contentAlignment = Alignment.Center
    ) { content() }
}

/** Full-width helper used by rows that want the default look's colours. */
@Composable
@ReadOnlyComposable
fun lookOrDefault(color: Int, default: Pair<Color, Color>): Pair<Color, Color> = lookColors(color) ?: default

/** The icon and colour picker for a folder; the default icon is the plain folder. */
@Composable
fun FolderLookDialog(folder: com.zero7goat.taz.core.database.FolderEntity, onSave: (String?, Int) -> Unit, onDismiss: () -> Unit) {
    LookPickerDialog(
        title = "\"${folder.name}\"",
        initialIcon = folder.icon,
        initialColor = folder.color,
        defaultIcon = { modifier -> Icon(TazIcons.Folder, null, modifier = modifier) },
        onSave = onSave,
        onDismiss = onDismiss
    )
}

/**
 * Fill and content colours (ARGB) for a login or folder badge outside Compose (autofill):
 * colour [index] if one was picked, otherwise the same colour the app derives from [seed].
 */
fun lookArgb(index: Int, seed: String, dark: Boolean): Pair<Int, Int> {
    val hue = LookHues.getOrNull(index - 1)
        ?: LookHues[(seed.trim().lowercase().hashCode() and Int.MAX_VALUE) % 7]
    return if (dark) hue.darkFill.toArgb() to hue.darkText.toArgb() else hue.lightFill.toArgb() to hue.lightText.toArgb()
}
