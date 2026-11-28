package io.github.ninock.pocketlauncher.home.widget

import io.github.ninock.pocketlauncher.core.widgets.CellBounds
import io.github.ninock.pocketlauncher.data.EditResult

/**
 * Where the resize frame stands once the write of [written] answered [result]: at [written] when it was saved (the
 * widget follows within a frame), else back at the widget's own bounds [current]: a refused write ("Couldn't save the
 * change"), one the layout declined (no room) or one that changed nothing springs the frame back, as every refused
 * edit springs back.
 */
fun frameAfterResize(result: EditResult, written: CellBounds, current: CellBounds): CellBounds =
    if (result is EditResult.Saved) written else current
