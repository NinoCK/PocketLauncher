package io.github.ninock.pocketlauncher.widgets

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.widgets.HomeSpot
import io.github.ninock.pocketlauncher.core.widgets.WidgetSizeSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The add flow's state machine (spec §6.6) with a fake binder: every path ends placed, or with its id freed. */
class WidgetAddFlowTest {
    private val binder = FakeWidgetBinder()
    private val ui = FakeAddUi()
    private val placer = FakePlacer()
    private val store = MemoryPendingStore()
    private var ids = 0
    private val flow = WidgetAddFlow(binder, placer, store, Dispatchers.Unconfined) { "item${ids++}" }.also { it.ui = ui }
    private val target = WidgetTarget.HomeCell("p1", 1, 2)

    private suspend fun start() = flow.start("pkg/pkg.W", 0, Span(2, 2), Span(1, 1), target)

    @Test fun bindAllowed_noConfigure_placesAtOnce() = runBlocking {
        assertEquals(AddOutcome.Placed(0), start())
        val add = placer.placed.single()
        assertEquals(100, add.widgetId)
        assertEquals(target, add.target)
        assertEquals(Span(2, 2), add.span)
        assertEquals(listOf(100), binder.bound)
        assertTrue("nothing waits", ui.binds.isEmpty() && ui.configures.isEmpty())
        assertNull(store.pending)
        assertTrue(binder.live(placed = listOf(100)).isEmpty())
    }

    @Test fun noRoom_allocatesNothing() = runBlocking {
        placer.room = false
        assertEquals(AddOutcome.NoRoom, start())
        assertTrue(binder.allocated.isEmpty())
        assertNull(store.pending)
    }

    @Test fun needsPermission_asksTheUser_thenPlacesWhenAllowed() = runBlocking {
        binder.bindAllowed = false
        assertNull("waits on the bind screen", start())
        assertEquals(listOf(100), ui.binds)
        assertEquals(AddStep.BIND, store.pending!!.step)
        assertEquals(AddOutcome.Placed(0), flow.onBindResult(allowed = true))
        assertEquals(100, placer.placed.single().widgetId)
        assertNull(store.pending)
    }

    @Test fun needsPermission_refused_freesTheId() = runBlocking {
        binder.bindAllowed = false
        assertNull(start())
        assertEquals(AddOutcome.Cancelled, flow.onBindResult(allowed = false))
        assertEquals(listOf(100), binder.deleted)
        assertNull(store.pending)
        assertTrue(placer.placed.isEmpty())
    }

    @Test fun configure_runsAfterBinding_thenPlaces() = runBlocking {
        binder.configure = true
        assertNull("waits on the configure screen", start())
        assertEquals(listOf(100), ui.configures)
        assertEquals(AddStep.CONFIGURE, store.pending!!.step)
        assertNull("a bind result now is not what it waits for", flow.onBindResult(allowed = true))
        assertEquals(AddOutcome.Placed(0), flow.onConfigureResult(ok = true))
        assertTrue(binder.deleted.isEmpty())
    }

    @Test fun configureCancelled_freesTheId() = runBlocking {
        binder.configure = true
        assertNull(start())
        assertEquals(AddOutcome.Cancelled, flow.onConfigureResult(ok = false))
        assertEquals(listOf(100), binder.deleted)
        assertNull(store.pending)
    }

    @Test fun permissionThenConfigure_bothSteps() = runBlocking {
        binder.bindAllowed = false
        binder.configure = true
        assertNull(start())
        assertNull(flow.onBindResult(allowed = true))
        assertEquals(listOf(100), ui.configures)
        assertEquals(AddOutcome.Placed(0), flow.onConfigureResult(ok = true))
    }

    @Test fun aScreenThatCantBeShown_failsAndFreesTheId() = runBlocking {
        binder.bindAllowed = false
        ui.canShow = false
        assertEquals(AddOutcome.Failed, start())
        assertEquals(listOf(100), binder.deleted)
        binder.bindAllowed = true
        binder.configure = true
        assertEquals(AddOutcome.Failed, start())
        assertEquals(listOf(100, 101), binder.deleted)
        assertNull(store.pending)
    }

    @Test fun refusedOrRoomlessPlacement_freesTheId() = runBlocking {
        placer.result = PlaceResult.Refused
        assertEquals(AddOutcome.Refused, start())
        placer.result = PlaceResult.NoRoom
        assertEquals(AddOutcome.NoRoom, start())
        assertEquals(listOf(100, 101), binder.deleted)
        assertTrue(binder.live(placed = emptyList()).isEmpty())
    }

    @Test fun aHostThatFails_endsTheAdd() = runBlocking {
        binder.failAllocate = true
        assertEquals(AddOutcome.Failed, start())
        assertNull(store.pending)
    }

    @Test fun anAddLeftWaiting_isAbandonedByTheNext() = runBlocking {
        binder.bindAllowed = false
        assertNull(start())
        binder.bindAllowed = true
        assertEquals(AddOutcome.Placed(0), start())
        assertEquals("the first id was freed", listOf(100), binder.deleted)
        assertEquals(101, placer.placed.single().widgetId)
    }

    @Test fun processDeath_theResultFinishesTheAddInANewFlow() = runBlocking {
        binder.configure = true
        assertNull(start())
        val saved = store.pending!!.encode()
        // A new process: a fresh flow over the restored state gets the configure result.
        val restored = MemoryPendingStore(PendingWidgetAdd.decode(saved))
        val again = WidgetAddFlow(binder, placer, restored, Dispatchers.Unconfined) { "unused" }
        assertEquals(100, again.pendingWidgetId)
        assertEquals(AddOutcome.Placed(0), again.onConfigureResult(ok = true))
        assertEquals("item0", placer.placed.single().itemId)
        assertNull(restored.pending)
    }

    @Test fun pendingAdd_roundTripsEveryTarget_andIgnoresGarbage() {
        val targets = listOf(
            WidgetTarget.HomePage(2),
            WidgetTarget.HomeCell("p", 1, 2),
            WidgetTarget.HomeNewPage("n", 0, 3),
            WidgetTarget.PanelCard(position = 1, heightDp = 180),
            WidgetTarget.PanelCard(),
        )
        for (t in targets) {
            val add = PendingWidgetAdd(5, "a/a.B", 10, t, 2, 1, 1, 1, "id", AddStep.CONFIGURE)
            assertEquals(add, PendingWidgetAdd.decode(add.encode()))
        }
        assertNull(PendingWidgetAdd.decode("{ nope"))
        assertNull(PendingWidgetAdd.decode(null))
    }

    /** A host whose binding calls fail the way a dead host process does: by throwing. */
    private class ThrowingBinder(private val failBind: Boolean = false, private val failConfigure: Boolean = false) : WidgetBinder {
        val deleted = ArrayList<Int>()

        override fun allocate(): Int = 7

        override fun bindIfAllowed(widgetId: Int, provider: String, userSerial: Long, span: Span, target: WidgetTarget, spec: WidgetSizeSpec?): Boolean {
            if (failBind) error("host is gone")
            return true
        }

        override fun needsConfigure(widgetId: Int): Boolean {
            if (failConfigure) error("host is gone")
            return false
        }

        override fun delete(widgetId: Int) {
            deleted += widgetId
        }
    }

    private fun flowOver(binder: WidgetBinder, placer: WidgetPlacer = FakePlacer(), store: PendingAddStore = MemoryPendingStore()) =
        WidgetAddFlow(binder, placer, store, Dispatchers.Unconfined) { "item" }.also { it.ui = ui }

    @Test fun aBindThatThrows_failsTheAdd_andFreesItsId() = runBlocking {
        val binder = ThrowingBinder(failBind = true)
        val store = MemoryPendingStore()
        assertEquals(AddOutcome.Failed, flowOver(binder, store = store).start("pkg/pkg.W", 0, Span(2, 2), Span(1, 1), target))
        assertEquals(listOf(7), binder.deleted)
        assertNull(store.pending)
        assertTrue("no screen was asked for", ui.binds.isEmpty())
    }

    @Test fun aConfigureCheckThatThrows_failsTheAdd_andFreesItsId() = runBlocking {
        val binder = ThrowingBinder(failConfigure = true)
        val placer = FakePlacer()
        val store = MemoryPendingStore()
        assertEquals(AddOutcome.Failed, flowOver(binder, placer, store).start("pkg/pkg.W", 0, Span(2, 2), Span(1, 1), target))
        assertEquals(listOf(7), binder.deleted)
        assertTrue("nothing was placed", placer.placed.isEmpty())
        assertNull(store.pending)
    }

    @Test fun aPlacerThatThrows_isRefused_andFreesTheId() = runBlocking {
        val binder = ThrowingBinder()
        val throwing = object : WidgetPlacer {
            override suspend fun hasRoom(target: WidgetTarget, span: Span, minSpan: Span) = true

            override suspend fun place(add: PendingWidgetAdd): PlaceResult = error("layout store is gone")
        }
        val store = MemoryPendingStore()
        assertEquals(AddOutcome.Refused, flowOver(binder, throwing, store).start("pkg/pkg.W", 0, Span(2, 2), Span(1, 1), target))
        assertEquals(listOf(7), binder.deleted)
        assertNull(store.pending)
    }

    @Test fun resultsWithNoAddWaiting_changeNothing() = runBlocking {
        assertNull(flow.onBindResult(allowed = true))
        assertNull(flow.onBindResult(allowed = false))
        assertNull(flow.onConfigureResult(ok = true))
        assertNull(flow.onConfigureResult(ok = false))
        assertTrue(binder.deleted.isEmpty())
        assertNull(flow.pendingWidgetId)
    }

    @Test fun aConfigureResultWhileTheBindScreenIsUp_isNotItsAnswer() = runBlocking {
        binder.bindAllowed = false
        assertNull(start())
        assertNull(flow.onConfigureResult(ok = true))
        assertEquals("the add still waits on its bind screen", AddStep.BIND, store.pending!!.step)
        assertTrue(binder.deleted.isEmpty())
    }

    @Test fun aPendingAddHoldsItsWidgetsIdWhileItWaits() = runBlocking {
        binder.bindAllowed = false
        assertNull(start())
        assertEquals(100, flow.pendingWidgetId)
        flow.onBindResult(allowed = false)
        assertNull(flow.pendingWidgetId)
    }

    @Test fun onlyHomePageAndCellTargetsHaveAHomeSpot() {
        assertEquals(HomeSpot.OnPage(2), WidgetTarget.HomePage(2).homeSpot())
        assertEquals(HomeSpot.AtCell("p", Cell(1, 2)), WidgetTarget.HomeCell("p", 1, 2).homeSpot())
        assertEquals(HomeSpot.OnNewPage("n", Cell(3, 4)), WidgetTarget.HomeNewPage("n", 3, 4).homeSpot())
        // A card, a placeholder (its spot is set) and a stack (it goes where the stack stands) have none.
        assertNull(WidgetTarget.PanelCard(1, 100).homeSpot())
        assertNull(WidgetTarget.HomePlaceholder("w").homeSpot())
        assertNull(WidgetTarget.PanelPlaceholder("c").homeSpot())
        assertNull(WidgetTarget.Stack("s").homeSpot())
    }

    @Test fun pendingAdd_roundTripsPlaceholderAndStackTargets_withItsSpans() {
        listOf(WidgetTarget.HomePlaceholder("w"), WidgetTarget.PanelPlaceholder("c"), WidgetTarget.Stack("s")).forEach { t ->
            val add = PendingWidgetAdd(5, "a/a.B", 10, t, 3, 2, 2, 1, "id", AddStep.BIND)
            val back = PendingWidgetAdd.decode(add.encode())
            assertEquals(add, back)
            assertEquals(Span(3, 2), back!!.span)
            assertEquals(Span(2, 1), back.minSpan)
        }
    }

    @Test fun anAddFromALaterVersion_withFieldsThisOneDoesntKnow_stillDecodes() {
        val add = PendingWidgetAdd(5, "a/a.B", 10, WidgetTarget.HomePage(0), 2, 2, 1, 1, "id", AddStep.CONFIGURE)
        val text = add.encode().replaceFirst("{", "{\"later_field\":true,")
        assertEquals(add, PendingWidgetAdd.decode(text))
        assertNull("a step that doesn't exist here", PendingWidgetAdd.decode(add.encode().replace("CONFIGURE", "REVIEW")))
        assertFalse(PendingWidgetAdd.decode("") != null)
    }
}
