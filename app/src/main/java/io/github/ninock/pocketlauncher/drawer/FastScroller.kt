package io.github.ninock.pocketlauncher.drawer

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.core.drawer.Section
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val StripWidth = 28.dp
private val BubbleSize = 64.dp

/** The section index under a touch at [y] in a strip [height] tall holding [count] letters. */
internal fun sectionIndexAt(y: Float, height: Float, count: Int): Int =
    floor(y / height * count).toInt().coerceIn(0, count - 1)

/**
 * A letter strip on the right edge. Pressing or dragging on it jumps the grid to that section and shows a letter bubble.
 * [headerCount] is the number of grid items before the first app.
 */
@Composable
fun FastScroller(
    sections: List<Section>,
    gridState: LazyGridState,
    headerCount: Int,
    modifier: Modifier = Modifier,
) {
    if (sections.isEmpty()) return
    val scope = rememberCoroutineScope()
    var heightPx by remember { mutableFloatStateOf(1f) }
    var active by remember { mutableStateOf(false) }
    var fingerY by remember { mutableFloatStateOf(0f) }
    var index by remember { mutableIntStateOf(0) }

    Box(modifier) {
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(StripWidth)
                .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(sections, headerCount) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        var last = -1
                        fun jumpTo(y: Float) {
                            fingerY = y.coerceIn(0f, heightPx)
                            val i = sectionIndexAt(y, heightPx, sections.size)
                            index = i
                            if (i != last) {
                                last = i
                                scope.launch { gridState.scrollToItem(sections[i].firstIndex + headerCount) }
                            }
                        }
                        active = true
                        try {
                            jumpTo(down.position.y)
                            drag(down.id) { change ->
                                change.consume()
                                jumpTo(change.position.y)
                            }
                        } finally {
                            active = false
                        }
                    }
                },
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            sections.forEach { section ->
                Text(
                    section.letter,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (active) {
            val bubbleShape = MaterialShapes.Cookie9Sided.toShape()
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = StripWidth + 8.dp)
                    .offset { IntOffset(0, (fingerY - BubbleSize.toPx() / 2).roundToInt()) }
                    .size(BubbleSize)
                    .clip(bubbleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    sections[index.coerceIn(0, sections.size - 1)].letter,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}
