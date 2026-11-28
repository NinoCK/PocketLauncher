package io.github.ninock.pocketlauncher.widgets

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ninock.pocketlauncher.core.layout.Span
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The add flow's state machine on the device (spec §6.6), with a fake binder and the app's real `SavedStateHandle`
 * store, run on the main thread as home runs it: bind allowed, needs permission, configure, and every cancel freeing
 * its id; and an add waiting on its configure screen that finishes after "process death" (a new handle restored from
 * the saved state). The JVM test covers the same machine in more cases.
 */
class WidgetAddFlowDeviceTest {
    private val binder = FakeWidgetBinder()
    private val ui = FakeAddUi()
    private val placer = FakePlacer()
    private val handle = SavedStateHandle()
    private val flow = WidgetAddFlow(binder, placer, SavedStatePendingStore(handle), Dispatchers.IO) { "item" }.also { it.ui = ui }
    private val target = WidgetTarget.HomePage(0)

    /** Runs [block] on the main thread, where home's view model scope runs the flow. */
    private fun <T> onMain(block: suspend () -> T): T = runBlocking {
        var out: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { out = runCatching { runBlocking { block() } } }
        out!!.getOrThrow()
    }

    private fun start() = onMain { flow.start("pkg/pkg.W", 0, Span(2, 2), Span(1, 1), target) }

    @Test fun bindAllowed_placesAtOnce() {
        assertEquals(AddOutcome.Placed(0), start())
        assertEquals(listOf(100), binder.bound)
        assertNull(handle.get<String>(SavedStatePendingStore.KEY))
    }

    @Test fun needsPermission_thenCancel_freesTheId() {
        binder.bindAllowed = false
        assertNull(start())
        assertEquals(listOf(100), ui.binds)
        assertEquals(AddOutcome.Cancelled, onMain { flow.onBindResult(allowed = false) })
        assertEquals(listOf(100), binder.deleted)
        assertTrue(placer.placed.isEmpty())
    }

    @Test fun needsPermission_thenAllowed_places() {
        binder.bindAllowed = false
        assertNull(start())
        assertEquals(AddOutcome.Placed(0), onMain { flow.onBindResult(allowed = true) })
        assertTrue(binder.deleted.isEmpty())
    }

    @Test fun configure_thenCancel_freesTheId() {
        binder.configure = true
        assertNull(start())
        assertEquals(listOf(100), ui.configures)
        assertEquals(AddOutcome.Cancelled, onMain { flow.onConfigureResult(ok = false) })
        assertEquals(listOf(100), binder.deleted)
        assertNull(handle.get<String>(SavedStatePendingStore.KEY))
    }

    @Test fun configure_survivesProcessDeath_throughTheSavedState() {
        binder.configure = true
        assertNull(start())
        val saved = handle.get<String>(SavedStatePendingStore.KEY)
        // A new process: home's view model comes back with the saved state and gets the configure result.
        val restored = SavedStateHandle(mapOf(SavedStatePendingStore.KEY to saved))
        val again = WidgetAddFlow(binder, placer, SavedStatePendingStore(restored), Dispatchers.IO) { "unused" }
        assertEquals(100, again.pendingWidgetId)
        assertEquals(AddOutcome.Placed(0), onMain { again.onConfigureResult(ok = true) })
        assertEquals(100, placer.placed.single().widgetId)
        assertNull(restored.get<String>(SavedStatePendingStore.KEY))
        assertTrue("nothing leaked", binder.live(placed = listOf(100)).isEmpty())
    }

    @Test fun binderCallsRunOffTheMainThread() {
        val threads = ArrayList<Boolean>()
        val watching = object : WidgetBinder by binder {
            override fun allocate(): Int {
                threads += Looper.myLooper() == Looper.getMainLooper()
                return binder.allocate()
            }
        }
        val flow = WidgetAddFlow(watching, placer, SavedStatePendingStore(SavedStateHandle()), Dispatchers.IO) { "item" }
        onMain { flow.start("pkg/pkg.W", 0, Span(1, 1), Span(1, 1), target) }
        assertEquals(listOf(false), threads)
    }
}
