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

val PageIndicatorHeight = 20.dp

/**
 * Page dots that follow the pager's position continuously: the dot of the page in view stretches into a pill, and
 * its neighbour grows as it slides in. The pager is read only while drawing, so paging never recomposes this.
 * Hidden (but still taking its space) when there is a single page.
 */
@Composable
fun PageIndicator(pagerState: PagerState, pageCount: Int, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(PageIndicatorHeight)) {
        if (pageCount <= 1) return@Canvas
        val position = pagerState.currentPage + pagerState.currentPageOffsetFraction
        val dot = 6.dp.toPx()
        val active = 20.dp.toPx()
        val gap = 6.dp.toPx()
        val closeness = FloatArray(pageCount) { i -> (1f - abs(i - position)).coerceIn(0f, 1f) }
        val widths = FloatArray(pageCount) { i -> lerp(dot, active, closeness[i]) }
        var x = (size.width - widths.sum() - gap * (pageCount - 1)) / 2f
        val top = (size.height - dot) / 2f
        for (i in 0 until pageCount) {
            drawRoundRect(
                color = color.copy(alpha = lerp(INACTIVE_ALPHA, 1f, closeness[i]) * color.alpha),
                topLeft = Offset(x, top),
                size = Size(widths[i], dot),
                cornerRadius = CornerRadius(dot / 2f),
            )
            x += widths[i] + gap
        }
    }
}

private const val INACTIVE_ALPHA = 0.45f
