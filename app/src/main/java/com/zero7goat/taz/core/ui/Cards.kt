package com.zero7goat.taz.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * The look of every page: a soft page background, and rows grouped on plain rounded cards.
 *
 * In long lists each row paints its own slice of the card ([CardPlace]), so a list of thousands
 * stays lazy. Short, fixed groups use [CardGroup].
 */

private val CardRadius = 18.dp
private val OnlyShape = RoundedCornerShape(CardRadius)
private val FirstShape = RoundedCornerShape(topStart = CardRadius, topEnd = CardRadius)
private val LastShape = RoundedCornerShape(bottomStart = CardRadius, bottomEnd = CardRadius)

/** Where a row sits in its card, which decides the corners it rounds and whether a line follows it. */
enum class CardPlace(val shape: Shape, val lineBelow: Boolean) {
    ONLY(OnlyShape, false),
    FIRST(FirstShape, true),
    MIDDLE(RectangleShape, true),
    LAST(LastShape, false);

    companion object {
        fun of(index: Int, count: Int): CardPlace = when {
            count <= 1 -> ONLY
            index == 0 -> FIRST
            index >= count - 1 -> LAST
            else -> MIDDLE
        }
    }
}

/** Paints a row as its slice of a card: background, rounded ends and a hairline before the next row. */
@Composable
fun Modifier.cardSlice(place: CardPlace, color: Color = MaterialTheme.colorScheme.surface, lineInset: Dp = 16.dp): Modifier {
    val line = MaterialTheme.colorScheme.outlineVariant
    return clip(place.shape)
        .background(color)
        .then(
            if (!place.lineBelow) Modifier else Modifier.drawBehind {
                val y = size.height - 0.5.dp.toPx() / 2
                drawLine(line, Offset(lineInset.toPx(), y), Offset(size.width, y), strokeWidth = 0.5.dp.toPx())
            }
        )
}

/** A card around a short, fixed group of rows. */
@Composable
fun CardGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PageSpacing.edge)
            .clip(OnlyShape)
            .background(MaterialTheme.colorScheme.surface),
        content = content
    )
}

/** A card with padding inside, for text and controls instead of rows. */
@Composable
fun CardPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(OnlyShape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        content = content
    )
}

/** The hairline between two rows of a [CardGroup]. */
@Composable
fun CardLine(inset: Dp = 16.dp) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Spacer(Modifier.padding(start = inset).fillMaxWidth().height(0.5.dp).background(line))
}

/** The small label above a card ("Today", "Biggest files"). */
@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = PageSpacing.edge + 4.dp, end = PageSpacing.edge, top = 20.dp, bottom = 8.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelLarge
    )
}

/** Quiet explaining text under a page's title or below a card. */
@Composable
fun PageNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(horizontal = PageSpacing.edge + 4.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium
    )
}

/** The top of every page below the main ones: a back arrow, the title and the page's own buttons. */
@Composable
fun SubPageBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) { Icon(TazIcons.ArrowBack, contentDescription = "Back") }
        Text(
            text = title,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() },
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
        )
        actions()
    }
}

/**
 * One row of a card: an optional icon, a title with a line below it, and something at the end.
 * Give [place] in lazy lists; inside a [CardGroup] leave it out.
 */
@Composable
fun CardRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    place: CardPlace? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClickLabel: String? = null,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (place != null) Modifier.cardSlice(place, lineInset = if (leading != null) 68.dp else 16.dp) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, onClick = onClick) else Modifier)
            .heightIn(min = 60.dp)
            .padding(start = 16.dp, end = if (trailing != null) 8.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium
            )
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    subtitle,
                    modifier = Modifier.padding(top = 2.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        trailing?.invoke(this)
    }
}

/** The rounded square with an icon at the start of a row. [accent] fills it with the chosen colour or gradient. */
@Composable
fun IconBadge(icon: ImageVector, size: Dp = 38.dp, container: Color? = null, tint: Color? = null, accent: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val brush = if (accent) com.zero7goat.taz.ui.theme.LocalAccentBrush.current else null
    val shape = RoundedCornerShape(12.dp)
    val fill = container ?: if (accent) scheme.primaryContainer else scheme.surfaceVariant
    Box(
        Modifier.size(size).then(if (brush != null) Modifier.background(brush, shape) else Modifier.background(fill, shape)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = when {
            brush != null -> Color.White
            tint != null -> tint
            accent -> scheme.primary
            else -> scheme.onSurfaceVariant
        })
    }
}

/** A pop-up menu in the app's look: a rounded card. */
@Composable
fun TazMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        shape = RoundedCornerShape(16.dp),
        content = content
    )
}

/** [GroupLabel] for lists that already have the page's side padding. */
@Composable
fun ListLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelLarge
    )
}
