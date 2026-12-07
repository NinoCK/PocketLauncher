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
import io.github.ninock.pocketlauncher.core.layout.planMove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DropTest {
    private val grid = Grid(4, 4)
    private val geometry = HomeGeometry(grid, DockSpec(4))

    /** Page p1 is 400×400 px at (0,100): every cell is 100 px square. The dock is 400×100 px at (0,500). */
    private val pageBox = Box(0f, 100f, 400f, 500f)
    private val dockBox = Box(0f, 500f, 400f, 600f)
    private val page = TargetArea(DropTarget.Page("p1", grid), pageBox)
    private val dock = TargetArea(DropTarget.Dock(4), dockBox)
    private val remove = TargetArea(DropTarget.Remove, Box(0f, 0f, 200f, 80f))
    private val uninstall = TargetArea(DropTarget.Uninstall, Box(200f, 0f, 400f, 80f))

    private fun app(id: String, x: Int = 0, y: Int = 0, page: String = "p1") =
        LayoutItem(id, ItemKind.APP, Container.Page(page), Cell(x, y), target = ItemTarget.app(AppKey("pkg.$id", "pkg.$id.Main", 0)))

    private fun docked(id: String, slot: Int) = app(id).copy(container = Container.Dock, cell = Cell(slot, 0))

    private fun member(id: String, folder: String, rank: Int) = app(id).copy(container = Container.Folder(folder), rank = rank)

    private fun folder(id: String, x: Int, y: Int = 0) = LayoutItem(id, ItemKind.FOLDER, Container.Page("p1"), Cell(x, y))

    private fun widget(id: String, x: Int, y: Int, w: Int, h: Int) =
        LayoutItem(id, ItemKind.WIDGET, Container.Page("p1"), Cell(x, y), Span(w, h), target = ItemTarget.widget(3, "pkg.w/pkg.w.P", 0))

    private fun layout(vararg items: LayoutItem, pages: List<String> = listOf("p1")) =
        Layout(pages.mapIndexed { i, id -> Page(id, i) }, items.toList())

    /** The centre of [cell] on p1, nudged by ([dx], [dy]) cells. */
    private fun at(cell: Cell, dx: Float = 0f, dy: Float = 0f) = Point(cell.x * 100f + 50f + dx * 100f, 100f + cell.y * 100f + 50f + dy * 100f)

    private val newIds = generateSequence(0) { it + 1 }.map { "new$it" }.iterator()
    private val newId: () -> String = { newIds.next() }

    // Which target a point hits.

    @Test fun hitTest_topTargetsUseTheFinger_theRestThePicturesCentre() {
        val areas = listOf(page, dock, remove, uninstall)
        assertEquals(remove, hitTest(areas, Point(50f, 40f), Point(50f, 120f)))
        // Only a finger on the pill itself: above it (the status bar) is not a drop on Remove.
        val lowered = TargetArea(DropTarget.Remove, Box(0f, 30f, 200f, 80f))
        assertNull(hitTest(listOf(page, lowered), Point(50f, 5f), Point(50f, 20f)))
        assertEquals(uninstall, hitTest(areas, Point(300f, 40f), Point(300f, 120f)))
        assertEquals(page, hitTest(areas, Point(50f, 90f), Point(50f, 150f)))
        assertEquals(dock, hitTest(areas, Point(50f, 450f), Point(50f, 550f)))
        assertNull(hitTest(areas, Point(50f, 650f), Point(50f, 700f)))
    }

    /**
     * The real geometry of the review's scenario (status bar 32 px, pills at 36..88, density 1): while dragging, home
     * shrinks the pages so their top edge clears the pills. A drag over a first-row icon then reaches the page and
     * makes a folder; only a finger on the pill itself removes.
     */
    @Test fun firstRowDrops_reachThePage_onceThePagesClearTheTargets() {
        val pill = TargetArea(DropTarget.Remove, Box(16f, 36f, 196f, 88f))
        val bin = TargetArea(DropTarget.Uninstall, Box(204f, 36f, 384f, 88f))
        val height = 600f
        val clearance = 52f
        val shift = pageScale(height, edit = 0f, drag = 1f, clearance = clearance).topShift(height)
        assertTrue("the pages' top moves down by the clearance", shift >= clearance - 0.01f)
        // Unshrunk, the grid would start at 40, under the pills; shrunk, at 40 + shift, below them.
        val gridTop = 40f + shift
        assertTrue(gridTop >= pill.bounds.bottom)
        val shrunk = TargetArea(DropTarget.Page("p1", grid), Box(8f, gridTop, 392f, gridTop + 400f))
        val l = layout(app("a", 1, 0), app("b", 3, 3))
        val areas = listOf(pill, bin, shrunk)
        // The picture over the first-row icon "a"; the finger, holding the icon's top half, is just above it.
        val iconCentre = Point(8f + 96f * 1.5f, gridTop + 40f)
        val finger = Point(iconCentre.x, iconCentre.y - 20f)
        val hit = hitTest(areas, finger, iconCentre)
        assertEquals(shrunk, hit)
        assertEquals(Drop.Merge("a"), resolveDrop(l, l.item("b")!!, hit, iconCentre))
        // A deliberate drop: the finger on the pill.
        assertEquals(pill, hitTest(areas, Point(100f, 60f), Point(100f, 80f)))
        assertEquals(bin, hitTest(areas, Point(300f, 60f), Point(300f, 80f)))
    }

    @Test fun hitTest_usesOnlyTheVisiblePartOfAPage() {
        // In edit mode the next page's whole area starts at 370, but the pager shows nothing past 370.
        val next = TargetArea(DropTarget.Page("p2", grid), Box(370f, 100f, 770f, 500f), Box(370f, 100f, 770f, 500f).clippedTo(Box(30f, 100f, 370f, 500f)))
        assertNull(hitTest(listOf(next), Point(380f, 200f), Point(380f, 200f)))
        val partly = TargetArea(DropTarget.Page("p2", grid), Box(300f, 100f, 700f, 500f), Box(300f, 100f, 700f, 500f).clippedTo(Box(0f, 100f, 400f, 500f)))
        assertEquals(partly, hitTest(listOf(partly), Point(350f, 200f), Point(350f, 200f)))
        assertNull(hitTest(listOf(partly), Point(450f, 200f), Point(450f, 200f)))
    }

    @Test fun edgeFlip_takesTheSideFromTheFingerAlone_levelWithThePager() {
        val pager = Box(0f, 100f, 400f, 500f)
        assertEquals(-1, edgeFlip(Point(3f, 300f), 400f, pager, 24f))
        assertEquals(1, edgeFlip(Point(398f, 300f), 400f, pager, 24f))
        assertEquals(0, edgeFlip(Point(200f, 300f), 400f, pager, 24f))
        assertEquals("over the dock", 0, edgeFlip(Point(3f, 550f), 400f, pager, 24f))
        assertEquals(0, edgeFlip(Point(3f, 300f), 400f, null, 24f))
    }

    @Test fun pageScale_editModeAlone_dragAlone_andBoth() {
        val h = 600f
        assertEquals(PageScale(1f, EDIT_PAGE_PIVOT_Y), pageScale(h, 0f, 0f, 52f))
        assertEquals(PageScale(EDIT_PAGE_SCALE, EDIT_PAGE_PIVOT_Y), pageScale(h, 1f, 0f, 52f))
        val drag = pageScale(h, 0f, 1f, 52f)
        assertEquals(52f, drag.topShift(h), 0.01f)
        assertEquals("the bottom stays put", 0f, drag.bottomShift(h), 0.01f)
        val both = pageScale(h, 1f, 1f, 52f)
        assertEquals(EDIT_PAGE_SCALE, both.scale, 0.0001f)
        assertTrue(both.topShift(h) >= 52f - 0.01f)
        // Halfway through the drag's spring the top has moved half the way.
        assertEquals(26f, pageScale(h, 0f, 0.5f, 52f).topShift(h), 0.01f)
        assertEquals("never more than 30 % of tiny pages", 30f, pageScale(100f, 0f, 1f, 52f).topShift(100f), 0.01f)
    }

    @Test fun hitTest_anOpenFolderComesBeforeThePageUnderIt() {
        val card = TargetArea(DropTarget.FolderGrid("f", 2, 100f, 100f, 100f, 200f), Box(100f, 200f, 300f, 400f))
        assertEquals(card, hitTest(listOf(page, card), Point(150f, 250f), Point(150f, 250f)))
        assertEquals(page, hitTest(listOf(page, card), Point(50f, 250f), Point(50f, 250f)))
    }

    @Test fun cellGeometry() {
        assertEquals(Cell(2, 1), cellAt(pageBox, grid, Point(250f, 260f)))
        assertEquals("clamped", Cell(3, 3), cellAt(pageBox, grid, Point(900f, 900f)))
        // A 2×2 centred at the corner between cells (1,1) and (2,2) starts at (1,1).
        assertEquals(Cell(1, 1), cellForSpan(pageBox, grid, Span(2, 2), Point(200f, 300f)))
        assertEquals("kept inside", Cell(2, 2), cellForSpan(pageBox, grid, Span(2, 2), Point(399f, 499f)))
        assertTrue(nearCentre(pageBox, grid, Cell(1, 1), at(Cell(1, 1), 0.2f, 0.2f), MERGE_RADIUS))
        assertFalse(nearCentre(pageBox, grid, Cell(1, 1), at(Cell(1, 1), 0.3f, 0.3f), MERGE_RADIUS))
    }

    @Test fun edgeSides() {
        assertEquals(-1, edgeSide(10f, 400f, 24f))
        assertEquals(0, edgeSide(200f, 400f, 24f))
        assertEquals(1, edgeSide(390f, 400f, 24f))
    }

    // Folder vs move vs push.

    @Test fun nearAnIconsCentre_makesAFolder_offCentre_pushesIt() {
        val l = layout(app("a", 1, 1), app("b", 3, 3))
        val b = l.item("b")!!
        assertEquals(Drop.Merge("a"), resolveDrop(l, b, page, at(Cell(1, 1), 0.1f, -0.1f)))
        assertEquals(Drop.OnPage("p1", Cell(1, 1)), resolveDrop(l, b, page, at(Cell(1, 1), 0.45f, 0f)))
    }

    @Test fun nearAFoldersCentre_joinsIt() {
        val l = layout(folder("f", 2, 0), member("m1", "f", 0), member("m2", "f", 1), app("a", 0, 3))
        assertEquals(Drop.Join("f"), resolveDrop(l, l.item("a")!!, page, at(Cell(2, 0))))
    }

    @Test fun anEmptyCell_isAPlainMove() {
        val l = layout(app("a", 0, 0))
        assertEquals(Drop.OnPage("p1", Cell(3, 2)), resolveDrop(l, l.item("a")!!, page, at(Cell(3, 2))))
    }

    @Test fun foldersAndWidgets_neverMerge_theyPush() {
        val l = layout(folder("f", 0, 0), member("m1", "f", 0), member("m2", "f", 1), app("a", 1, 0), widget("w", 2, 2, 2, 2))
        assertEquals(Drop.OnPage("p1", Cell(1, 0)), resolveDrop(l, l.item("f")!!, page, at(Cell(1, 0))))
        // The widget's centre over cell (0,0)'s corner lands its top left at (0,0).
        assertEquals(Drop.OnPage("p1", Cell(0, 0)), resolveDrop(l, l.item("w")!!, page, Point(100f, 200f)))
    }

    @Test fun aNewItemFromTheDrawer_mergesToo() {
        val l = layout(app("a", 0, 0))
        val fromDrawer = app("new")
        assertEquals(Drop.Merge("a"), resolveDrop(l, fromDrawer, page, at(Cell(0, 0))))
    }

    @Test fun aFullPage_hasNowhereToPut_aNewItem() {
        val full = (0 until 4).flatMap { y -> (0 until 4).map { x -> app("f$x$y", x, y) } }
        val l = layout(*full.toTypedArray())
        assertEquals(Drop.Nowhere, resolveDrop(l, app("new"), page, at(Cell(1, 1), 0.45f, 0.45f)))
        // An item of the page itself always has its own cell.
        assertEquals(Drop.OnPage("p1", Cell(2, 2)), resolveDrop(l, l.item("f00")!!, page, at(Cell(2, 2), 0.45f, 0.45f)))
    }

    @Test fun dock_mergesNearAnIcon_otherwiseTakesTheSlot_unlessFull() {
        val l = layout(docked("d0", 0), docked("d1", 1), app("a", 0, 0))
        val a = l.item("a")!!
        assertEquals(Drop.Merge("d1"), resolveDrop(l, a, dock, Point(150f, 550f)))
        assertEquals(Drop.InDock(1), resolveDrop(l, a, dock, Point(190f, 550f)))
        assertEquals(Drop.InDock(3), resolveDrop(l, a, dock, Point(350f, 550f)))
        val full = layout(docked("d0", 0), docked("d1", 1), docked("d2", 2), docked("d3", 3), app("a", 0, 0))
        assertEquals(Drop.Nowhere, resolveDrop(full, full.item("a")!!, dock, Point(190f, 550f)))
        assertEquals("a dock item moves within a full dock", Drop.InDock(3), resolveDrop(full, full.item("d0")!!, dock, Point(395f, 550f)))
        assertEquals("no widgets in the dock", Drop.Nowhere, resolveDrop(l, widget("w", 2, 2, 2, 2), dock, Point(350f, 550f)))
    }

    @Test fun openFolder_reordersByTheSlotUnderThePoint() {
        val l = layout(folder("f", 0, 0), member("m1", "f", 0), member("m2", "f", 1), member("m3", "f", 2))
        val card = TargetArea(DropTarget.FolderGrid("f", 2, 100f, 100f, 100f, 200f), Box(100f, 200f, 300f, 400f))
        assertEquals(Drop.InFolder("f", 2), resolveDrop(l, l.item("m1")!!, card, Point(150f, 350f)))
        assertEquals("clamped to the members", Drop.InFolder("f", 2), resolveDrop(l, l.item("m1")!!, card, Point(250f, 350f)))
        assertEquals(Drop.InFolder("f", 1), resolveDrop(l, l.item("m3")!!, card, Point(250f, 250f)))
    }

    @Test fun removeAndUninstall() {
        val l = layout(app("a"))
        assertEquals(Drop.Remove, resolveDrop(l, l.item("a")!!, remove, Point(10f, 10f)))
        assertEquals("a new item has nothing to remove", Drop.Nowhere, resolveDrop(l, app("new"), remove, Point(10f, 10f)))
        assertEquals(Drop.Uninstall, resolveDrop(l, l.item("a")!!, uninstall, Point(300f, 10f)))
        assertEquals(Drop.Nowhere, resolveDrop(l, l.item("a")!!, null, Point(10f, 10f)))
    }

    @Test fun theNewPageAfterTheLast() {
        val l = layout(app("a"))
        val ghost = TargetArea(DropTarget.NewPage(grid), Box(400f, 100f, 800f, 500f))
        assertEquals(Drop.OnNewPage(Cell(1, 2)), resolveDrop(l, l.item("a")!!, ghost, Point(550f, 350f)))
    }

    // Writing the drop.

    @Test fun merge_makesAFolderOfBoth_whereTheTargetStood() {
        val l = layout(app("a", 1, 1), app("b", 3, 3))
        val out = applyDrop(l, l.item("b")!!, Drop.Merge("a"), geometry, newId)!!
        val folder = out.items.single { it.kind == ItemKind.FOLDER }
        assertEquals(Cell(1, 1), folder.cell)
        assertEquals(listOf("a", "b"), out.folderMembers(folder.id).map { it.id })
    }

    @Test fun join_addsAtTheEnd_andDraggingAMemberOutDissolvesATwoAppFolder() {
        val l = layout(folder("f", 0, 0), member("m1", "f", 0), member("m2", "f", 1), app("a", 3, 3))
        val joined = applyDrop(l, l.item("a")!!, Drop.Join("f"), geometry, newId)!!
        assertEquals(listOf("m1", "m2", "a"), joined.folderMembers("f").map { it.id })
        val out = applyDrop(l, l.item("m1")!!, Drop.OnPage("p1", Cell(2, 2)), geometry, newId)!!
        assertNull("the folder is gone", out.item("f"))
        assertEquals(Container.Page("p1"), out.item("m2")!!.container)
        assertEquals(Cell(0, 0), out.item("m2")!!.cell)
        assertEquals(Cell(2, 2), out.item("m1")!!.cell)
    }

    @Test fun onPage_pushes_exactlyAsThePreviewShowed() {
        val l = layout(app("a", 0, 0), app("b", 1, 0), app("n", 3, 3))
        val drop = Drop.OnPage("p1", Cell(0, 0))
        val preview = previewDrop(l, l.item("n")!!, drop, geometry)
        val plan = planMove(l, l.item("n")!!, "p1", Cell(0, 0), grid)!!
        assertEquals(plan.displaced, preview.cells)
        val out = applyDrop(l, l.item("n")!!, drop, geometry, newId)!!
        preview.cells.forEach { (id, cell) -> assertEquals(cell, out.item(id)!!.cell) }
        assertEquals(Cell(0, 0), out.item("n")!!.cell)
    }

    @Test fun mergeAndJoin_previewHighlightsTheTarget() {
        val l = layout(app("a", 1, 1), app("b", 3, 3))
        assertEquals(DropPreview(emptyMap(), emptyMap(), "a"), previewDrop(l, l.item("b")!!, Drop.Merge("a"), geometry))
        assertEquals(DropPreview.NONE, previewDrop(l, l.item("b")!!, Drop.Nowhere, geometry))
    }

    @Test fun inDock_shiftsNeighbours_andThePreviewShowsIt() {
        val l = layout(docked("d0", 0), docked("d1", 1), app("a", 0, 0))
        val preview = previewDrop(l, l.item("a")!!, Drop.InDock(0), geometry)
        assertEquals(mapOf("d0" to Cell(1, 0), "d1" to Cell(2, 0)), preview.cells)
        val out = applyDrop(l, l.item("a")!!, Drop.InDock(0), geometry, newId)!!
        assertEquals(listOf("a", "d0", "d1"), out.dockItems().map { it.id })
    }

    @Test fun inFolder_reorders_andThePreviewGivesEveryOtherMemberItsRank() {
        val l = layout(folder("f", 0, 0), member("m1", "f", 0), member("m2", "f", 1), member("m3", "f", 2))
        val preview = previewDrop(l, l.item("m1")!!, Drop.InFolder("f", 2), geometry)
        assertEquals(mapOf("m2" to 0, "m3" to 1), preview.ranks)
        val out = applyDrop(l, l.item("m1")!!, Drop.InFolder("f", 2), geometry, newId)!!
        assertEquals(listOf("m2", "m3", "m1"), out.folderMembers("f").map { it.id })
    }

    @Test fun onNewPage_addsThePage_andAnEmptiedPageGoes() {
        val l = layout(app("a", 0, 0, page = "p1"), app("b", 0, 0, page = "p2"), pages = listOf("p1", "p2"))
        val out = applyDrop(l, l.item("b")!!, Drop.OnNewPage(Cell(2, 2)), geometry, newId)!!
        assertEquals("p2 emptied and went; the new page took its place", listOf("p1", "new0"), out.pages.map { it.id })
        assertEquals(Container.Page("new0"), out.item("b")!!.container)
        assertEquals(Cell(2, 2), out.item("b")!!.cell)
    }

    @Test fun pagesAddedInEditMode_stayAfterADrop() {
        val l = layout(app("a", 0, 0, page = "p1"), app("b", 1, 0, page = "p1"), pages = listOf("p1", "added"))
        assertEquals(listOf("p1"), applyDrop(l, l.item("b")!!, Drop.OnPage("p1", Cell(3, 3)), geometry, newId)!!.pages.map { it.id })
        val kept = applyDrop(l, l.item("b")!!, Drop.OnPage("p1", Cell(3, 3)), geometry, newId, keepPages = setOf("added"))!!
        assertEquals(listOf("p1", "added"), kept.pages.map { it.id })
    }

    @Test fun remove_takesItOff_nowhereAndUninstall_changeNothing() {
        val l = layout(app("a", 0, 0), app("b", 1, 0))
        assertEquals(listOf("b"), applyDrop(l, l.item("a")!!, Drop.Remove, geometry, newId)!!.items.map { it.id })
        assertNull(applyDrop(l, l.item("a")!!, Drop.Nowhere, geometry, newId))
        assertNull(applyDrop(l, l.item("a")!!, Drop.Uninstall, geometry, newId))
    }

    @Test fun aDropThatNoLongerFits_isRefused() {
        val l = layout(docked("d0", 0), docked("d1", 1), docked("d2", 2), docked("d3", 3))
        assertNull(applyDrop(l, app("new"), Drop.InDock(1), geometry, newId, isNew = true))
    }

    @Test fun aPlacedItemRemovedDuringTheDrag_isNotWrittenBack() {
        val before = layout(app("a", 0, 0), app("b", 1, 0))
        val dragged = before.item("a")!!
        // Its app was uninstalled meanwhile.
        val now = layout(app("b", 1, 0))
        for (drop in listOf(Drop.OnPage("p1", Cell(2, 2)), Drop.InDock(0), Drop.Merge("b"), Drop.OnNewPage(Cell(0, 0)))) {
            assertNull("$drop", applyDrop(now, dragged, drop, geometry, newId))
        }
        // A new item from the drawer isn't in the layout by nature, and is placed.
        assertEquals(Cell(2, 2), applyDrop(now, app("new"), Drop.OnPage("p1", Cell(2, 2)), geometry, newId, isNew = true)!!.item("new")!!.cell)
        // And its push preview still shows: "b" moves aside for it.
        assertEquals(setOf("b"), previewDrop(now, app("new"), Drop.OnPage("p1", Cell(1, 0)), geometry, isNew = true).cells.keys)
    }

    // The folder card's grid.

    @Test fun folderColumnsAndRows() {
        assertEquals(listOf(2, 2, 2, 3, 3, 4), listOf(2, 3, 4, 5, 9, 10).map(::folderColumns))
        assertEquals(listOf(1, 2, 2, 3, 3), listOf(2, 3, 4, 7, 9).map(::folderRows))
    }

    @Test fun folderSlots_readingOrder_scrolledGrid() {
        // Scrolled by 50 px: the grid's top is above the card's.
        val grid = DropTarget.FolderGrid("f", 3, 100f, 100f, 0f, -50f)
        assertEquals(0, folderSlotAt(grid, 9, Point(10f, 10f)))
        assertEquals(4, folderSlotAt(grid, 9, Point(150f, 100f)))
        assertEquals(8, folderSlotAt(grid, 9, Point(250f, 260f)))
        assertEquals("clamped", 4, folderSlotAt(grid, 5, Point(250f, 260f)))
    }

    // Branches of the drop decision.

    @Test fun openFolder_aWidgetOrAFolderThatIsntThere_hasNowhere() {
        val l = layout(folder("f", 0, 0), member("m1", "f", 0), member("m2", "f", 1), widget("w", 2, 2, 1, 1))
        val card = TargetArea(DropTarget.FolderGrid("f", 2, 100f, 100f, 100f, 200f), Box(100f, 200f, 300f, 400f))
        assertEquals("a widget never goes into a folder", Drop.Nowhere, resolveDrop(l, l.item("w")!!, card, Point(150f, 250f)))
        val gone = TargetArea(DropTarget.FolderGrid("gone", 2, 100f, 100f, 100f, 200f), Box(100f, 200f, 300f, 400f))
        assertEquals(Drop.Nowhere, resolveDrop(l, app("a", 3, 3), gone, Point(150f, 250f)))
    }

    @Test fun openFolder_anOutsideApp_countsAsOneMoreSlot_soItCanGoLast() {
        val l = layout(folder("f", 0, 0), member("m1", "f", 0), member("m2", "f", 1), member("m3", "f", 2), app("a", 3, 3))
        val card = TargetArea(DropTarget.FolderGrid("f", 2, 100f, 100f, 100f, 200f), Box(100f, 200f, 300f, 400f))
        assertEquals("slot 3 exists for a newcomer", Drop.InFolder("f", 3), resolveDrop(l, l.item("a")!!, card, Point(250f, 350f)))
        assertEquals("a member has only its own three", Drop.InFolder("f", 2), resolveDrop(l, l.item("m1")!!, card, Point(250f, 350f)))
    }

    @Test fun dock_anItemOverItsOwnSlot_doesntMergeWithItself() {
        val l = layout(docked("d0", 0), docked("d1", 1), app("a", 0, 0))
        assertEquals(Drop.InDock(1), resolveDrop(l, l.item("d1")!!, dock, Point(150f, 550f)))
    }

    @Test fun aPageThatIsGone_hasNowhere() {
        val l = layout(app("a"))
        val gone = TargetArea(DropTarget.Page("gone", grid), pageBox)
        assertEquals(Drop.Nowhere, resolveDrop(l, l.item("a")!!, gone, at(Cell(1, 1))))
    }

    @Test fun anIconOverAOneByOneWidgetsCentre_pushesItAside_insteadOfMerging() {
        val l = layout(widget("w", 1, 1, 1, 1), app("a", 3, 3))
        assertEquals(Drop.OnPage("p1", Cell(1, 1)), resolveDrop(l, l.item("a")!!, page, at(Cell(1, 1))))
    }

    @Test fun theNewPage_refusesAnItemBiggerThanTheGrid_butTakesOneThatFillsIt() {
        val l = layout(app("a"))
        val ghost = TargetArea(DropTarget.NewPage(grid), Box(400f, 100f, 800f, 500f))
        assertEquals("too wide", Drop.Nowhere, resolveDrop(l, widget("w", 0, 0, 5, 1), ghost, Point(600f, 300f)))
        assertEquals("too tall", Drop.Nowhere, resolveDrop(l, widget("w", 0, 0, 1, 5), ghost, Point(600f, 300f)))
        assertEquals(Drop.OnNewPage(Cell(0, 0)), resolveDrop(l, widget("w", 0, 0, 4, 4), ghost, Point(600f, 300f)))
    }

    @Test fun aRemoveDropOfANewItem_writesNothing() {
        val l = layout(app("a"))
        assertNull(applyDrop(l, app("new"), Drop.Remove, geometry, newId, isNew = true))
    }

    @Test fun aJoinPreview_highlightsTheFolder_andMovesNothing() {
        val l = layout(folder("f", 0, 0), member("m1", "f", 0), member("m2", "f", 1), app("a", 3, 3))
        assertEquals(DropPreview(emptyMap(), emptyMap(), "f"), previewDrop(l, l.item("a")!!, Drop.Join("f"), geometry))
    }

    @Test fun draggingAnAppOutOfATwoAppFolder_theLeftBehindAppIsNotPreviewedAsMoving() {
        // It changes container (folder to page) as the folder dissolves, so there is no cell to animate it to.
        val l = layout(folder("f", 0, 0), member("m1", "f", 0), member("m2", "f", 1), app("a", 3, 3))
        assertEquals(DropPreview.NONE, previewDrop(l, l.item("m1")!!, Drop.OnPage("p1", Cell(2, 2)), geometry))
    }

    @Test fun folderSlotAt_withNoRoomToChoose_orNoSlotSize_isTheFirstSlot() {
        val card = DropTarget.FolderGrid("f", 2, 100f, 100f, 0f, 0f)
        assertEquals("one slot", 0, folderSlotAt(card, 1, Point(190f, 190f)))
        assertEquals("no slots", 0, folderSlotAt(card, 0, Point(190f, 190f)))
        assertEquals("no slot width", 0, folderSlotAt(card.copy(slotWidth = 0f), 4, Point(190f, 190f)))
        assertEquals("no slot height", 0, folderSlotAt(card.copy(slotHeight = 0f), 4, Point(190f, 190f)))
        assertEquals(3, folderSlotAt(card, 4, Point(190f, 190f)))
    }

    @Test fun folderSlotAt_aPointLeftOfOrAboveTheGrid_isTheFirstColumnAndRow() {
        val card = DropTarget.FolderGrid("f", 2, 100f, 100f, 100f, 100f)
        assertEquals(0, folderSlotAt(card, 4, Point(10f, 10f)))
        assertEquals("left of the grid, second row", 2, folderSlotAt(card, 4, Point(10f, 250f)))
        assertEquals("above the grid, second column", 1, folderSlotAt(card, 4, Point(250f, 10f)))
        assertEquals("right of the grid, clamped to the last column", 1, folderSlotAt(card, 4, Point(900f, 10f)))
    }
}
