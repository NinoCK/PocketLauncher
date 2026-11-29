package io.github.ninock.pocketlauncher.core.layout

import kotlin.math.floor

/** The settings value meaning "work it out from the screen size". */
const val AUTO = 0

/**
 * The ranges the home settings allow. Four columns and four rows at the least (I4: the owner's "the minimum is 4"): a
 * phone's smallest sensible grid, and the narrowest Auto ever picks.
 */
object GridLimits {
    val COLUMNS = 4..8
    val ROWS = 4..10
    val DOCK_SLOTS = 3..7
}

/** Height a home cell needs at the default icon size: a 56dp icon, a one-line label and breathing room. */
const val TARGET_CELL_HEIGHT_DP = 96f

/** About 5 columns on a typical phone (360 dp and wider), 4 below 360 dp, more on wide screens. */
fun defaultColumns(widthDp: Float): Int {
    val columns = when {
        widthDp < 360f -> 4
        widthDp < 600f -> 5
        widthDp < 840f -> 6
        else -> 7
    }
    return columns.coerceIn(GridLimits.COLUMNS)
}

/** As many rows of [TARGET_CELL_HEIGHT_DP] as fit in [gridHeightDp], the height above the dock. */
fun defaultRows(gridHeightDp: Float): Int =
    floor(gridHeightDp.coerceAtLeast(0f) / TARGET_CELL_HEIGHT_DP).toInt().coerceIn(GridLimits.ROWS)

/**
 * The geometry for the user's settings, where [AUTO] (or any value outside its range) means "from the screen":
 * columns from [widthDp], rows from [gridHeightDp], and dock slots equal to the resolved column count.
 */
fun resolveGeometry(columns: Int, rows: Int, dockSlots: Int, widthDp: Float, gridHeightDp: Float): HomeGeometry {
    val c = if (columns in GridLimits.COLUMNS) columns else defaultColumns(widthDp)
    val r = if (rows in GridLimits.ROWS) rows else defaultRows(gridHeightDp)
    val d = if (dockSlots in GridLimits.DOCK_SLOTS) dockSlots else c.coerceIn(GridLimits.DOCK_SLOTS)
    return HomeGeometry(Grid(c, r), DockSpec(d))
}
