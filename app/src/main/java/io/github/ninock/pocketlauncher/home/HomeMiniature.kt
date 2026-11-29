package io.github.ninock.pocketlauncher.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarPosition
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A miniature of home: page [pageIndex] of [model] with its page dots, the dock and (when shown) the search pill, at
 * [barPosition]. It is laid out at home's real size for [area], with home's own spacing and icon fitting, then scaled
 * down to fit, so it shows exactly what home will show. Touches are swallowed; nothing in it can be pressed.
 */
@Composable
fun HomeMiniature(
    model: HomeModel,
    look: HomeLook,
    pageIndex: Int,
    area: GridArea,
    labelStyle: HomeLabelStyle,
    modifier: Modifier = Modifier,
    barPosition: SearchBarPosition = SearchBarPosition.BOTTOM,
) {
    val width = area.widthDp.dp
    val height = area.heightDp.dp + ReservedBelowGrid
    Box(modifier) {
        Box(Modifier.scaledToFit(width, height)) {
            CompositionLocalProvider(LocalLabelScale provides look.labelScale) {
                HomeFrame(model, look, pageIndex, labelStyle, barPosition)
            }
        }
        // On top of the tiles, so presses never reach them.
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
        )
    }
}

/** Mirrors the column of [HomeWorkspace] for one page. */
@Composable
private fun HomeFrame(model: HomeModel, look: HomeLook, pageIndex: Int, labelStyle: HomeLabelStyle, barPosition: SearchBarPosition) {
    val page = model.pages.getOrNull(pageIndex.coerceIn(0, (model.pages.size - 1).coerceAtLeast(0)))
    val iconDp = look.iconSizeDp.dp
    val noClick: (HomeTile, androidx.compose.ui.unit.IntRect) -> Unit = { _, _ -> }
    val atTop = barPosition == SearchBarPosition.TOP
    Column(Modifier.fillMaxSize()) {
        if (look.searchPillVisible && atTop) {
            SearchPill(
                onClick = {},
                onLongClick = {},
                modifier = Modifier.padding(start = PillSidePadding, end = PillSidePadding, top = PillBottomPadding, bottom = PillTopPadding),
            )
        }
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = PageSidePadding, end = PageSidePadding, top = PageTopPadding),
        ) {
            val grid = model.geometry.grid
            val iconSize = fittedIconSize(iconDp, maxWidth / grid.columns, maxHeight / grid.rows, look.showLabels, look.labelScale)
            if (page != null) {
                CellPage(page.tiles, grid, Modifier.fillMaxSize()) { tile ->
                    HomeTileView(tile, iconSize, look.showLabels, labelStyle, noClick)
                }
            }
        }
        key(pageIndex, model.pages.size) {
            val dots = rememberPagerState(initialPage = pageIndex.coerceAtLeast(0)) { model.pages.size }
            PageIndicator(dots, model.pages.size, labelStyle.color)
        }
        val slots = model.geometry.dock.slots
        BoxWithConstraints(Modifier.fillMaxWidth().height(DockHeight).padding(horizontal = PageSidePadding)) {
            val iconSize = fittedIconSize(iconDp, maxWidth / slots, maxHeight, showLabel = false)
            DockRow(model.dock, slots, Modifier.fillMaxSize()) { tile ->
                HomeTileView(tile, iconSize, showLabel = false, labelStyle = labelStyle, onClick = noClick)
            }
        }
        if (look.searchPillVisible && !atTop) {
            SearchPill(
                onClick = {},
                onLongClick = {},
                modifier = Modifier.padding(start = PillSidePadding, end = PillSidePadding, top = PillTopPadding, bottom = PillBottomPadding),
            )
        }
    }
}

/**
 * Measures the content at [width] × [height] and draws it scaled down (never up) to fit the incoming constraints,
 * keeping its aspect ratio; the modifier takes the scaled size.
 */
private fun Modifier.scaledToFit(width: Dp, height: Dp): Modifier = layout { measurable, constraints ->
    val w = width.roundToPx().coerceAtLeast(1)
    val h = height.roundToPx().coerceAtLeast(1)
    val placeable = measurable.measure(Constraints.fixed(w, h))
    val byWidth = if (constraints.hasBoundedWidth) constraints.maxWidth.toFloat() / w else 1f
    val byHeight = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() / h else 1f
    val scale = min(1f, min(byWidth, byHeight))
    layout((w * scale).roundToInt(), (h * scale).roundToInt()) {
        placeable.placeWithLayer(0, 0) {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}
