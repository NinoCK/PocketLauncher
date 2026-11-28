package io.github.ninock.pocketlauncher.widgets

import io.github.ninock.pocketlauncher.core.layout.Span
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
}
