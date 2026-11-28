package io.github.ninock.pocketlauncher.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.core.layout.Grid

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

/**
 * One home page: [tiles] placed by cell on [grid]. Cells are computed from the constraints, with whole-pixel edges so
 * neighbouring cells never overlap or leave gaps. Each tile is measured to exactly its span.
 */
@Composable
fun CellPage(
    tiles: List<HomeTile>,
    grid: Grid,
    modifier: Modifier = Modifier,
    tile: @Composable (HomeTile) -> Unit,
) {
    Layout(
        content = { tiles.forEach { t -> key(t.id) { tile(t) } } },
        modifier = modifier,
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val rects = tiles.map { cellRect(it, grid, width, height) }
        val placeables = measurables.mapIndexed { i, m ->
            val r = rects[i]
            m.measure(Constraints.fixed(r.width.coerceAtLeast(0), r.height.coerceAtLeast(0)))
        }
        layout(width, height) {
            placeables.forEachIndexed { i, p -> p.place(rects[i].left, rects[i].top) }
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

/** Pixel bounds of [tile] on a [width] × [height] page of [grid]. */
internal fun cellRect(tile: HomeTile, grid: Grid, width: Int, height: Int): IntRect {
    fun x(column: Int) = (column.coerceIn(0, grid.columns).toLong() * width / grid.columns).toInt()
    fun y(row: Int) = (row.coerceIn(0, grid.rows).toLong() * height / grid.rows).toInt()
    return IntRect(x(tile.cell.x), y(tile.cell.y), x(tile.cell.x + tile.span.w), y(tile.cell.y + tile.span.h))
}
