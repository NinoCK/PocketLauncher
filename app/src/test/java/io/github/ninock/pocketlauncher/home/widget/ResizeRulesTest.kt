package io.github.ninock.pocketlauncher.home.widget

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.widgets.CellBounds
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.data.Refusal
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the resize frame stands after its write: at the new bounds only once they are saved. */
class ResizeRulesTest {
    private val current = CellBounds(Cell(0, 0), Span(2, 2))
    private val written = CellBounds(Cell(0, 0), Span(4, 2))

    @Test fun aSavedResize_keepsTheFrameAtTheNewBounds() {
        assertEquals(written, frameAfterResize(EditResult.Saved(Layout.EMPTY, Layout.EMPTY), written, current))
    }

    @Test fun aRefusedResize_springsTheFrameBack() {
        // A read-only session, a full disk: "Couldn't save the change", and the frame matches the widget again.
        assertEquals(current, frameAfterResize(EditResult.Refused(Layout.EMPTY, Refusal.READ_ONLY), written, current))
        assertEquals(current, frameAfterResize(EditResult.Refused(Layout.EMPTY, Refusal.WRITE_FAILED), written, current))
    }

    @Test fun aResizeTheLayoutDeclined_orThatChangedNothing_springsBack() {
        assertEquals(current, frameAfterResize(EditResult.NotPossible(Layout.EMPTY), written, current))
        assertEquals(current, frameAfterResize(EditResult.Unchanged(Layout.EMPTY), written, current))
    }
}
