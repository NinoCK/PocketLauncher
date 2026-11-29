package io.github.ninock.pocketlauncher.home.widget

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.widgets.CellSize
import io.github.ninock.pocketlauncher.core.widgets.widgetInsetDp

/**
 * A home widget's Padding (I4): with [padding] on, the widget is drawn inset from the edges of the cells it covers
 * (`:core`'s [widgetInsetDp], about an icon's margin in its cell, worked out from the cells this tile is laid out on,
 * [span] of them), so it no longer looks bigger than the icons around it; off, it fills its cells edge to edge. The
 * widget's view is laid out at the inset size, so that is the size it reports to its provider.
 */
fun Modifier.widgetInset(span: Span, padding: Boolean): Modifier = if (!padding) {
    this
} else {
    layout { measurable, constraints ->
        if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
            val placeable = measurable.measure(constraints)
            return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        val cell = CellSize(constraints.maxWidth.toDp().value / span.w, constraints.maxHeight.toDp().value / span.h)
        val inset = widgetInsetDp(cell, padding = true).dp.roundToPx()
        val placeable = measurable.measure(constraints.offset(-2 * inset, -2 * inset))
        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(inset, inset) }
    }
}
