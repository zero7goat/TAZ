package com.zero7goat.taz.features.passwords.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.wrapContentSize
import com.zero7goat.taz.core.ui.ItemLooks
import com.zero7goat.taz.core.ui.badgeColors
import com.zero7goat.taz.core.ui.lookColors
import com.zero7goat.taz.features.passwords.domain.Categories
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.features.passwords.domain.CategoryIcon
import com.zero7goat.taz.features.passwords.domain.LoginCategory

fun CategoryIcon.vector(): ImageVector = when (this) {
    CategoryIcon.LOGIN -> TazIcons.Lock
    CategoryIcon.WIFI -> TazIcons.Wifi
    CategoryIcon.BANK -> TazIcons.Bank
    CategoryIcon.CARD -> TazIcons.Card
    CategoryIcon.IDENTITY -> TazIcons.IdCard
    CategoryIcon.LICENSE -> TazIcons.License
    CategoryIcon.NOTE -> TazIcons.Notes
    CategoryIcon.OTHER -> TazIcons.Category
    CategoryIcon.KEY -> TazIcons.Key
    CategoryIcon.SHIELD -> TazIcons.Shield
    CategoryIcon.FOLDER -> TazIcons.Folder
    CategoryIcon.STAR -> TazIcons.Star
}

/** A round tinted badge with the category's icon (list rows, picker). */
@Composable
fun CategoryBadge(icon: CategoryIcon, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(
        modifier = modifier
            .size(size)
            .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon.vector(),
            contentDescription = null,
            modifier = Modifier.size(size * 0.5f),
            tint = MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}

/** The category button at the top of the login form. */
@Composable
fun CategoryButton(category: LoginCategory, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CategoryBadge(category.icon, size = 32.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Category", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(category.name, style = MaterialTheme.typography.bodyLarge)
            }
            Spacer(Modifier.width(8.dp))
            Icon(TazIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Chooses a category: a grid of the built-in ones and the user's own. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CategoryPickerSheet(
    categories: List<LoginCategory>,
    selectedKey: String,
    onSelect: (LoginCategory) -> Unit,
    onDismiss: () -> Unit,
    onManage: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Row(modifier = Modifier.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Category",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                )
                if (onManage != null) TextButton(onClick = onManage) { Text("Manage") }
            }
            Text(
                text = "Picking a category adds its suggested fields. Nothing you typed is removed.",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = 3
            ) {
                categories.forEach { category ->
                    val selected = category.key == selectedKey
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 96.dp)
                            .then(
                                if (selected) {
                                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                                } else {
                                    Modifier
                                }
                            )
                            .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(16.dp))
                            .clickable(role = Role.RadioButton) { onSelect(category) }
                            .padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CategoryBadge(category.icon)
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = category.name,
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/** What a login shows without a picked icon: its first letter for logins, else the category icon. */
@Composable
fun LoginDefaultIcon(serviceName: String, category: LoginCategory, modifier: Modifier = Modifier) {
    if (category.key == Categories.LOGIN.key) {
        Text(
            serviceName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
            modifier = modifier.wrapContentSize(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
    } else {
        Icon(category.icon.vector(), null, modifier = modifier)
    }
}

/**
 * A login's round badge: its picked icon and colour (TAZ 2.5), or else the letter / category icon
 * in the soft colour that comes from its name.
 */
@Composable
fun LoginBadge(serviceName: String, icon: String?, color: Int, category: LoginCategory, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val seed = if (category.key == Categories.LOGIN.key) serviceName else category.key
    val (fill, content) = lookColors(color) ?: badgeColors(seed)
    val picked = ItemLooks.iconVector(icon)
    Box(modifier = modifier.size(size).background(fill, CircleShape), contentAlignment = Alignment.Center) {
        if (picked != null) {
            Icon(picked, contentDescription = null, tint = content, modifier = Modifier.size(size * 0.5f))
        } else if (category.key == Categories.LOGIN.key) {
            Text(
                serviceName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                color = content,
                style = if (size >= 44.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        } else {
            Icon(category.icon.vector(), contentDescription = null, tint = content, modifier = Modifier.size(size * 0.5f))
        }
    }
}
