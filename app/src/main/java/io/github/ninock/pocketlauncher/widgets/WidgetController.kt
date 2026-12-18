package io.github.ninock.pocketlauncher.widgets

import android.appwidget.AppWidgetProviderInfo
import android.util.Log
import androidx.annotation.MainThread
import androidx.lifecycle.SavedStateHandle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.backup.fillPanelPlaceholder
import io.github.ninock.pocketlauncher.core.backup.fillWidgetPlaceholder
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.addToStack
import io.github.ninock.pocketlauncher.core.layout.canStack
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.panel.addPanelCard
import io.github.ninock.pocketlauncher.core.panel.onPage
import io.github.ninock.pocketlauncher.core.widgets.CellSize
import io.github.ninock.pocketlauncher.core.widgets.WidgetSizeSpec
import io.github.ninock.pocketlauncher.core.widgets.WidgetSpans
import io.github.ninock.pocketlauncher.core.widgets.defaultPanelCardHeightDp
import io.github.ninock.pocketlauncher.core.widgets.hasRoomFor
import io.github.ninock.pocketlauncher.core.widgets.newWidgetItem
import io.github.ninock.pocketlauncher.core.widgets.placeWidget
import io.github.ninock.pocketlauncher.core.widgets.widgetSpansNow
import io.github.ninock.pocketlauncher.core.widgets.withPaddedMinSpans
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.data.LayoutRepository
import io.github.ninock.pocketlauncher.data.PanelEditResult
import io.github.ninock.pocketlauncher.home.HomeEditor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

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
 * The add in progress lives in [saved]; spans come from [WidgetHost.spansFor], shared with pin requests.
 */
class WidgetController(
    val host: WidgetHost,
    private val editor: HomeEditor,
    private val layout: LayoutRepository,
    saved: SavedStateHandle,
    private val scope: CoroutineScope,
    private val say: (Int, Array<out Any>) -> Unit,
) {
    private var screens: WidgetScreens? = null

    private val placer = object : WidgetPlacer {
        override suspend fun hasRoom(target: WidgetTarget, span: Span, minSpan: Span): Boolean {
            if (target is WidgetTarget.Stack) {
                // L7: the stack (or the widget it is made of) is still there, and the new widget's minimum fits it.
                val shown = layout.fitted.value?.layout ?: layout.awaitLoaded()
                return shown.item(target.itemId)?.let { canStack(it, newWidgetItem(PROBE_ID, 0, "", 0, span, minSpan)) } == true
            }
            val spot = target.homeSpot() ?: return true
            val grid = layout.geometry.filterNotNull().first().grid
            val shown = layout.fitted.value?.layout ?: layout.awaitLoaded()
            return hasRoomFor(shown, span, minSpan, spot, grid)
        }

        override suspend fun place(add: PendingWidgetAdd): PlaceResult {
            val target = add.target
            if (target is WidgetTarget.PanelCard) return placeOnPanel(add, target)
            if (target is WidgetTarget.HomePlaceholder) return fillOnHome(add, target)
            if (target is WidgetTarget.PanelPlaceholder) return fillOnPanel(add, target)
            val item = newWidgetItem(add.itemId, add.widgetId, add.provider, add.userSerial, add.span, add.minSpan)
            if (target is WidgetTarget.Stack) return placeInStack(item, target)
            val spot = target.homeSpot() ?: return PlaceResult.NoRoom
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

    /** A home cell's size now, in dp ([WidgetHost.cellSizeNow]). */
    fun cellSizeNow(): CellSize = host.cellSizeNow()

    /** The spans a widget declaring [size] gets on home's grid now, drawn with [padding] ([WidgetHost.spansFor]). */
    fun spansFor(size: WidgetSizeSpec, padding: Boolean = true): WidgetSpans = host.spansFor(size, padding)

    /**
     * A widget card's height before the user sets one, for [info]'s widget with the card's own [padding]: as tall as it
     * is on home with that Padding, never below its provider's smallest height (`:core`'s defaultPanelCardHeightDp).
     */
    fun defaultCardHeightDp(info: AppWidgetProviderInfo, padding: Boolean): Int =
        defaultPanelCardHeightDp(host.sizeSpecOf(info), host.cellSizeNow(), host.gridNow(), padding)

    /**
     * Adds [provider]'s widget at [target] (spec §6.6's five steps), to be drawn with [padding] (a stack's own, when it
     * joins one); the outcome is told in the snackbar.
     */
    @MainThread
    fun add(provider: WidgetProvider, target: WidgetTarget, padding: Boolean = true) {
        val spans = spansFor(provider.size, padding)
        scope.launch {
            report(flow.start(provider.choice.provider, provider.choice.userSerial, spans.span, spans.minSpan, target, provider.size))
        }
    }

    /**
     * Fills the restored widget placeholder [itemId] on home (L2): runs the add flow (bind, configure) for its
     * [provider] in profile [userSerial], and the bound widget takes the placeholder's spot, span and settings. Allowed
     * while home is locked, like the widget's own taps: nothing on home moves.
     */
    @MainThread
    fun addToPlaceholder(itemId: String, provider: String, userSerial: Long, span: Span) {
        scope.launch { report(flow.start(provider, userSerial, span, span, WidgetTarget.HomePlaceholder(itemId))) }
    }

    /** Like [addToPlaceholder], for the restored placeholder card [cardId] in the left panel. */
    @MainThread
    fun addToPanelPlaceholder(cardId: String, provider: String, userSerial: Long) {
        scope.launch { report(flow.start(provider, userSerial, Span.ONE, Span.ONE, WidgetTarget.PanelPlaceholder(cardId))) }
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

    private val minimumsRaised = AtomicBoolean(false)

    /**
     * Once per process, after home has measured itself (I fix wave): widgets placed before the Padding's inset existed
     * kept a minimum span counted without it, which `fit` could shrink them to (fewer columns), below what they need
     * drawn padded. Each widget on a page with Padding on whose span holds its minimum counted with the inset gets that
     * minimum stored (`:core`'s withPaddedMinSpans); the others are drawn edge to edge instead (drawsPadded), so their
     * own minimum stays right. A system edit of the stored minimums only: nothing moves, no fitted positions are kept,
     * and the home screen lock doesn't apply. Providers are asked off the main thread.
     */
    suspend fun raiseLegacyMinimums() {
        if (!minimumsRaised.compareAndSet(false, true)) return
        val grid = layout.geometry.filterNotNull().first().grid
        val stored = layout.awaitLoaded()
        val cell = host.cellSizeNow()
        val padded = withContext(Dispatchers.IO) {
            stored.items.filter { it.kind == ItemKind.WIDGET && it.widgetPadding && it.container is Container.Page }.mapNotNull { item ->
                val info = item.target.widgetId?.let(host::info) ?: return@mapNotNull null
                item.id to widgetSpansNow(host.sizeSpecOf(info), cell, grid, padding = true).minSpan
            }.toMap()
        }
        if (padded.isEmpty()) return
        val result = layout.editStored { current -> withPaddedMinSpans(current, padded) }
        if (result is EditResult.Saved) Log.i(TAG, "Counted the Padding's inset in the minimum of widgets placed before it")
    }

    /** L7: the new widget [item] into the stack at [target], or into a new one with the widget there. */
    private suspend fun placeInStack(item: LayoutItem, target: WidgetTarget.Stack): PlaceResult =
        when (editor.edit { l, _ -> addToStack(l, target.itemId, item, newId()) }) {
            is EditResult.Saved -> PlaceResult.Placed(null)
            is EditResult.Refused -> PlaceResult.Refused
            is EditResult.NotPossible, is EditResult.Unchanged -> PlaceResult.NoRoom
        }

    private suspend fun placeOnPanel(add: PendingWidgetAdd, target: WidgetTarget.PanelCard): PlaceResult {
        val card = PanelCard(add.itemId, PanelCardKind.WIDGET, add.widgetId, add.provider, target.heightDp)
            .let { c -> target.pageId?.let { c.onPage(it) } ?: c }
        return when (layout.editPanel { cards -> addPanelCard(cards, card, target.position ?: cards.size) }) {
            is PanelEditResult.Saved -> PlaceResult.Placed(null)
            is PanelEditResult.Refused -> PlaceResult.Refused
            is PanelEditResult.NotPossible, is PanelEditResult.Unchanged -> PlaceResult.NoRoom
        }
    }

    /** Puts the bound widget into its home placeholder: a system edit of the stored item, so nothing else moves. */
    private suspend fun fillOnHome(add: PendingWidgetAdd, target: WidgetTarget.HomePlaceholder): PlaceResult =
        when (layout.editStored { l -> fillWidgetPlaceholder(l, target.itemId, add.widgetId) }) {
            is EditResult.Saved -> PlaceResult.Placed(null)
            is EditResult.Refused -> PlaceResult.Refused
            is EditResult.NotPossible, is EditResult.Unchanged -> PlaceResult.NoRoom
        }

    private suspend fun fillOnPanel(add: PendingWidgetAdd, target: WidgetTarget.PanelPlaceholder): PlaceResult =
        when (layout.editPanel { cards -> fillPanelPlaceholder(cards, target.cardId, add.widgetId) }) {
            is PanelEditResult.Saved -> PlaceResult.Placed(null)
            is PanelEditResult.Refused -> PlaceResult.Refused
            is PanelEditResult.NotPossible, is PanelEditResult.Unchanged -> PlaceResult.NoRoom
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
        const val TAG = "WidgetController"

        /** The id of the stand-in a new widget is checked against a stack with. */
        const val PROBE_ID = "\u0000probe"
    }
}
