package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Randomized invariants for the transforms the layout depends on most. Seeds are fixed, so a failure names the seed
 * that reproduces it.
 */
class InvariantsTest {
    private fun randomGrid(rnd: Random) = Grid(rnd.nextInt(3, 9), rnd.nextInt(3, 11))

    /**
     * A layout that is valid on [grid]: random apps, widgets (some with a minimum span), folders, widget stacks and dock
     * items.
     */
    private fun randomLayout(rnd: Random, grid: Grid, dock: DockSpec, tag: String): Layout {
        val pageCount = rnd.nextInt(1, 4)
        var l = Layout(pages(*Array(pageCount) { "$tag-p$it" }), emptyList())
        repeat(rnd.nextInt(0, grid.columns * grid.rows * pageCount + 1)) { i ->
            val page = l.pages[rnd.nextInt(pageCount)].id
            val cell = Cell(rnd.nextInt(grid.columns), rnd.nextInt(grid.rows))
            val item = when (rnd.nextInt(8)) {
                0 -> {
                    val w = rnd.nextInt(1, minOf(4, grid.columns) + 1)
                    val h = rnd.nextInt(1, minOf(4, grid.rows) + 1)
                    val min = if (rnd.nextBoolean()) Span(rnd.nextInt(1, w + 1), rnd.nextInt(1, h + 1)) else null
                    widget("$tag-w$i", w = w, h = h, min = min)
                }
                else -> app("$tag-a$i")
            }
            l = placeAt(l, item, page, cell, grid) ?: l
            // Now and then, drop a new app onto a placed one to make (or grow) a folder.
            if (rnd.nextInt(10) == 0) {
                val target = l.items.filter { it.isIcon && it.container is Container.Page }.randomOrNull(rnd)
                if (target != null) l = createFolder(l, target.id, app("$tag-m$i"), "$tag-f$i") ?: l
            }
            // Now and then, a new 1×1 widget joins a placed widget to make (or grow) a stack.
            if (rnd.nextInt(12) == 0) {
                val target = l.items.filter { it.showsWidget && it.container is Container.Page }.randomOrNull(rnd)
                if (target != null) l = addToStack(l, target.id, widget("$tag-k$i", w = 1, h = 1), "$tag-s$i") ?: l
            }
        }
        repeat(rnd.nextInt(0, dock.slots + 1)) { i -> l = dockPlace(l, docked("$tag-d$i", 0), rnd.nextInt(dock.slots), dock) ?: l }
        l.assertValidOn(grid)
        return l
    }

    private fun Layout.ids() = items.map { it.id }.toSet()

    private fun Layout.assertDockValid(dock: DockSpec) {
        val slots = dockItems().map { it.cell.x }
        assertTrue("dock slots $slots", slots.all { it in 0 until dock.slots })
        assertEquals("dock slots are unique: $slots", slots.size, slots.toSet().size)
    }

    @Test fun moveTo_keepsEveryItem_neverOverlaps_staysInsideTheGrid() {
        repeat(400) { seed ->
            val rnd = Random(seed)
            val grid = randomGrid(rnd)
            val dock = DockSpec(5)
            val before = randomLayout(rnd, grid, dock, "s$seed")
            val existing = before.items.filter { it.container is Container.Page || it.container is Container.Folder }
            val item = if (existing.isNotEmpty() && rnd.nextBoolean()) existing.random(rnd) else app("s$seed-new")
            val page = before.pages.random(rnd).id
            val cell = Cell(rnd.nextInt(-1, grid.columns + 1), rnd.nextInt(-1, grid.rows + 1))
            val after = moveTo(before, item, page, cell, grid)
            if (after == null) {
                // Refused only when the page has no room for the item at all.
                val others = detach(before, item.id).itemsOnPage(page)
                val occupancy = Occupancy(grid).apply { others.forEach { mark(it.id, it.cell, it.span) } }
                assertNull("seed $seed refused with room left", firstFreeCell(occupancy, item.span))
                return@repeat
            }
            after.assertValidOn(grid)
            after.assertDockValid(dock)
            assertEquals("seed $seed pages", before.pages, after.pages)
            // Leaving a two-app folder dissolves it; every other id survives.
            val dissolved = before.ids() - after.ids()
            assertTrue("seed $seed lost $dissolved", dissolved.all { before.item(it)?.kind == ItemKind.FOLDER })
            assertTrue("seed $seed", item.id in after.ids())
            assertEquals("seed $seed", page, after.pageOf(item.id))
        }
    }

    @Test fun fit_keepsEveryItem_isValidOnTheNewGrid_andGoesBackExactly() {
        repeat(400) { seed ->
            val rnd = Random(10_000 + seed)
            val original = randomGrid(rnd)
            val originalDock = DockSpec(rnd.nextInt(3, 8))
            val stored = randomLayout(rnd, original, originalDock, "f$seed")
            val target = randomGrid(rnd)
            val targetDock = DockSpec(rnd.nextInt(3, 8))

            val fitted = fit(stored, target, targetDock)
            val shown = fitted.layout
            assertEquals("seed $seed ids", stored.ids(), shown.ids())
            shown.assertValidOn(target)
            shown.assertDockValid(targetDock)
            assertTrue("seed $seed keeps the stored pages first", shown.pages.take(stored.pages.size) == stored.pages)
            assertEquals("seed $seed positions", shown.pages.indices.toList(), shown.pages.map { it.position })
            // Folder members are untouched, and no folder lost a member.
            for (folder in stored.items.filter { it.kind == ItemKind.FOLDER }) {
                assertEquals(stored.folderMembers(folder.id), shown.folderMembers(folder.id))
            }
            // No stack lost a widget, and its widgets take the span it was fitted to.
            for (stack in stored.items.filter { it.kind == ItemKind.STACK }) {
                assertEquals(stored.stackMembers(stack.id).map { it.id }, shown.stackMembers(stack.id).map { it.id })
                assertTrue("seed $seed", shown.stackMembers(stack.id).all { it.span == shown.item(stack.id)!!.span })
            }

            // Back to the original grid, before any edit: exactly the stored layout.
            assertTrue("seed $seed back", fit(fitted.source, original, originalDock).isExact)
            assertEquals(stored, fit(stored, original, originalDock).layout)

            // After the first edit commits the fit, the new grid fits exactly.
            val committed = commitFitted(stored, fitted)
            assertTrue("seed $seed committed", fit(committed, target, targetDock).isExact)
        }
    }
}
