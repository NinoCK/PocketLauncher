package io.github.ninock.pocketlauncher.home.widget

import androidx.compose.animation.core.animateRectAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.drag.Box as CellArea
import io.github.ninock.pocketlauncher.core.drag.cellBox
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.widgets.CellBounds
import io.github.ninock.pocketlauncher.core.widgets.ResizeEdge
import io.github.ninock.pocketlauncher.core.widgets.resizeBounds
import io.github.ninock.pocketlauncher.core.widgets.resizeEdges
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Test tags of the resize frame, and of a handle: this prefix plus the edge ("LEFT", "TOP", "RIGHT", "BOTTOM"). */
const val RESIZE_FRAME_TAG = "widget_resize"
const val RESIZE_HANDLE_TAG_PREFIX = "resize:"

/**
 * A widget's resize frame (spec §5.1: "a placed widget shows resize handles after a long press"), over home in the
 * same tree: an outline around the widget with a handle on each edge it can be resized along ([resizeEdges]).
 *
 * A long press shows it together with the widget's menu. It is drawn above the menu, so its handles can be dragged at
 * once; dragging one closes the menu. Only the handles take touches while the menu is up (the menu's scrim takes the
 * rest); once the menu is gone a tap anywhere else closes the frame. Back and HOME close it too.
 *
 * Dragging a handle moves that edge in whole cells (`:core`'s [resizeBounds]: snapped, limited by the provider's
 * minimum and maximum spans, its resize modes and the grid; growing over neighbours pushes them aside with the drop's
 * push logic, as far as the page can make room), the frame springing from cell to cell; letting go writes the new
 * bounds once, through the single writer (the neighbours it covers move then), and the widget then tells its provider
 * its new size. A write that isn't saved springs the frame back to the widget's bounds ([frameAfterResize]).
 */
@Composable
fun WidgetResizeLayer(controller: HomeController, model: HomeModel?) {
    val state = controller.state
    val request = state.resize ?: return
    val layout = model?.layout ?: return
    val item = layout.item(request.itemId)
    if (item == null || (item.container as? Container.Page)?.pageId != request.pageId) {
        // The widget went (removed, moved to another page): nothing to resize.
        LaunchedEffect(request) { state.stopResize() }
        return
    }
    val grid = model.geometry.grid
    val page = controller.drag.targetBounds("page:${request.pageId}") ?: return
    val host = controller.widgets.host
    val widgetId = item.target.widgetId
    val info by produceState(widgetId?.let { host.cachedInfo(it) }, widgetId) {
        if (widgetId != null) value = withContext(Dispatchers.IO) { host.info(widgetId) }
    }
    // Its Padding's inset counts against the provider's sizes, as when it was added.
    val limits = info?.let { controller.widgets.spansFor(host.sizeSpecOf(it), item.widgetPadding) }
    val current = CellBounds(item.cell, item.span)
    // One state for the whole session (the handles' gestures write to it); a saved resize moves it to the new bounds.
    val previewState = remember(request) { mutableStateOf(current) }
    LaunchedEffect(current) { previewState.value = current }
    var preview by previewState
    val area = CellArea(page.left, page.top, page.right, page.bottom)
    val target = cellBox(area, grid, preview.cell, preview.span).let { Rect(it.left, it.top, it.right, it.bottom) }
    val frame = animateRectAsState(target, MaterialTheme.motionScheme.fastSpatialSpec(), label = "resizeFrame")
    val latestLayout by rememberUpdatedState(layout)
    val latestLimits by rememberUpdatedState(limits)
    val latestCurrent by rememberUpdatedState(current)
    val cell = Offset(page.width / grid.columns, page.height / grid.rows)

    val edges = limits?.let { resizeEdges(item.span, it.minSpan, it.maxSpan) }.orEmpty()
    val menuUp = state.menu != null
    val scheme = MaterialTheme.colorScheme
    val handleLabels = mapOf(
        ResizeEdge.LEFT to stringResource(R.string.a11y_resize_left),
        ResizeEdge.TOP to stringResource(R.string.a11y_resize_top),
        ResizeEdge.RIGHT to stringResource(R.string.a11y_resize_right),
        ResizeEdge.BOTTOM to stringResource(R.string.a11y_resize_bottom),
    )
    Layout(
        content = {
            Box(
                Modifier
                    .layoutId(FRAME)
                    .testTag(RESIZE_FRAME_TAG)
                    .border(2.dp, scheme.primary, RoundedCornerShape(FrameCorner)),
            )
            for (edge in edges) {
                Box(
                    Modifier
                        .layoutId(edge)
                        .size(HandleTouch)
                        .testTag(RESIZE_HANDLE_TAG_PREFIX + edge.name)
                        .semantics { contentDescription = handleLabels.getValue(edge) }
                        // A tap on a handle is the handle's: it doesn't close the frame.
                        .pointerInput(Unit) { detectTapGestures { } }
                        .pointerInput(request, edge, cell) {
                            var moved = 0f
                            detectDragGestures(
                                onDragStart = {
                                    moved = 0f
                                    // The long press's menu gives way to the resize.
                                    state.closeMenu()
                                },
                                onDrag = { change, delta ->
                                    change.consume()
                                    moved += if (edge == ResizeEdge.LEFT || edge == ResizeEdge.RIGHT) delta.x else delta.y
                                    val size = if (edge == ResizeEdge.LEFT || edge == ResizeEdge.RIGHT) cell.x else cell.y
                                    val cells = if (size > 0f) (moved / size).roundToInt() else 0
                                    val limit = latestLimits ?: return@detectDragGestures
                                    resizeBounds(latestLayout, request.itemId, edge, cells, limit.minSpan, limit.maxSpan, grid)?.let { preview = it }
                                },
                                onDragEnd = {
                                    val written = preview
                                    if (written != latestCurrent) {
                                        controller.resizeTo(request.itemId, written) { result ->
                                            previewState.value = frameAfterResize(result, written, latestCurrent)
                                        }
                                    }
                                },
                                onDragCancel = { preview = latestCurrent },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(HandleSize)
                            .background(scheme.primary, CircleShape)
                            .border(3.dp, scheme.onPrimary, CircleShape),
                    )
                }
            }
        },
        modifier = Modifier
            .fillMaxSize()
            // Without the menu, a tap anywhere but on a handle closes the frame (and doesn't reach home underneath).
            // With it, only the handles take touches: the rest goes to the menu and its scrim below.
            .then(if (menuUp) Modifier else Modifier.pointerInput(request) { detectTapGestures { state.stopResize() } }),
    ) { measurables, constraints ->
        // Read in the layout pass: the frame's spring never recomposes anything.
        val r = frame.value
        val touch = HandleTouch.roundToPx()
        val placeables = measurables.map { m ->
            val id = m.layoutId
            m to if (id == FRAME) {
                m.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(0), r.height.roundToInt().coerceAtLeast(0)))
            } else {
                m.measure(Constraints.fixed(touch, touch))
            }
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            for ((m, p) in placeables) {
                val (x, y) = when (m.layoutId) {
                    ResizeEdge.LEFT -> r.left to r.center.y
                    ResizeEdge.RIGHT -> r.right to r.center.y
                    ResizeEdge.TOP -> r.center.x to r.top
                    ResizeEdge.BOTTOM -> r.center.x to r.bottom
                    else -> null to null
                }
                if (x == null || y == null) p.place(r.left.roundToInt(), r.top.roundToInt()) else p.place((x - touch / 2f).roundToInt(), (y - touch / 2f).roundToInt())
            }
        }
    }
}

private const val FRAME = "frame"
private val FrameCorner = 16.dp
private val HandleSize = 20.dp
private val HandleTouch = 48.dp
