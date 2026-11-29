package io.github.ninock.pocketlauncher.home

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.widgets.cellEdgePx

/** Room a tile keeps around its icon inside a cell. */
private val CellPadding = 8.dp

/** The gap between an icon and its label. */
val LabelGap = 4.dp

/** The height of a one-line label at the theme's label size (scale 1). */
private val LabelLine = 16.dp

/** Height of a one-line label drawn [scale] times the theme's size, plus the gap above it. */
fun labelHeight(scale: Float): Dp = LabelGap + LabelLine * scale

/**
 * The icon size that fits a cell of [cellWidth] × [cellHeight]: the configured [wantedSize], shrunk when the cell is
 * too small for it (and its label, when shown, at [labelScale]).
 */
fun fittedIconSize(wantedSize: Dp, cellWidth: Dp, cellHeight: Dp, showLabel: Boolean, labelScale: Float = 1f): Dp {
    val label = if (showLabel) labelHeight(labelScale) else 0.dp
    return min(wantedSize, min(cellWidth - CellPadding, cellHeight - label - CellPadding)).coerceAtLeast(16.dp)
}

/**
 * Per-tile effects a page draws without recomposing (the drag controller provides them): the push preview's shift in
 * cells, the dragged item's hidden source, and the grow of the icon a drop would merge into. Read while drawing only.
 */
@Stable
interface TileEffects {
    /** How far, in cells, to show item [id] (standing at [cell]) away from its cell. */
    fun shiftOf(id: String, cell: Cell): Offset

    /** True while item [id]'s picture is being dragged: its own tile is not drawn. */
    fun isHidden(id: String): Boolean

    fun scaleOf(id: String): Float
}

/**
 * Where a child of [CellPage] goes, carried as its layout id so placement never depends on child order; [z] is its
 * stacking order (`LayoutItem.z`): of two overlapping items the higher draws on top.
 */
@Immutable
data class CellSpot(val cell: Cell, val span: Span, val id: String? = null, val z: Int = 0)

/**
 * One home page: [tiles] placed by cell on [grid]. Cells are computed from the constraints, with whole-pixel edges so
 * neighbouring cells never overlap or leave gaps. Each tile is wrapped in a box tagged with its [CellSpot] and measured
 * to exactly its span, so a tile may emit any number of nodes. Children without a spot are laid out over the page.
 * [effects], when given, shift, hide and grow tiles in their layer while a drag is on.
 */
@Composable
fun CellPage(
    tiles: List<HomeTile>,
    grid: Grid,
    modifier: Modifier = Modifier,
    effects: TileEffects? = null,
    tile: @Composable (HomeTile) -> Unit,
) {
    Layout(
        content = {
            tiles.forEach { t ->
                key(t.id) {
                    Box(Modifier.layoutId(CellSpot(t.cell, t.span, t.id, t.z)), propagateMinConstraints = true) { tile(t) }
                }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val cellW = width.toFloat() / grid.columns
        val cellH = height.toFloat() / grid.rows
        val placed = measurables.map { m ->
            val spot = m.layoutId as? CellSpot
            val r = spot?.let { cellRect(it, grid, width, height) } ?: IntRect(0, 0, width, height)
            Triple(m.measure(Constraints.fixed(r.width.coerceAtLeast(0), r.height.coerceAtLeast(0))), r, spot)
        }
        layout(width, height) {
            placed.forEach { (p, r, spot) ->
                val id = spot?.id
                val z = spot?.z?.toFloat() ?: 0f
                if (effects == null || id == null) {
                    p.place(r.left, r.top, z)
                } else {
                    p.placeWithLayer(r.left, r.top, z) {
                        val shift = effects.shiftOf(id, spot.cell)
                        translationX = shift.x * cellW
                        translationY = shift.y * cellH
                        alpha = if (effects.isHidden(id)) 0f else 1f
                        val grow = effects.scaleOf(id)
                        scaleX = grow
                        scaleY = grow
                    }
                }
            }
        }
    }
}

/** The dock: one row of [slots]; each tile sits in slot `cell.x`. */
@Composable
fun DockRow(
    tiles: List<HomeTile>,
    slots: Int,
    modifier: Modifier = Modifier,
    effects: TileEffects? = null,
    tile: @Composable (HomeTile) -> Unit,
) {
    CellPage(tiles, Grid(slots.coerceAtLeast(1), 1), modifier, effects, tile)
}

/** Pixel bounds of [spot] on a [width] × [height] page of [grid] (`:core`'s [cellEdgePx], which a bind's size uses too). */
internal fun cellRect(spot: CellSpot, grid: Grid, width: Int, height: Int): IntRect {
    fun x(column: Int) = cellEdgePx(column, grid.columns, width)
    fun y(row: Int) = cellEdgePx(row, grid.rows, height)
    return IntRect(x(spot.cell.x), y(spot.cell.y), x(spot.cell.x + spot.span.w), y(spot.cell.y + spot.span.h))
}
