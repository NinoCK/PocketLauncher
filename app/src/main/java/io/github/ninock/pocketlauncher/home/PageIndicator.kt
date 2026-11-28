package io.github.ninock.pocketlauncher.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.min

val PageIndicatorHeight = 20.dp

/**
 * Page dots that follow the pager's position continuously: the dot of the page in view stretches into a pill, and
 * its neighbour grows as it slides in. The pager is read only while drawing, so paging never recomposes this.
 * Hidden (but still taking its space) when there is a single page.
 *
 * [extra] is how far the page after the last (the add-page slot, or a drag's new page) is there, from 0 to 1, read
 * while drawing: its dot grows in from nothing and fades in, the others sliding aside to make room, so the dots come
 * in with edit mode's progress and go with it.
 */
@Composable
fun PageIndicator(pagerState: PagerState, pageCount: Int, color: Color, modifier: Modifier = Modifier, extra: () -> Float = { 0f }) {
    Canvas(modifier.fillMaxWidth().height(PageIndicatorHeight)) {
        val extraIn = extra().coerceIn(0f, 1f)
        val count = pageCount + if (extraIn > 0f) 1 else 0
        if (count <= 1) return@Canvas
        // A single page shows dots only with the extra one, so they fade in together with it.
        val shown = if (pageCount <= 1) extraIn else 1f
        val position = pagerState.currentPage + pagerState.currentPageOffsetFraction
        val dot = 6.dp.toPx()
        val active = 20.dp.toPx()
        val gap = 6.dp.toPx()
        // How far each dot is there: the extra one grows with its progress, its gap with it.
        val presence = FloatArray(count) { i -> if (i == pageCount) extraIn else 1f }
        val closeness = FloatArray(count) { i -> (1f - abs(i - position)).coerceIn(0f, 1f) }
        val widths = FloatArray(count) { i -> lerp(dot, active, closeness[i]) * presence[i] }
        var total = widths.sum()
        for (i in 1 until count) total += gap * presence[i]
        var x = (size.width - total) / 2f
        val top = (size.height - dot) / 2f
        for (i in 0 until count) {
            if (i > 0) x += gap * presence[i]
            drawRoundRect(
                color = color.copy(alpha = lerp(INACTIVE_ALPHA, 1f, closeness[i]) * color.alpha * presence[i] * shown),
                topLeft = Offset(x, top),
                size = Size(widths[i], dot),
                cornerRadius = CornerRadius(min(dot, widths[i]) / 2f),
            )
            x += widths[i]
        }
    }
}

private const val INACTIVE_ALPHA = 0.45f
