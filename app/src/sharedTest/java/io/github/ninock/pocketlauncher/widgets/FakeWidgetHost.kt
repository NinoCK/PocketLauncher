package io.github.ninock.pocketlauncher.widgets

import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.widgets.WidgetSizeSpec
import java.util.Collections

/**
 * A widget host without widgets, for the add-flow tests (JVM and on the device): ids are handed out from 100 on,
 * binding is allowed or not as told, and every delete is recorded, so a test can check that each cancel freed its id.
 */
class FakeWidgetBinder(
    var bindAllowed: Boolean = true,
    var configure: Boolean = false,
    var failAllocate: Boolean = false,
) : WidgetBinder {
    private var next = 100
    val allocated: MutableList<Int> = Collections.synchronizedList(ArrayList())
    val bound: MutableList<Int> = Collections.synchronizedList(ArrayList())
    val deleted: MutableList<Int> = Collections.synchronizedList(ArrayList())

    /** Ids allocated and neither placed nor deleted: what would leak. */
    fun live(placed: Collection<Int>): Set<Int> = allocated.toSet() - deleted.toSet() - placed.toSet()

    override fun allocate(): Int {
        if (failAllocate) error("host is gone")
        return next++.also { allocated += it }
    }

    override fun bindIfAllowed(widgetId: Int, provider: String, userSerial: Long, span: Span, target: WidgetTarget, spec: WidgetSizeSpec?): Boolean {
        if (bindAllowed) bound += widgetId
        return bindAllowed
    }

    override fun needsConfigure(widgetId: Int): Boolean = configure

    override fun delete(widgetId: Int) {
        deleted += widgetId
    }
}

/** The system screens, recorded instead of shown; [canShow] false makes them fail to start. */
class FakeAddUi(var canShow: Boolean = true) : WidgetAddUi {
    val binds = ArrayList<Int>()
    val configures = ArrayList<Int>()

    override fun askToBind(widgetId: Int, provider: String, userSerial: Long): Boolean {
        binds += widgetId
        return canShow
    }

    override fun configure(widgetId: Int): Boolean {
        configures += widgetId
        return canShow
    }
}

/** A placer that has room unless told otherwise, and records what it placed. */
class FakePlacer(var room: Boolean = true, var result: PlaceResult = PlaceResult.Placed(0)) : WidgetPlacer {
    val placed = ArrayList<PendingWidgetAdd>()

    override suspend fun hasRoom(target: WidgetTarget, span: Span, minSpan: Span): Boolean = room

    override suspend fun place(add: PendingWidgetAdd): PlaceResult {
        if (result is PlaceResult.Placed) placed += add
        return result
    }
}

/** The pending add in a field. */
class MemoryPendingStore(override var pending: PendingWidgetAdd? = null) : PendingAddStore
