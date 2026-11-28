package io.github.ninock.pocketlauncher.widgets

import androidx.annotation.MainThread
import androidx.lifecycle.SavedStateHandle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.panel.addPanelCard
import io.github.ninock.pocketlauncher.core.widgets.CellSize
import io.github.ninock.pocketlauncher.core.widgets.WidgetSizeSpec
import io.github.ninock.pocketlauncher.core.widgets.WidgetSpans
import io.github.ninock.pocketlauncher.core.widgets.hasRoomFor
import io.github.ninock.pocketlauncher.core.widgets.newWidgetItem
import io.github.ninock.pocketlauncher.core.widgets.placeWidget
import io.github.ninock.pocketlauncher.core.widgets.widgetSpans
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.data.LayoutRepository
import io.github.ninock.pocketlauncher.data.PanelEditResult
import io.github.ninock.pocketlauncher.home.HomeEditor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

/** The system screens the home window shows for widgets: the add flow's, and Reconfigure from a widget's menu. */
interface WidgetScreens : WidgetAddUi {
    /** Opens [widgetId]'s configure activity again; false when it can't be shown. */
    fun reconfigure(widgetId: Int): Boolean
}

/** The add in progress, kept in a `SavedStateHandle` (spec §6.6), so it survives process death. */
class SavedStatePendingStore(private val handle: SavedStateHandle) : PendingAddStore {
    override var pending: PendingWidgetAdd?
        get() = PendingWidgetAdd.decode(handle[KEY])
        set(value) {
            handle[KEY] = value?.encode()
        }

    companion object {
        const val KEY = "pending_widget_add"
    }
}

/**
 * The widget API of the home window (spec §6.6), over the app's one [WidgetHost] and its view registry:
 * - [add] runs the add flow ([WidgetAddFlow]) for a provider to a [WidgetTarget]: a home page (a tap in the picker),
 *   a home cell (a drag), or a panel card, which is what Milestone F's "Add card" passes;
 * - the activity results of its system screens come back through [onBindResult] and [onConfigureResult];
 * - [reconfigure] opens a placed widget's configure activity again.
 *
 * Every outcome is told through [say] (a string resource and its arguments): no room, couldn't save, couldn't add.
 * The add in progress lives in [saved]; [cellSize] is a home cell's size now, for the spans a widget gets.
 */
class WidgetController(
    val host: WidgetHost,
    private val editor: HomeEditor,
    private val layout: LayoutRepository,
    saved: SavedStateHandle,
    private val scope: CoroutineScope,
    private val cellSize: () -> CellSize?,
    private val say: (Int, Array<out Any>) -> Unit,
) {
    private var screens: WidgetScreens? = null

    private val placer = object : WidgetPlacer {
        override suspend fun hasRoom(target: WidgetTarget, span: Span, minSpan: Span): Boolean {
            val spot = target.homeSpot() ?: return true
            val grid = layout.geometry.filterNotNull().first().grid
            val shown = layout.fitted.value?.layout ?: layout.awaitLoaded()
            return hasRoomFor(shown, span, minSpan, spot, grid)
        }

        override suspend fun place(add: PendingWidgetAdd): PlaceResult {
            val target = add.target
            if (target is WidgetTarget.PanelCard) return placeOnPanel(add, target)
            val spot = target.homeSpot() ?: return PlaceResult.NoRoom
            val item = newWidgetItem(add.itemId, add.widgetId, add.provider, add.userSerial, add.span, add.minSpan)
            return when (val result = editor.edit { l, geometry -> placeWidget(l, item, spot, geometry.grid, ::newId) }) {
                is EditResult.Saved -> PlaceResult.Placed(result.layout.pages.indexOfFirst { p -> result.layout.itemsOnPage(p.id).any { it.id == item.id } })
                is EditResult.Refused -> PlaceResult.Refused
                is EditResult.NotPossible, is EditResult.Unchanged -> PlaceResult.NoRoom
            }
        }
    }

    private val flow = WidgetAddFlow(host, placer, SavedStatePendingStore(saved), Dispatchers.IO, ::newId)

    /** The widget id an add in progress holds (restored after process death), so the orphan sweep spares it. */
    val pendingWidgetId: Int? get() = flow.pendingWidgetId

    /** The home window attaches its system screens when created, and detaches them when destroyed. */
    @MainThread
    fun attach(screens: WidgetScreens) {
        this.screens = screens
        flow.ui = screens
    }

    @MainThread
    fun detach(screens: WidgetScreens) {
        if (this.screens !== screens) return
        this.screens = null
        flow.ui = null
    }

    /** A home cell's size now, in dp (a typical phone's until home has measured itself). */
    fun cellSizeNow(): CellSize = cellSize() ?: FALLBACK_CELL

    /** The spans a widget declaring [size] gets on home's grid now: what it is added with and may be resized to. */
    fun spansFor(size: WidgetSizeSpec): WidgetSpans {
        val grid = layout.geometry.value?.grid ?: FALLBACK_GRID
        return widgetSpans(size, cellSize() ?: FALLBACK_CELL, grid)
    }

    /** Adds [provider]'s widget at [target] (spec §6.6's five steps); the outcome is told in the snackbar. */
    @MainThread
    fun add(provider: WidgetProvider, target: WidgetTarget) {
        val spans = spansFor(provider.size)
        scope.launch {
            report(flow.start(provider.choice.provider, provider.choice.userSerial, spans.span, spans.minSpan, target))
        }
    }

    /** The bind screen answered: [allowed] is its RESULT_OK. */
    @MainThread
    fun onBindResult(allowed: Boolean) {
        scope.launch { report(flow.onBindResult(allowed)) }
    }

    /** The configure screen answered: [ok] is its RESULT_OK. */
    @MainThread
    fun onConfigureResult(ok: Boolean) {
        scope.launch { report(flow.onConfigureResult(ok)) }
    }

    /** Opens [widgetId]'s configure activity again (its menu's Reconfigure). */
    @MainThread
    fun reconfigure(widgetId: Int) {
        if (screens?.reconfigure(widgetId) != true) say(R.string.widget_reconfigure_failed, emptyArray())
    }

    private suspend fun placeOnPanel(add: PendingWidgetAdd, target: WidgetTarget.PanelCard): PlaceResult {
        val card = PanelCard(add.itemId, PanelCardKind.WIDGET, add.widgetId, add.provider, target.heightDp)
        return when (layout.editPanel { cards -> addPanelCard(cards, card, target.position ?: cards.size) }) {
            is PanelEditResult.Saved -> PlaceResult.Placed(null)
            is PanelEditResult.Refused -> PlaceResult.Refused
            is PanelEditResult.NotPossible, is PanelEditResult.Unchanged -> PlaceResult.NoRoom
        }
    }

    private fun report(outcome: AddOutcome?) {
        when (outcome) {
            is AddOutcome.Placed -> outcome.pageIndex?.takeIf { it >= 0 }?.let { say(R.string.widget_added_to_page, arrayOf(it + 1)) }
            AddOutcome.NoRoom -> say(R.string.home_no_room, emptyArray())
            AddOutcome.Refused -> say(R.string.home_save_failed, emptyArray())
            AddOutcome.Failed -> say(R.string.widget_add_failed, emptyArray())
            AddOutcome.Cancelled, null -> Unit
        }
    }

    private fun newId(): String = UUID.randomUUID().toString()

    private companion object {
        /** Only until home has measured itself: a typical phone's grid. */
        val FALLBACK_GRID = Grid(5, 6)
        val FALLBACK_CELL = CellSize(75f, 90f)
    }
}
