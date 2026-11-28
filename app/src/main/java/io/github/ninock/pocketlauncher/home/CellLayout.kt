package io.github.ninock.pocketlauncher.home

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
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

/** Room a tile keeps around its icon inside a cell. */
private val CellPadding = 8.dp

/** Height of a one-line label plus the gap above it. */
val LabelHeight = 20.dp

/**
 * The icon size that fits a cell of [cellWidth] × [cellHeight]: the configured [wantedSize], shrunk when the cell is
 * too small for it (and its label, when shown).
 */
fun fittedIconSize(wantedSize: Dp, cellWidth: Dp, cellHeight: Dp, showLabel: Boolean): Dp {
    val label = if (showLabel) LabelHeight else 0.dp
    return min(wantedSize, min(cellWidth - CellPadding, cellHeight - label - CellPadding)).coerceAtLeast(16.dp)
}

/** Where a child of [CellPage] goes, carried as its layout id so placement never depends on child order. */
@Immutable
data class CellSpot(val cell: Cell, val span: Span)

/**
 * One home page: [tiles] placed by cell on [grid]. Cells are computed from the constraints, with whole-pixel edges so
 * neighbouring cells never overlap or leave gaps. Each tile is wrapped in a box tagged with its [CellSpot] and measured
 * to exactly its span, so a tile may emit any number of nodes. Children without a spot are laid out over the page.
 */
@Composable
fun CellPage(
    tiles: List<HomeTile>,
    grid: Grid,
    modifier: Modifier = Modifier,
    tile: @Composable (HomeTile) -> Unit,
) {
    Layout(
        content = {
            tiles.forEach { t ->
                key(t.id) {
                    Box(Modifier.layoutId(CellSpot(t.cell, t.span)), propagateMinConstraints = true) { tile(t) }
                }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val placed = measurables.map { m ->
            val spot = m.layoutId as? CellSpot
            val r = spot?.let { cellRect(it, grid, width, height) } ?: IntRect(0, 0, width, height)
            m.measure(Constraints.fixed(r.width.coerceAtLeast(0), r.height.coerceAtLeast(0))) to r
        }
        layout(width, height) {
            placed.forEach { (p, r) -> p.place(r.left, r.top) }
        }
    }
}

/** The dock: one row of [slots]; each tile sits in slot `cell.x`. */
@Composable
fun DockRow(
    tiles: List<HomeTile>,
    slots: Int,
    modifier: Modifier = Modifier,
    tile: @Composable (HomeTile) -> Unit,
) {
    CellPage(tiles, Grid(slots.coerceAtLeast(1), 1), modifier, tile)
}

/** Pixel bounds of [spot] on a [width] × [height] page of [grid]. */
internal fun cellRect(spot: CellSpot, grid: Grid, width: Int, height: Int): IntRect {
    fun x(column: Int) = (column.coerceIn(0, grid.columns).toLong() * width / grid.columns).toInt()
    fun y(row: Int) = (row.coerceIn(0, grid.rows).toLong() * height / grid.rows).toInt()
    return IntRect(x(spot.cell.x), y(spot.cell.y), x(spot.cell.x + spot.span.w), y(spot.cell.y + spot.span.h))
}
