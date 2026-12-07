package io.github.ninock.pocketlauncher.core.layout

import io.github.ninock.pocketlauncher.core.widgets.CellBounds
import io.github.ninock.pocketlauncher.core.widgets.resizeWidget
import io.github.ninock.pocketlauncher.core.widgets.setWidgetPadding
import io.github.ninock.pocketlauncher.core.widgets.widgetIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StacksTest {
    private val dock = DockSpec(4)

    private fun stacked(id: String, stack: String, rank: Int, w: Int = 2, h: Int = 2, min: Span? = Span(w, h)) =
        widget(id, w = w, h = h, min = min).copy(container = Container.Stack(stack), cell = Cell.ORIGIN, rank = rank)

    private fun stack(id: String, x: Int = 0, y: Int = 0, w: Int = 2, h: Int = 2, shown: String? = null) = LayoutItem(
        id,
        ItemKind.STACK,
        Container.Page("p1"),
        Cell(x, y),
        Span(w, h),
        extras = shown?.let { mapOf(STACK_SHOWN to it) } ?: emptyMap(),
    )

    /** A 2×2 stack "s" at (1,1) of a, b and c, showing b, and an app beside it. */
    private fun threeStack() = layout(
        stack("s", x = 1, y = 1, shown = "b"),
        stacked("a", "s", 0),
        stacked("b", "s", 1),
        stacked("c", "s", 2),
        app("x", x = 3, y = 3),
    )

    // Making and adding.

    @Test fun addToStack_onAWidget_makesAStackWhereItStood_showingTheNewOne() {
        val l = layout(widget("a", x = 1, y = 1, w = 2, h = 2).copy(z = 3, widgetPadding = false), widget("b", x = 0, y = 3, w = 3, h = 1, min = Span(2, 1)))
        val out = addToStack(l, "a", l.item("b")!!, "s")!!
        val s = out.item("s")!!
        assertEquals(ItemKind.STACK, s.kind)
        assertEquals(Container.Page("p1"), s.container)
        assertEquals(Cell(1, 1), s.cell)
        assertEquals(Span(2, 2), s.span)
        assertEquals("it keeps the widget's stacking order and Padding", 3, s.z)
        assertFalse(s.widgetPadding)
        assertEquals(listOf("a", "b"), out.stackMembers("s").map { it.id })
        assertEquals(listOf(0, 1), out.stackMembers("s").map { it.rank })
        assertEquals("every member takes the stack's span", listOf(Span(2, 2), Span(2, 2)), out.stackMembers("s").map { it.span })
        assertEquals("b", shownMember(out, "s")!!.id)
        assertEquals(listOf("s"), out.itemsOnPage("p1").map { it.id })
        // Each keeps its own minimum (its span when it declared none), for a later resize or dissolve.
        assertEquals(Span(2, 2), out.item("a")!!.target.minSpan)
        assertEquals(Span(2, 1), out.item("b")!!.target.minSpan)
        out.assertValidOn(G4x4)
    }

    @Test fun addToStack_onAStack_joinsLast_atItsSpan_fromANewWidgetToo() {
        val l = threeStack()
        val out = addToStack(l, "s", widget("n", page = "?", w = 1, h = 1), "unused")!!
        assertEquals(listOf("a", "b", "c", "n"), out.stackMembers("s").map { it.id })
        assertEquals(Span(2, 2), out.item("n")!!.span)
        assertEquals(Span(1, 1), out.item("n")!!.target.minSpan)
        assertEquals("n", shownMember(out, "s")!!.id)
        assertNull(out.item("unused"))
    }

    @Test fun canStack_onlyAWidgetWhoseMinimumFits_onAWidgetOrStackOnAPage() {
        val target = widget("t", w = 2, h = 2)
        assertTrue(canStack(target, widget("w", w = 4, h = 2, min = Span(2, 1))))
        assertFalse("its minimum is wider than the stack", canStack(target, widget("w", w = 3, h = 1, min = Span(3, 1))))
        assertFalse("it can't shrink at all", canStack(target, widget("w", w = 3, h = 2)))
        assertFalse(canStack(target, app("a")))
        assertFalse("a stack never joins anything", canStack(target, stack("s2")))
        assertFalse(canStack(target, target))
        assertFalse(canStack(app("a"), widget("w", w = 1, h = 1)))
        assertFalse(canStack(folder("f"), widget("w", w = 1, h = 1)))
        assertFalse("never in a folder or the dock", canStack(target.copy(container = Container.Dock), widget("w", w = 1, h = 1)))
        assertFalse("its own member", canStack(stack("s"), stacked("m", "s", 0)))
    }

    @Test fun addToStack_refuses_whatCanStackRefuses() {
        val l = layout(widget("a", w = 2, h = 2), app("b", x = 3), widget("c", y = 2, w = 3, h = 2))
        assertNull(addToStack(l, "a", l.item("b")!!, "s"))
        assertNull(addToStack(l, "a", l.item("c")!!, "s"))
        assertNull(addToStack(l, "b", widget("n", w = 1, h = 1), "s"))
        assertNull(addToStack(l, "missing", widget("n", w = 1, h = 1), "s"))
    }

    // Removing, reordering, showing.

    @Test fun removeFromStack_showsTheNeighbour_andTheLastWidgetTakesTheStacksPlace() {
        val l = threeStack().let { it.copy(items = it.items.map { i -> if (i.id == "s") i.copy(z = 2, widgetPadding = false) else i }) }
        val two = removeFromStack(l, "s", "b")
        assertEquals(listOf("a", "c"), two.stackMembers("s").map { it.id })
        assertEquals(listOf(0, 1), two.stackMembers("s").map { it.rank })
        assertEquals("the next one shows", "c", shownMember(two, "s")!!.id)
        val one = removeFromStack(two, "s", "c")
        assertNull("the stack is gone", one.item("s"))
        val a = one.item("a")!!
        assertEquals(Container.Page("p1"), a.container)
        assertEquals(Cell(1, 1), a.cell)
        assertEquals(Span(2, 2), a.span)
        assertEquals(2, a.z)
        assertFalse(a.widgetPadding)
        one.assertValidOn(G4x4)
    }

    @Test fun removeFromStack_ofTheLastShown_showsTheOneBefore_andIgnoresOthers() {
        val l = threeStack().let { showInStack(it, "s", "c") }
        assertEquals("b", shownMember(removeFromStack(l, "s", "c"), "s")!!.id)
        assertEquals(l, removeFromStack(l, "s", "x"))
        assertEquals(l, removeFromStack(l, "nope", "a"))
    }

    @Test fun reorderInStack_movesOneAndRenumbers() {
        val out = reorderInStack(threeStack(), "s", "c", 0)
        assertEquals(listOf("c", "a", "b"), out.stackMembers("s").map { it.id })
        assertEquals(listOf(0, 1, 2), out.stackMembers("s").map { it.rank })
        assertEquals(listOf("b", "c", "a"), reorderInStack(threeStack(), "s", "a", 99).stackMembers("s").map { it.id })
    }

    @Test fun shown_defaultsToTheFirst_andShowingKeepsOtherExtras() {
        val l = threeStack()
        assertEquals("b", shownMember(l, "s")!!.id)
        val bad = l.copy(items = l.items.map { if (it.id == "s") it.copy(extras = mapOf(STACK_SHOWN to "gone", "other.key" to "1")) else it })
        assertEquals("a", shownMember(bad, "s")!!.id)
        val shown = showInStack(bad, "s", "c")
        assertEquals(mapOf(STACK_SHOWN to "c", "other.key" to "1"), shown.item("s")!!.extras)
        assertEquals("not a member: unchanged", bad, showInStack(bad, "s", "x"))
        assertEquals("already shown: the same layout", shown, showInStack(shown, "s", "c"))
    }

    @Test fun theStacksMinimum_isTheLargestOfItsMembers() {
        val l = layout(widget("a", x = 0, y = 0, w = 3, h = 2, min = Span(2, 1)), widget("b", y = 2, w = 2, h = 2, min = Span(1, 2)))
        val out = addToStack(l, "a", l.item("b")!!, "s")!!
        assertEquals(Span(2, 2), out.item("s")!!.target.minSpan)
        assertEquals("the stack holds no package", null, out.item("s")!!.target.ownerPackage)
    }

    // The rules everywhere else.

    @Test fun removeItem_ofAStack_takesItsWidgets_andOfAMember_appliesTheRules() {
        val l = threeStack()
        assertEquals(listOf("x"), removeItem(l, "s").items.map { it.id })
        val two = removeItem(removeItem(l, "a"), "b")
        assertNull(two.item("s"))
        assertEquals(Container.Page("p1"), two.item("c")!!.container)
    }

    @Test fun removePackage_ofAMember_dissolvesATwoWidgetStack() {
        val l = layout(stack("s"), stacked("a", "s", 0), stacked("b", "s", 1))
        val out = removePackage(l, "pkg.a", 0)
        assertNull(out.item("s"))
        assertEquals(Cell(0, 0), out.cellOf("b"))
        assertEquals(Container.Page("p1"), out.item("b")!!.container)
    }

    @Test fun removePage_takesTheStacksWidgetsToo() {
        val l = Layout(pages("p1", "p2"), threeStack().items + app("y", page = "p2"))
        assertEquals(listOf("y"), removePage(l, "p1").items.map { it.id })
    }

    @Test fun moving_aStack_keepsItsWidgets() {
        val l = threeStack()
        val moved = moveTo(l, l.item("s")!!, "p1", Cell(2, 0), G4x4)!!
        assertEquals(Cell(2, 0), moved.cellOf("s"))
        assertEquals(listOf("a", "b", "c"), moved.stackMembers("s").map { it.id })
        val onPage2 = moveToPage(l, "s", 1, G4x4, Ids())!!
        assertEquals(listOf("a", "b", "c"), onPage2.stackMembers("s").map { it.id })
        assertEquals(onPage2.pages[1].id, onPage2.pageOf("s"))
    }

    @Test fun aStack_neverGoesInTheDock_norIsRenamed_andIsNeverEmptySpace() {
        val l = threeStack()
        assertNull(dockPlace(l, l.item("s")!!, 0, dock))
        assertNull(moveToDock(l, "s", dock))
        assertEquals(l, renameItem(l, "s", "Mine"))
        val two = Layout(pages("p1", "p2"), l.items)
        assertEquals("the page of a stack isn't empty", 1, removeEmptyPages(two).pages.size)
        assertEquals("p1", removeEmptyPages(two).pages.single().id)
    }

    @Test fun widgetIds_holdEveryMember_shownOrNot() {
        val l = threeStack().let { it.copy(items = it.items.map { i -> if (i.container is Container.Stack) i.copy(target = i.target.copy(widgetId = i.rank + 10)) else i }) }
        assertEquals(setOf(10, 11, 12), widgetIds(l))
    }

    // Fitting.

    @Test fun fit_shrinksAStackToTheGrid_whenItsMinimumAllows_andItsWidgetsFollow() {
        val l = layout(stack("s", w = 4, h = 2).copy(target = ItemTarget(minSpan = Span(3, 2))), stacked("a", "s", 0, w = 4, min = Span(3, 2)), stacked("b", "s", 1, w = 4, min = Span(2, 2)))
        val fitted = fit(l, Grid(3, 4), dock)
        assertEquals(Span(3, 2), fitted.layout.item("s")!!.span)
        assertEquals(listOf(Span(3, 2), Span(3, 2)), fitted.layout.stackMembers("s").map { it.span })
        assertTrue("the source fits its own grid exactly", fit(l, G4x4, dock).isExact)
    }

    @Test fun fit_widgetsOfAMissingStack_flowOntoNewPages_andAStackInTheDockToo() {
        val orphans = layout(app("x"), stacked("a", "gone", 0), stacked("b", "gone", 1))
        val fitted = fit(orphans, G4x4, dock).layout
        assertTrue(fitted.item("a")!!.container is Container.Page)
        assertTrue(fitted.item("b")!!.container is Container.Page)
        fitted.assertValidOn(G4x4)
        val docked = layout(stack("s").copy(container = Container.Dock), stacked("a", "s", 0), stacked("b", "s", 1))
        val out = fit(docked, G4x4, dock).layout
        assertTrue(out.item("s")!!.container is Container.Page)
        assertEquals(listOf("a", "b"), out.stackMembers("s").map { it.id })
    }

    // Undo.

    @Test fun undo_aWidgetRemovedFromAStackThatDissolved_makesTheStackAgain() {
        val before = layout(stack("s", x = 1, y = 1, shown = "b"), stacked("a", "s", 0), stacked("b", "s", 1))
        val after = removeFromStack(before, "s", "b")
        val current = after.copy(items = after.items + app("c", x = 3, y = 3))
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(listOf("a", "b"), out.stackMembers("s").map { it.id })
        assertEquals(Cell(1, 1), out.cellOf("s"))
        assertEquals(setOf("s", "c"), out.itemsOnPage("p1").map { it.id }.toSet())
    }

    @Test fun undo_aRemovedStack_bringsItsWidgetsBack_andAMemberGoesBackAtItsRank() {
        val before = threeStack()
        val gone = removeItem(before, "s")
        val out = undoRemoval(before, gone, gone.copy(items = gone.items + app("c2", x = 0, y = 0)), G4x4, dock, Ids())!!
        assertEquals(listOf("a", "b", "c"), out.stackMembers("s").map { it.id })
        val without = removeFromStack(before, "s", "b")
        val back = undoRemoval(before, without, without.copy(items = without.items + app("c2", x = 0, y = 0)), G4x4, dock, Ids())!!
        assertEquals(listOf("a", "b", "c"), back.stackMembers("s").map { it.id })
        assertEquals(listOf(Span(2, 2), Span(2, 2), Span(2, 2)), back.stackMembers("s").map { it.span })
    }

    // Resize and Padding.

    @Test fun resizingAStack_resizesEveryWidget_andPaddingIsTheStacks() {
        val l = threeStack()
        val out = resizeWidget(l, "s", CellBounds(Cell(1, 1), Span(3, 2)), G4x4)!!
        assertEquals(Span(3, 2), out.item("s")!!.span)
        assertEquals(listOf(Span(3, 2), Span(3, 2), Span(3, 2)), out.stackMembers("s").map { it.span })
        out.assertValidOn(G4x4)
        val padded = setWidgetPadding(l, "s", false)!!
        assertFalse(padded.item("s")!!.widgetPadding)
        assertTrue(padded.stackMembers("s").all { it.widgetPadding })
    }

    @Test fun normalizeStacks_dropsEmptyStacks_andDissolvesSingleOnes() {
        val l = layout(stack("e"), stack("one", x = 2), stacked("m", "one", 4))
        val out = normalizeStacks(l)
        assertNull(out.item("e"))
        assertNull(out.item("one"))
        assertEquals(Cell(2, 0), out.cellOf("m"))
        assertEquals(0, out.item("m")!!.rank)
    }

    // Branches of the stack rules.

    @Test fun canStack_refusesAMinimumThatIsTooTallEvenWhenItsWidthFits() {
        assertFalse(canStack(widget("t", w = 2, h = 2), widget("w", w = 2, h = 3, min = Span(2, 3))))
        assertTrue("exactly the stack's height fits", canStack(widget("t", w = 2, h = 2), widget("w", w = 2, h = 3, min = Span(2, 2))))
    }

    @Test fun canStack_refusesAWidgetOnItself_aStackOnAStackMember_andAWidgetAlreadyInThatStack() {
        val l = threeStack()
        assertFalse("a widget on itself", canStack(widget("t", w = 2, h = 2), widget("t", w = 2, h = 2)))
        assertFalse("its own member", canStack(l.item("s")!!, l.item("a")!!))
        assertFalse("a stack never joins another", canStack(l.item("s")!!, stack("s2")))
        assertFalse("the target must sit on a page", canStack(l.item("a")!!, widget("w", w = 2, h = 2)))
    }

    @Test fun removeFromStack_aWidgetThatIsNotShown_keepsTheShownOne() {
        val out = removeFromStack(threeStack(), "s", "c")
        assertEquals(listOf("a", "b"), out.stackMembers("s").map { it.id })
        assertEquals("b", shownMember(out, "s")!!.id)
        assertEquals("b", out.item("s")!!.extras[STACK_SHOWN])
    }

    @Test fun removeFromStack_theOnlyWidgetLeft_takesTheStackWithIt() {
        val l = layout(stack("s"), stacked("a", "s", 0))
        val out = removeFromStack(l, "s", "a")
        assertEquals(emptyList<LayoutItem>(), out.items)
    }

    @Test fun removeFromStack_aMissingStackOrMember_isTheLayoutItself() {
        val l = threeStack()
        assertEquals(l, removeFromStack(l, "nope", "a"))
        assertEquals(l, removeFromStack(l, "s", "x"))
    }

    @Test fun reorderInStack_aMemberThatIsNotInTheStack_isTheLayoutItself() {
        val l = threeStack()
        assertEquals(l, reorderInStack(l, "s", "x", 0))
        assertEquals(l, reorderInStack(l, "nope", "a", 0))
    }

    @Test fun reorderInStack_clampsTheRankBothWays() {
        val l = threeStack()
        assertEquals(listOf("b", "c", "a"), reorderInStack(l, "s", "a", 99).stackMembers("s").map { it.id })
        assertEquals(listOf("c", "a", "b"), reorderInStack(l, "s", "c", -5).stackMembers("s").map { it.id })
        assertEquals("already there", l, reorderInStack(l, "s", "b", 1))
    }

    @Test fun showInStack_onlyForARealStackAndOneOfItsMembers() {
        val l = threeStack()
        assertEquals("not a stack", l, showInStack(l, "x", "a"))
        assertEquals("missing stack", l, showInStack(l, "nope", "a"))
        assertEquals("not a member", l, showInStack(l, "s", "x"))
        assertEquals("already shown", l, showInStack(l, "s", "b"))
        assertEquals("c", showInStack(l, "s", "c").item("s")!!.extras[STACK_SHOWN])
    }

    @Test fun showInStack_aMemberOfAnotherStack_isRefused() {
        val l = layout(
            stack("s1"), stacked("a", "s1", 0), stacked("b", "s1", 1),
            stack("s2", x = 2, y = 2), stacked("c", "s2", 0), stacked("d", "s2", 1),
        )
        assertEquals(l, showInStack(l, "s1", "c"))
    }

    @Test fun shownMember_aNameThatIsNoMemberAnymore_fallsBackToTheFirst_andNoStackHasNone() {
        val l = layout(stack("s", shown = "gone"), stacked("a", "s", 0), stacked("b", "s", 1))
        assertEquals("a", shownMember(l, "s")!!.id)
        assertNull(shownMember(l, "nope"))
        assertNull("a stack without members", shownMember(layout(stack("s")), "s"))
    }

    @Test fun normalizeStacks_theMinimumIsTheLargestPerAxis_andNoneWhenItIsTheSpan() {
        val l = layout(
            stack("s", w = 3, h = 3),
            stacked("a", "s", 0, w = 3, h = 3, min = Span(2, 1)),
            stacked("b", "s", 1, w = 3, h = 3, min = Span(1, 3)),
            stacked("c", "s", 2, w = 3, h = 3, min = null),
        )
        assertNull("a member without a minimum counts as its span", normalizeStacks(l).item("s")!!.target.minSpan)
        val shrinkable = layout(
            stack("s", w = 3, h = 3),
            stacked("a", "s", 0, w = 3, h = 3, min = Span(2, 1)),
            stacked("b", "s", 1, w = 3, h = 3, min = Span(1, 3)),
        )
        assertEquals(Span(2, 3), normalizeStacks(shrinkable).item("s")!!.target.minSpan)
    }

    @Test fun normalizeStacks_aMemberMinimumLargerThanTheStack_isCappedAtTheStacksSpan() {
        val l = layout(
            stack("s", w = 2, h = 2),
            stacked("a", "s", 0, w = 2, h = 2, min = Span(1, 1)),
            stacked("b", "s", 1, w = 2, h = 2, min = Span(4, 4)),
        )
        assertNull(normalizeStacks(l).item("s")!!.target.minSpan)
    }

    @Test fun normalizeStacks_putsEveryMemberAtTheStacksSpanAndRank_andLeavesASoundStackAlone() {
        val sound = layout(stack("s"), stacked("a", "s", 0), stacked("b", "s", 1))
        assertEquals(sound, normalizeStacks(sound))
        val crooked = layout(
            stack("s"),
            stacked("a", "s", 5, w = 1, h = 1).copy(cell = Cell(3, 3)),
            stacked("b", "s", 9),
            app("x", x = 3, y = 3),
        )
        val out = normalizeStacks(crooked)
        assertEquals(listOf("a", "b"), out.stackMembers("s").map { it.id })
        assertEquals(listOf(0, 1), out.stackMembers("s").map { it.rank })
        assertEquals(listOf(Span(2, 2), Span(2, 2)), out.stackMembers("s").map { it.span })
        assertEquals(Cell.ORIGIN, out.cellOf("a"))
        assertEquals("others stay as they are", crooked.item("x"), out.item("x"))
    }

    @Test fun normalizeStack_ofAMissingIdOrOfSomethingThatIsNoStack_isTheLayoutItself() {
        val l = threeStack()
        assertEquals(l, normalizeStack(l, "nope"))
        assertEquals(l, normalizeStack(l, "x"))
    }

    @Test fun showInStack_aMemberIdThatIsNoItemAtAll_isTheLayoutItself() {
        val l = threeStack()
        assertEquals(l, showInStack(l, "s", "nope"))
    }

    @Test fun normalizeStacks_aMemberThatOnlyHasTheWrongCell_isMovedBackToTheOrigin() {
        val l = layout(stack("s"), stacked("a", "s", 0).copy(cell = Cell(1, 1)), stacked("b", "s", 1))
        val out = normalizeStacks(l)
        assertEquals(Cell.ORIGIN, out.cellOf("a"))
        assertEquals("rank and span were right already", l.item("a")!!.copy(cell = Cell.ORIGIN), out.item("a"))
    }

    @Test fun undo_aWidgetWhoseStackIsGone_goesToAPageAtItsSpan() {
        val before = threeStack()
        val after = removeFromStack(before, "s", "c")
        val current = removeItem(after, "s").let { it.copy(items = it.items + app("y", x = 0, y = 3)) }
        val out = undoRemoval(before, after, current, G4x4, dock, Ids())!!
        assertEquals(Container.Page("p1"), out.item("c")!!.container)
        assertEquals(Span(2, 2), out.item("c")!!.span)
        assertEquals(Cell(0, 0), out.cellOf("c"))
        assertNull(out.item("s"))
        out.assertValidOn(G4x4)
    }
}
