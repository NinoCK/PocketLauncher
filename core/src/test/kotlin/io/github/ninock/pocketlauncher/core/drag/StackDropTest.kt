package io.github.ninock.pocketlauncher.core.drag

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.shownMember
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StackDropTest {
    private val grid = Grid(4, 4)
    private val geometry = HomeGeometry(grid, DockSpec(4))

    /** Page p1 is 400×400 px at (0,100): every cell is 100 px square. */
    private val page = TargetArea(DropTarget.Page("p1", grid), Box(0f, 100f, 400f, 500f))

    private fun widget(id: String, x: Int, y: Int, w: Int, h: Int, min: Span? = null) =
        LayoutItem(id, ItemKind.WIDGET, Container.Page("p1"), Cell(x, y), Span(w, h), target = ItemTarget.widget(3, "pkg.$id/pkg.$id.P", 0, min))

    private fun app(id: String, x: Int, y: Int) =
        LayoutItem(id, ItemKind.APP, Container.Page("p1"), Cell(x, y), target = ItemTarget.app(AppKey("pkg.$id", "pkg.$id.Main", 0)))

    private fun layout(vararg items: LayoutItem) = Layout(listOf(Page("p1", 0)), items.toList())

    /** The middle of the 2×2 block whose top left is [cell], nudged by ([dx], [dy]) cells. */
    private fun middle(cell: Cell, dx: Float = 0f, dy: Float = 0f) = Point(cell.x * 100f + 100f + dx * 100f, 100f + cell.y * 100f + 100f + dy * 100f)

    private var next = 0
    private val newId: () -> String = { "new${next++}" }

    /** A 2×2 widget at (0,0) and a 2×2 one at (2,2) being dragged. */
    private val l = layout(widget("t", 0, 0, 2, 2), widget("d", 2, 2, 2, 2))

    @Test fun aWidgetsMiddle_isACandidate_itsEdgesAreNot() {
        val d = l.item("d")!!
        assertEquals("t", stackCandidate(l, d, page, middle(Cell(0, 0))))
        assertEquals("t", stackCandidate(l, d, page, middle(Cell(0, 0), 0.4f, 0.3f)))
        assertNull("near its edge a drop pushes it", stackCandidate(l, d, page, middle(Cell(0, 0), 0.8f, 0f)))
        assertNull("over empty cells", stackCandidate(l, d, page, middle(Cell(2, 0))))
        assertNull(stackCandidate(l, d, null, middle(Cell(0, 0))))
    }

    @Test fun onlyAWidgetThatFits_isACandidate() {
        val wide = layout(widget("t", 0, 0, 2, 2), widget("d", 0, 2, 3, 2))
        assertNull("its minimum is its span, wider than the target", stackCandidate(wide, wide.item("d")!!, page, middle(Cell(0, 0))))
        val shrinks = layout(widget("t", 0, 0, 2, 2), widget("d", 0, 2, 3, 2, min = Span(2, 1)))
        assertEquals("t", stackCandidate(shrinks, shrinks.item("d")!!, page, middle(Cell(0, 0))))
        val icon = layout(widget("t", 0, 0, 2, 2), app("a", 3, 3))
        assertNull(stackCandidate(icon, icon.item("a")!!, page, middle(Cell(0, 0))))
    }

    @Test fun held_makesAStack_otherwiseItPushes() {
        val d = l.item("d")!!
        val at = middle(Cell(0, 0))
        assertEquals(Drop.OnPage("p1", Cell(0, 0)), resolveDrop(l, d, page, at))
        assertEquals(Drop.Stack("t"), resolveDrop(l, d, page, at, held = "t"))
        assertEquals("held over another one: no stack", Drop.OnPage("p1", Cell(0, 0)), resolveDrop(l, d, page, at, held = "x"))
    }

    @Test fun aStackDrop_makesTheStackWhereTheTargetStood_andThePreviewHighlightsIt() {
        val d = l.item("d")!!
        val out = applyDrop(l, d, Drop.Stack("t"), geometry, newId)!!
        val stack = out.items.single { it.kind == ItemKind.STACK }
        assertEquals(Cell(0, 0), stack.cell)
        assertEquals(listOf("t", "d"), out.stackMembers(stack.id).map { it.id })
        assertEquals("d", shownMember(out, stack.id)!!.id)
        assertEquals(DropPreview(emptyMap(), emptyMap(), "t"), previewDrop(l, d, Drop.Stack("t"), geometry))
        // Another widget held over the stack joins it.
        val more = out.copy(items = out.items + widget("e", 2, 2, 2, 2))
        assertEquals(stack.id, stackCandidate(more, more.item("e")!!, page, middle(Cell(0, 0))))
        val joined = applyDrop(more, more.item("e")!!, Drop.Stack(stack.id), geometry, newId)!!
        assertEquals(listOf("t", "d", "e"), joined.stackMembers(stack.id).map { it.id })
    }

    @Test fun aDraggedStack_joinsNothing() {
        val withStack = applyDrop(l, l.item("d")!!, Drop.Stack("t"), geometry, newId)!!.let { it.copy(items = it.items + widget("o", 2, 2, 2, 2)) }
        val stack = withStack.items.single { it.kind == ItemKind.STACK }
        assertNull(stackCandidate(withStack, stack, page, middle(Cell(2, 2))))
    }

    @Test fun aPointJustOutsideAWidget_onAnySide_isNoCandidate_itsMiddleIs() {
        val side = layout(widget("t", 1, 1, 2, 2), widget("d", 3, 3, 1, 1))
        val d = side.item("d")!!
        fun centreOf(cell: Cell) = Point(cell.x * 100f + 50f, 100f + cell.y * 100f + 50f)
        assertNull("left of it", stackCandidate(side, d, page, centreOf(Cell(0, 1))))
        assertNull("right of it", stackCandidate(side, d, page, centreOf(Cell(3, 1))))
        assertNull("above it", stackCandidate(side, d, page, centreOf(Cell(1, 0))))
        assertNull("below it", stackCandidate(side, d, page, centreOf(Cell(1, 3))))
        assertEquals("t", stackCandidate(side, d, page, Point(200f, 300f)))
    }

    @Test fun aWidgetDraggedOverItself_isNoCandidate() {
        val alone = layout(widget("d", 0, 0, 2, 2))
        assertNull(stackCandidate(alone, alone.item("d")!!, page, middle(Cell(0, 0))))
    }

    @Test fun whereWidgetsOverlap_theOneDrawnOnTopIsTheCandidate() {
        val overlapping = layout(widget("under", 0, 0, 2, 2), widget("top", 0, 0, 2, 2).copy(z = 5), widget("d", 2, 2, 2, 2))
        assertEquals("top", stackCandidate(overlapping, overlapping.item("d")!!, page, middle(Cell(0, 0))))
    }
}
