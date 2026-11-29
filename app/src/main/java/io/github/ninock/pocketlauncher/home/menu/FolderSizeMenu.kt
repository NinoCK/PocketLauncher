package io.github.ninock.pocketlauncher.home.menu

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.layout.FolderStyle

/** Test tag of a folder size button: this prefix plus the style's name (SMALL, LARGE_4, LARGE_9). */
const val FOLDER_SIZE_TAG_PREFIX = "folder_size:"

/**
 * How wide a folder's menu may grow (K1): enough for the size group's three equal segments to hold the longest label
 * of the three languages on one line ("Μεγάλος · 9"), within any phone's margins; wider than the usual menu ceiling.
 */
val FolderMenuMaxWidth = 336.dp

/**
 * A folder's size in its long-press menu (in edit mode and out of it): Small, Large · 4 and Large · 9, as a compact
 * Expressive connected button group (K1). Three equal segments, as wide as the longest label needs (so the menu makes
 * room for it in every language) or sharing a wider menu equally, each a small picture of its grid over its name, with
 * 12 dp of padding at the sides and 8 dp above and below, so the text never reaches an edge. The checked segment fills
 * with the primary colour and rounds its inner corners too, a rounded rectangle that never crowds its label. The
 * segments are at least a menu row tall; the "Folder size" header and the group start where the rows' icons do.
 *
 * Picking another size closes the menu and hands it to [onPick]; picking the current one only closes the menu.
 */
@Composable
fun MenuScope.FolderSizeGroup(current: FolderStyle, onPick: (FolderStyle) -> Unit) {
    MenuGroup {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = HeaderHeight)
                .padding(horizontal = MenuRowInset),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                stringResource(R.string.folder_size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val scheme = MaterialTheme.colorScheme
        val colors = ToggleButtonDefaults.colors(
            containerColor = scheme.surfaceContainerHighest,
            contentColor = scheme.onSurfaceVariant,
            checkedContainerColor = scheme.primary,
            checkedContentColor = scheme.onPrimary,
        )
        val last = FolderStyle.entries.lastIndex
        EqualSegments(
            gap = ButtonGroupDefaults.ConnectedSpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MenuRowInset, end = MenuRowInset, top = 0.dp, bottom = GroupBottom)
                .selectableGroup(),
        ) {
            FolderStyle.entries.forEachIndexed { index, style ->
                ToggleButton(
                    checked = style == current,
                    onCheckedChange = {
                        dismiss()
                        if (style != current) onPick(style)
                    },
                    shapes = when (index) {
                        0 -> LeadingShapes
                        last -> TrailingShapes
                        else -> MiddleShapes
                    },
                    colors = colors,
                    contentPadding = PaddingValues(horizontal = SegmentPaddingX, vertical = SegmentPaddingY),
                    modifier = Modifier
                        .heightIn(min = MenuItemHeight)
                        .semantics { role = Role.RadioButton }
                        .testTag(FOLDER_SIZE_TAG_PREFIX + style.name),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        SizeGlyph(style)
                        Text(
                            stringResource(labelOf(style)),
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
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
    Canvas(Modifier.size(GlyphSize)) {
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

/**
 * Its children in a row, [gap] apart, as equal segments: as wide as the widest one needs when the row is measured for
 * its content (the menu's intrinsic width), so no label is squeezed into two lines while another has room to spare;
 * sharing the row's width equally when it is given one. All as tall as the tallest.
 */
@Composable
private fun EqualSegments(gap: Dp, modifier: Modifier, content: @Composable () -> Unit) {
    val policy = remember(gap) { EqualSegmentsPolicy(gap) }
    Layout(content, modifier, policy)
}

private class EqualSegmentsPolicy(private val gap: Dp) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val count = measurables.size
        if (count == 0) return layout(constraints.minWidth, constraints.minHeight) {}
        val gapPx = gap.roundToPx()
        val gaps = gapPx * (count - 1)
        val width = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            (count * measurables.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) } + gaps).coerceAtLeast(constraints.minWidth)
        }
        val share = (width - gaps).coerceAtLeast(0)
        // Equal to the pixel: the first segments take one more each when the width doesn't divide evenly.
        val widths = List(count) { share / count + if (it < share % count) 1 else 0 }
        val height = measurables.indices.maxOf { measurables[it].maxIntrinsicHeight(widths[it]) }
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        val placeables = measurables.mapIndexed { i, m -> m.measure(Constraints.fixed(widths[i], height)) }
        return layout(width, height) {
            var x = 0
            placeables.forEach {
                it.placeRelative(x, 0)
                x += it.width + gapPx
            }
        }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        if (measurables.isEmpty()) 0 else measurables.size * measurables.maxOf { it.maxIntrinsicWidth(height) } + gap.roundToPx() * (measurables.size - 1)

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        if (measurables.isEmpty()) 0 else measurables.size * measurables.maxOf { it.minIntrinsicWidth(height) } + gap.roundToPx() * (measurables.size - 1)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        if (measurables.isEmpty()) 0 else measurables.maxOf { it.maxIntrinsicHeight(segmentOf(width, measurables.size)) }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        if (measurables.isEmpty()) 0 else measurables.maxOf { it.minIntrinsicHeight(segmentOf(width, measurables.size)) }

    private fun IntrinsicMeasureScope.segmentOf(width: Int, count: Int): Int =
        if (width == Constraints.Infinity) Constraints.Infinity else ((width - gap.roundToPx() * (count - 1)) / count).coerceAtLeast(0)
}

// A connected group's shapes: rounded outer corners, tight inner ones; pressed, a little rounder all round; checked,
// a rounded rectangle on its own (never a circle, which crowded the label).
private val OuterCorner = 12.dp
private val InnerCorner = 4.dp
private val PressedShape = RoundedCornerShape(8.dp)
private val CheckedShape = RoundedCornerShape(OuterCorner)
private val LeadingShapes = ToggleButtonShapes(
    shape = RoundedCornerShape(topStart = OuterCorner, bottomStart = OuterCorner, topEnd = InnerCorner, bottomEnd = InnerCorner),
    pressedShape = PressedShape,
    checkedShape = CheckedShape,
)
private val MiddleShapes = ToggleButtonShapes(shape = RoundedCornerShape(InnerCorner), pressedShape = PressedShape, checkedShape = CheckedShape)
private val TrailingShapes = ToggleButtonShapes(
    shape = RoundedCornerShape(topStart = InnerCorner, bottomStart = InnerCorner, topEnd = OuterCorner, bottomEnd = OuterCorner),
    pressedShape = PressedShape,
    checkedShape = CheckedShape,
)

private val HeaderHeight = 36.dp
private val GroupBottom = 12.dp
private val SegmentPaddingX = 12.dp
private val SegmentPaddingY = 8.dp
private val GlyphSize = 18.dp
