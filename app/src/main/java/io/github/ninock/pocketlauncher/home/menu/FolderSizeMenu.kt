package io.github.ninock.pocketlauncher.home.menu

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.layout.FolderStyle

/** Test tag of a folder size button: this prefix plus the style's name (SMALL, LARGE_4, LARGE_9). */
const val FOLDER_SIZE_TAG_PREFIX = "folder_size:"

/**
 * A folder's size in its long-press menu (in edit mode and out of it): Small, Large · 4 and Large · 9, as an
 * Expressive connected button group whose checked button fills and rounds fully. Each shows a small picture of its
 * grid over its name. Picking another size closes the menu and hands it to [onPick]; picking the current one only
 * closes the menu.
 */
@Composable
fun MenuScope.FolderSizeGroup(current: FolderStyle, onPick: (FolderStyle) -> Unit) {
    MenuGroup {
        Text(
            stringResource(R.string.folder_size),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            val last = FolderStyle.entries.lastIndex
            FolderStyle.entries.forEachIndexed { index, style ->
                ToggleButton(
                    checked = style == current,
                    onCheckedChange = {
                        dismiss()
                        if (style != current) onPick(style)
                    },
                    shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        last -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 64.dp)
                        .semantics { role = Role.RadioButton }
                        .testTag(FOLDER_SIZE_TAG_PREFIX + style.name),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SizeGlyph(style)
                        Text(stringResource(labelOf(style)), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
                    }
                }
            }
        }
    }
}

private fun labelOf(style: FolderStyle): Int = when (style) {
    FolderStyle.SMALL -> R.string.folder_size_small
    FolderStyle.LARGE_4 -> R.string.folder_size_large_4
    FolderStyle.LARGE_9 -> R.string.folder_size_large_9
}

/** A small picture of the size: one rounded square for Small, a 2×2 or 3×3 grid of them for the large ones. */
@Composable
private fun SizeGlyph(style: FolderStyle) {
    val color = LocalContentColor.current
    val cells = if (style.isLarge) style.columns else 1
    Canvas(Modifier.size(18.dp)) {
        val gap = if (cells == 1) 0f else size.minDimension * 0.12f
        val inset = if (cells == 1) size.minDimension * 0.18f else 0f
        val side = (size.minDimension - inset * 2 - gap * (cells - 1)) / cells
        val radius = CornerRadius(side * 0.3f)
        for (y in 0 until cells) {
            for (x in 0 until cells) {
                drawRoundRect(color, Offset(inset + x * (side + gap), inset + y * (side + gap)), Size(side, side), radius)
            }
        }
    }
}
