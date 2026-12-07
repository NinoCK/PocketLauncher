package io.github.ninock.pocketlauncher.core.drag

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.DockSpec
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dragging and dropping with large folders (2×2): they move like a 2×2 item, and take icons dropped on them. */
class LargeFolderDropTest {
    private val grid = Grid(4, 4)
    private val geometry = HomeGeometry(grid, DockSpec(4))

    /** Page p1 is 400×400 px at (0,100): every cell is 100 px square. The dock is 400×100 px at (0,500). */
    private val page = TargetArea(DropTarget.Page("p1", grid), Box(0f, 100f, 400f, 500f))
    private val dock = TargetArea(DropTarget.Dock(4), Box(0f, 500f, 400f, 600f))

    private fun app(id: String, x: Int = 0, y: Int = 0) =
        LayoutItem(id, ItemKind.APP, Container.Page("p1"), Cell(x, y), target = ItemTarget.app(AppKey("pkg.$id", "pkg.$id.Main", 0)))

    private fun member(id: String, rank: Int) = app(id).copy(container = Container.Folder("f"), rank = rank)

    /** Folder f, Large · 4, at the top left (cells 0..1 × 0..1, so 0..200 × 100..300 px), holding m1 and m2. */
    private val withFolder = Layout(
        listOf(Page("p1", 0)),
        listOf(
            LayoutItem("f", ItemKind.FOLDER, Container.Page("p1"), Cell(0, 0), Span(2, 2), folderStyle = FolderStyle.LARGE_4),
            member("m1", 0),
            member("m2", 1),
            app("a", x = 3, y = 3),
        ),
    )

    private val ids = generateSequence(0) { it + 1 }.map { "new$it" }.iterator()
    private val newId: () -> String = { ids.next() }

    @Test fun anIconDroppedOnALargeFolder_joinsIt() {
        val dragged = withFolder.item("a")!!
        // The folder's centre, and the middle of each of its four cells: all inside its join radius.
        for (p in listOf(Point(100f, 200f), Point(50f, 150f), Point(150f, 250f), Point(150f, 150f), Point(50f, 250f))) {
            assertEquals("at $p", Drop.Join("f"), resolveDrop(withFolder, dragged, page, p))
        }
        val after = requireNotNull(applyDrop(withFolder, dragged, Drop.Join("f"), geometry, newId))
        assertEquals(listOf("m1", "m2", "a"), after.folderMembers("f").map { it.id })
        assertEquals("the folder stays large", FolderStyle.LARGE_4, after.item("f")!!.folderStyle)
        assertEquals(Span(2, 2), after.item("f")!!.span)
    }

    @Test fun oneOfItsOwnApps_droppedBackOnALargeFolder_staysWhereItWas() {
        val dragged = withFolder.item("m1")!!
        val drop = resolveDrop(withFolder, dragged, page, Point(100f, 200f))
        assertEquals(Drop.InFolder("f", 0), drop)
        assertEquals("nothing changes", withFolder, applyDrop(withFolder, dragged, drop, geometry, newId))
        // The preview moves nothing either: the other app keeps its own rank.
        assertEquals(DropPreview(emptyMap(), mapOf("m2" to 1), null), previewDrop(withFolder, dragged, drop, geometry))
        // Dragged out onto the page instead, it leaves the folder (which dissolves into its last app).
        val out = requireNotNull(applyDrop(withFolder, dragged, resolveDrop(withFolder, dragged, page, Point(350f, 150f)), geometry, newId))
        assertEquals(Container.Page("p1"), out.item("m1")!!.container)
        assertEquals("one app left: the folder dissolved", null, out.item("f"))
    }

    @Test fun anIconDroppedOnALargeFoldersRim_pushesItAside() {
        val drop = resolveDrop(withFolder, withFolder.item("a")!!, page, Point(195f, 105f))
        assertTrue("near the corner: $drop", drop is Drop.OnPage)
    }

    @Test fun aLargeFolder_movesAndDropsLikeATwoByTwoItem() {
        val dragged = withFolder.item("f")!!
        // Its picture's centre on the corner shared by cells (1,1), (2,1), (1,2) and (2,2): it lands at (1,1).
        val drop = resolveDrop(withFolder, dragged, page, Point(200f, 300f))
        assertEquals(Drop.OnPage("p1", Cell(1, 1)), drop)
        val after = requireNotNull(applyDrop(withFolder, dragged, drop, geometry, newId))
        val f = after.item("f")!!
        assertEquals(Cell(1, 1), f.cell)
        assertEquals(Span(2, 2), f.span)
        assertEquals(FolderStyle.LARGE_4, f.folderStyle)
        assertEquals(listOf("m1", "m2"), after.folderMembers("f").map { it.id })
        // Never merged into an app, nor into another folder: it is not an icon.
        assertEquals(Drop.OnPage("p1", Cell(2, 2)), resolveDrop(withFolder, dragged, page, Point(350f, 450f)))
    }

    @Test fun aLargeFolder_isRefusedByTheDock_likeAWidget() {
        assertEquals(Drop.Nowhere, resolveDrop(withFolder, withFolder.item("f")!!, dock, Point(50f, 550f)))
    }

    @Test fun aLargeFolder_onANewPage_keepsItsSize() {
        val area = TargetArea(DropTarget.NewPage(grid), Box(400f, 100f, 800f, 500f))
        val dragged = withFolder.item("f")!!
        val drop = resolveDrop(withFolder, dragged, area, Point(600f, 300f))
        assertEquals(Drop.OnNewPage(Cell(1, 1)), drop)
        val after = requireNotNull(applyDrop(withFolder, dragged, drop, geometry, newId))
        assertEquals(Span(2, 2), after.item("f")!!.span)
        assertEquals(2, after.pages.size)
    }

    @Test fun aWidgetOverALargeFoldersMiddle_pushesIt_itNeverJoins() {
        val widget = LayoutItem("w", ItemKind.WIDGET, Container.Page("p1"), Cell(3, 2), Span.ONE, target = ItemTarget.widget(3, "pkg.w/pkg.w.P", 0))
        val drop = resolveDrop(withFolder, widget, page, Point(100f, 200f))
        assertTrue("$drop", drop is Drop.OnPage)
    }

    @Test fun aNewApp_droppedOnALargeFolder_joinsIt() {
        assertEquals(Drop.Join("f"), resolveDrop(withFolder, app("new"), page, Point(100f, 200f)))
    }

    @Test fun anAppOfAnotherFolder_droppedOnALargeFolder_joinsIt_itIsNotItsOwn() {
        val other = Layout(
            withFolder.pages,
            withFolder.items + listOf(
                LayoutItem("g", ItemKind.FOLDER, Container.Page("p1"), Cell(3, 0)),
                app("g1").copy(container = Container.Folder("g"), rank = 0),
                app("g2").copy(container = Container.Folder("g"), rank = 1),
            ),
        )
        assertEquals(Drop.Join("f"), resolveDrop(other, other.item("g1")!!, page, Point(100f, 200f)))
    }
}
