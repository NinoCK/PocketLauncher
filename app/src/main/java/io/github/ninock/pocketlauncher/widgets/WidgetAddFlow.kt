package io.github.ninock.pocketlauncher.widgets

import android.util.Log
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.widgets.HomeSpot
import io.github.ninock.pocketlauncher.core.widgets.WidgetSizeSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Where a new widget goes. Serializable, because an add in progress survives process death (spec §6.6). Home targets
 * are placed through home's single writer; [PanelCard] makes a card in the left panel (Milestone F builds its UI).
 */
@Serializable
sealed interface WidgetTarget {
    /** Home page index [pageIndex]: its first spot that fits, else a later or new page (a tap in the picker). */
    @Serializable
    @SerialName("home_page")
    data class HomePage(val pageIndex: Int) : WidgetTarget

    /** Exactly at ([x], [y]) of home page [pageId], pushing others aside (a drag from the picker). */
    @Serializable
    @SerialName("home_cell")
    data class HomeCell(val pageId: String, val x: Int, val y: Int) : WidgetTarget

    /** At ([x], [y]) of a new page [pageId] after the last (a drag onto the page after the last). */
    @Serializable
    @SerialName("home_new_page")
    data class HomeNewPage(val pageId: String, val x: Int, val y: Int) : WidgetTarget

    /**
     * A widget card in the left panel, at [position] (the end when null), [heightDp] tall (its own when null), on the
     * Cards page [pageId] (L21; null: the first Cards page).
     */
    @Serializable
    @SerialName("panel_card")
    data class PanelCard(val position: Int? = null, val heightDp: Int? = null, val pageId: String? = null) : WidgetTarget

    /** The restored widget placeholder [itemId] on home (L2): the bound widget fills it, at its spot and span. */
    @Serializable
    @SerialName("home_placeholder")
    data class HomePlaceholder(val itemId: String) : WidgetTarget

    /** The restored widget placeholder card [cardId] in the left panel (L2): the bound widget fills it. */
    @Serializable
    @SerialName("panel_placeholder")
    data class PanelPlaceholder(val cardId: String) : WidgetTarget

    /**
     * Into the widget stack [itemId] on home, at its span, or, when [itemId] is a plain widget, into a new stack with
     * it (L7: a widget's or a stack's Add to stack).
     */
    @Serializable
    @SerialName("stack")
    data class Stack(val itemId: String) : WidgetTarget
}

/**
 * The home spot of a home target; null for a panel card, for a stack (it goes where the stack stands) and for a
 * placeholder, which has its spot already.
 */
fun WidgetTarget.homeSpot(): HomeSpot? = when (this) {
    is WidgetTarget.HomePage -> HomeSpot.OnPage(pageIndex)
    is WidgetTarget.HomeCell -> HomeSpot.AtCell(pageId, Cell(x, y))
    is WidgetTarget.HomeNewPage -> HomeSpot.OnNewPage(pageId, Cell(x, y))
    is WidgetTarget.PanelCard, is WidgetTarget.HomePlaceholder, is WidgetTarget.PanelPlaceholder, is WidgetTarget.Stack -> null
}

/** Which step an add waits on. */
@Serializable
enum class AddStep {
    /** The user is asked to allow binding (`ACTION_APPWIDGET_BIND`). */
    BIND,

    /** The provider's configure activity is up. */
    CONFIGURE,
}

/**
 * An add in progress, from the moment its widget id is allocated until the widget is placed or its id freed: what is
 * kept in `SavedStateHandle` so the add can finish after process death (a configure screen can take a while).
 *
 * @property itemId the id the placed item (or panel card) gets.
 */
@Serializable
data class PendingWidgetAdd(
    val widgetId: Int,
    val provider: String,
    val userSerial: Long,
    val target: WidgetTarget,
    val spanW: Int,
    val spanH: Int,
    val minSpanW: Int,
    val minSpanH: Int,
    val itemId: String,
    val step: AddStep,
) {
    val span: Span get() = Span(spanW, spanH)
    val minSpan: Span get() = Span(minSpanW, minSpanH)

    fun encode(): String = JSON.encodeToString(serializer(), this)

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true }

        /** The add [text] holds; null when it doesn't decode (written by another version, say). */
        fun decode(text: String?): PendingWidgetAdd? = text?.let {
            try {
                JSON.decodeFromString(serializer(), it)
            } catch (_: Exception) {
                null
            }
        }
    }
}

/** What the add flow needs from the widget host (spec §6.6 steps 2–4). Blocking binder calls; run off the main thread. */
interface WidgetBinder {
    /** Step 2: a new widget id under the launcher's own host id. */
    fun allocate(): Int

    /**
     * Step 3: binds [widgetId] to [provider] in profile [userSerial] when the launcher is allowed to; false otherwise.
     * The bind tells the provider the size it will be drawn at, at [target] with [span] ([spec]: its declared sizes,
     * null when not known), worked out as its layout will, so the widget hears that size once.
     */
    fun bindIfAllowed(widgetId: Int, provider: String, userSerial: Long, span: Span, target: WidgetTarget, spec: WidgetSizeSpec? = null): Boolean

    /** Step 4: true when the bound widget has a configure activity to run first. */
    fun needsConfigure(widgetId: Int): Boolean

    /** Frees [widgetId]: every cancel or failure ends here. */
    fun delete(widgetId: Int)
}

/**
 * The system screens the add flow shows (from the home window, on the main thread). Each returns false when the screen
 * can't be shown; otherwise its result comes back through [WidgetAddFlow.onBindResult] or
 * [WidgetAddFlow.onConfigureResult], possibly in a new process.
 */
interface WidgetAddUi {
    fun askToBind(widgetId: Int, provider: String, userSerial: Long): Boolean

    fun configure(widgetId: Int): Boolean
}

/** Step 1 and step 5: room for the widget, and placing it (home's single writer, or the panel's cards). */
interface WidgetPlacer {
    suspend fun hasRoom(target: WidgetTarget, span: Span, minSpan: Span): Boolean

    suspend fun place(add: PendingWidgetAdd): PlaceResult
}

/** How placing a bound widget went. */
sealed interface PlaceResult {
    /** Placed, on home page [pageIndex] (null for a panel card). */
    data class Placed(val pageIndex: Int?) : PlaceResult

    /** There was no room after all. */
    data object NoRoom : PlaceResult

    /** The layout refused the write (read-only, a full disk): "Couldn't save the change". */
    data object Refused : PlaceResult
}

/** How an add ended. Every outcome but [Placed] has freed the widget id (or never allocated one). */
sealed interface AddOutcome {
    data class Placed(val pageIndex: Int?) : AddOutcome

    /** No room for the widget; for a full spot, checked before an id was allocated. */
    data object NoRoom : AddOutcome

    /** The user said no (to binding, or in the configure screen). */
    data object Cancelled : AddOutcome

    /** The host or a system screen failed. */
    data object Failed : AddOutcome

    /** The layout refused the write. */
    data object Refused : AddOutcome
}

/** Where the add in progress is kept: `SavedStateHandle` in the app, a field in tests. */
interface PendingAddStore {
    var pending: PendingWidgetAdd?
}

/**
 * The widget add flow (spec §6.6), in this order:
 * 1. check there's room for the default span ([WidgetPlacer.hasRoom]);
 * 2. allocate a widget id;
 * 3. `bindAppWidgetIdIfAllowed`, else ask the user (`ACTION_APPWIDGET_BIND`, an activity result);
 * 4. the provider's configure activity when it has one (an activity result);
 * 5. place it (a WIDGET item, or a panel card).
 *
 * From step 2 on the add is [PendingAddStore.pending], so a result that arrives in a new process finishes it. Any
 * cancel or failure deletes the id, and so does a refused or roomless placement. One add at a time: starting another
 * abandons (and frees) one that never came back. Binder calls run on [io]; the UI calls on the caller's thread.
 */
class WidgetAddFlow(
    private val binder: WidgetBinder,
    private val placer: WidgetPlacer,
    private val store: PendingAddStore,
    private val io: CoroutineDispatcher,
    private val newId: () -> String,
) {
    /** The screens to show; null while no home window is attached (a result then waits for one). */
    var ui: WidgetAddUi? = null

    private val lock = Mutex()

    /** The widget id an add in progress holds, so the orphan sweep spares it. */
    val pendingWidgetId: Int? get() = store.pending?.widgetId

    /**
     * Starts adding [provider] (profile [userSerial]) at [target] with [span], shrinkable to [minSpan]; [spec] is its
     * declared sizes, for the size its bind carries. Returns the outcome when the add ended without a system screen, or
     * null while it waits on one.
     */
    suspend fun start(provider: String, userSerial: Long, span: Span, minSpan: Span, target: WidgetTarget, spec: WidgetSizeSpec? = null): AddOutcome? = lock.withLock {
        store.pending?.let { stale ->
            Log.w(TAG, "Abandoning an earlier widget add that never finished (id ${stale.widgetId})")
            free(stale)
        }
        if (!placer.hasRoom(target, span, minSpan)) return@withLock AddOutcome.NoRoom
        val widgetId = io { binder.allocate() } ?: return@withLock AddOutcome.Failed
        val add = PendingWidgetAdd(widgetId, provider, userSerial, target, span.w, span.h, minSpan.w, minSpan.h, newId(), AddStep.BIND)
        store.pending = add
        val bound = io { binder.bindIfAllowed(widgetId, provider, userSerial, span, target, spec) }
        when (bound) {
            true -> afterBind(add)
            false -> if (ui?.askToBind(widgetId, provider, userSerial) == true) null else fail(add)
            null -> fail(add)
        }
    }

    /** The bind screen's result. Null while the add goes on to the configure screen, or when no add waited on it. */
    suspend fun onBindResult(allowed: Boolean): AddOutcome? = lock.withLock {
        val add = store.pending?.takeIf { it.step == AddStep.BIND } ?: return@withLock null
        if (allowed) afterBind(add) else cancel(add)
    }

    /** The configure screen's result. Null when no add waited on it. */
    suspend fun onConfigureResult(ok: Boolean): AddOutcome? = lock.withLock {
        val add = store.pending?.takeIf { it.step == AddStep.CONFIGURE } ?: return@withLock null
        if (ok) place(add) else cancel(add)
    }

    private suspend fun afterBind(add: PendingWidgetAdd): AddOutcome? {
        val configure = io { binder.needsConfigure(add.widgetId) } ?: return fail(add)
        if (!configure) return place(add)
        val configuring = add.copy(step = AddStep.CONFIGURE)
        store.pending = configuring
        return if (ui?.configure(add.widgetId) == true) null else fail(configuring)
    }

    private suspend fun place(add: PendingWidgetAdd): AddOutcome {
        val result = try {
            placer.place(add)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Placing widget ${add.widgetId} failed", e)
            PlaceResult.Refused
        }
        return when (result) {
            is PlaceResult.Placed -> {
                store.pending = null
                AddOutcome.Placed(result.pageIndex)
            }
            PlaceResult.NoRoom -> free(add).let { AddOutcome.NoRoom }
            PlaceResult.Refused -> free(add).let { AddOutcome.Refused }
        }
    }

    private suspend fun cancel(add: PendingWidgetAdd): AddOutcome {
        free(add)
        return AddOutcome.Cancelled
    }

    private suspend fun fail(add: PendingWidgetAdd): AddOutcome {
        free(add)
        return AddOutcome.Failed
    }

    /** Deletes [add]'s id and forgets it. */
    private suspend fun free(add: PendingWidgetAdd) {
        store.pending = null
        io { binder.delete(add.widgetId) }
    }

    /** Runs a binder call on [io]; null (logged) when it throws. */
    private suspend fun <T> io(block: () -> T): T? = try {
        withContext(io) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Widget host call failed", e)
        null
    }

    private companion object {
        const val TAG = "WidgetAddFlow"
    }
}
