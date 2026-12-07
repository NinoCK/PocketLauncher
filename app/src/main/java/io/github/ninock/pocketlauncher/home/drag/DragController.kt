package io.github.ninock.pocketlauncher.home.drag

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.drag.Box
import io.github.ninock.pocketlauncher.core.drag.Drop
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.drag.DropPreview
import io.github.ninock.pocketlauncher.core.drag.DropTarget
import io.github.ninock.pocketlauncher.core.drag.Point
import io.github.ninock.pocketlauncher.core.drag.TargetArea
import io.github.ninock.pocketlauncher.core.drag.applyDrop
import io.github.ninock.pocketlauncher.core.drag.clippedTo
import io.github.ninock.pocketlauncher.core.drag.edgeFlip
import io.github.ninock.pocketlauncher.core.drag.folderColumns
import io.github.ninock.pocketlauncher.core.drag.hitTest
import io.github.ninock.pocketlauncher.core.drag.previewDrop
import io.github.ninock.pocketlauncher.core.drag.resolveDrop
import io.github.ninock.pocketlauncher.core.drag.stackCandidate
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.home.HomeModel
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.TileEffects
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import io.github.ninock.pocketlauncher.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.hypot

/**
 * What a long press picked up: everything its menu and a drag that follows it need.
 *
 * @property item what lands on drop: a placed item (by its id) or, with [isNew], a new one (an app from the drawer).
 * @property uninstall the app the Uninstall target would remove; null hides that target.
 * @property icon the icon's coordinates: the picture lifts from them, and springs back to them.
 * @property picture draws the dragged picture, filling the icon's size.
 * @property menu the item's menu, shown at the long press; null for none.
 * @property onDragStart called when a drag starts from this pick-up (the drawer closes itself, say).
 * @property size the picture's size in root pixels when it isn't the icon's (a widget from the picker is dragged at
 *   the size it will have on home); the finger keeps its place on the picture, in proportion.
 * @property place when set, a drop is handed to it instead of being written here: it gets the drop and the id the
 *   page after the last would get, and places the item itself (a widget from the picker runs the add flow, which
 *   binds and maybe configures the widget first). The picture fades where it was dropped.
 */
class PickUp(
    val item: LayoutItem,
    val isNew: Boolean,
    val uninstall: AppKey?,
    val icon: LayoutCoordinates,
    val picture: @Composable () -> Unit,
    val menu: MenuRequest?,
    val onDragStart: () -> Unit = {},
    val size: Size? = null,
    val place: (suspend (drop: Drop, newPageId: String) -> Unit)? = null,
)

/** What the drag controller needs from the rest of home: the layout on show, the one writer, and a few services. */
interface DragHost {
    /** What home shows now: its layout and grid. Null until it has loaded. */
    fun shown(): HomeModel?

    /**
     * Writes a drop (once, on release) through the single writer. [undoable] marks a drop on Remove, which offers
     * Undo ([removed]): a widget it removes keeps its id until the offer lapses.
     */
    suspend fun edit(undoable: Boolean, transform: (Layout, HomeGeometry) -> Layout?): EditResult

    /** Suspends until home shows the stored layout [layout] (the one a write produced), or a short timeout. */
    suspend fun awaitShown(layout: Layout)

    /** Pages added in this edit-mode session, kept even while empty. */
    fun keepPages(): Set<String>

    /**
     * The id the page after the last one gets when something is dropped on it: the pager shows that page under this
     * key already, so the new page takes its place without the pager moving.
     */
    fun newPageId(): String

    /** The pager's page in view, and how many pages it has (the trailing new page included). */
    fun currentPage(): Int

    fun pageCount(): Int

    /** Shows page [index] (scrolling). */
    fun showPage(index: Int)

    /** Asks the system to uninstall [key]'s app. */
    fun uninstall(key: AppKey)

    /** Shows a short in-tree message (a string resource). */
    fun say(message: Int)

    /** An item was dropped on Remove: offer Undo for the edit from [before] to [after]. */
    fun removed(before: Layout, after: Layout)
}

/** Where a drag is: following the finger, or flying to where it landed (or back). */
enum class DragPhase { DRAGGING, SETTLING }

/** A drag in progress. Its fast-changing parts (the finger, the settle flight) are read only while drawing. */
@Stable
class DragSession internal constructor(
    val pickUp: PickUp,
    /** The picture's size, in pixels: the icon's. */
    val size: Size,
    /** Where the finger holds the picture, from its top left. */
    val grab: Offset,
    finger: Offset,
) {
    val item: LayoutItem get() = pickUp.item

    var phase: DragPhase by mutableStateOf(DragPhase.DRAGGING)
        internal set

    /** The finger, in root pixels. Read it in a graphics layer or draw lambda only. */
    var finger: Offset by mutableStateOf(finger)
        internal set

    /** The target under the picture, for the Remove and Uninstall highlight. Changes only when the target does. */
    var hovered: DropTarget? by mutableStateOf(null)
        internal set

    /** What a drop right now would do. */
    var drop: Drop by mutableStateOf(Drop.Nowhere)
        internal set

    internal val lift = Animatable(1f)
    internal val fade = Animatable(1f)
    internal var flight: Animatable<Offset, AnimationVector2D>? by mutableStateOf(null)

    /** The picture's top left, in root pixels: following the finger, or the settle flight. */
    val topLeft: Offset get() = flight?.value ?: (finger - grab)

    val scale: Float get() = lift.value

    val alpha: Float get() = fade.value

    /** The picture's centre: what a drop on a page or the dock is placed by. */
    internal val centre: Offset get() = finger - grab + Offset(size.width / 2f, size.height / 2f)
}

/** One item moved aside by the push preview: shown [shift] cells away while it still stands at [from]. */
private class PreviewShift(val from: Cell, val shift: Animatable<Offset, AnimationVector2D>)

/**
 * An open folder's grid as a drop target: [columns] × [rows] slots laid over [content] (the grid itself, scrolled with
 * it), taking drops where [viewport] shows it. Its slots are measured from both at hit-test time, as drawn, so a
 * scroll, the card's grow or the full-screen folder standing back are always included.
 */
private class FolderGridSpot(val folderId: String, val columns: Int, val rows: Int, val viewport: LayoutCoordinates, val content: LayoutCoordinates)

/**
 * The one drag controller of the home window (spec §5.1, §6.2). It lives at the root of `HomeScreen`:
 * - **Input**: the root's pointer input ([dragInput]) reports every pointer in the Initial pass and consumes the
 *   stream only while a long press has armed a drag or a drag is in progress, so the pager, the drawer and the swipe
 *   gestures never see it.
 * - **Menu, then drag**: [longPress] opens the item's menu at once; moving the finger more than [DRAG_SLOP] from the
 *   long-press point closes it and starts the drag, in the same gesture. Lifting the finger keeps the menu open.
 * - **Targets**: pages, the dock, the open folder, the new page and the Remove / Uninstall targets register their
 *   coordinates ([register], usually through [dropTarget]); a drop is resolved with `:core`'s [hitTest] and
 *   [resolveDrop], so the rules are tested on the JVM.
 * - **Preview**: other items move aside after a short dwell, as UI state only (an animated shift per item id, read
 *   by the tiles while drawing). Holding at a side edge flips the page. Holding a widget over the middle of another
 *   widget or a stack for [STACK_HOLD_MS] highlights it: a drop then stacks them. Nothing is written while dragging.
 * - **Drop**: the layout is written once, through [DragHost.edit], with `:core`'s [applyDrop]; then the picture flies
 *   to where the item landed. A refused write says "Couldn't save the change" and the picture springs back, as it
 *   does when nothing fits.
 *
 * Milestones D and F reuse it: a widget from the picker or a panel card is just another [PickUp].
 */
@Stable
class DragController(
    private val scope: CoroutineScope,
    private val state: HomeState,
    private val density: Density,
    private val haptics: HapticFeedback,
    private val host: DragHost,
    private val flightSpec: AnimationSpec<Offset> = Motion.dragFlight(),
    private val liftSpec: AnimationSpec<Float> = Motion.dragLift(),
) : TileEffects {
    /** The drag in progress or settling; null when none is. Changes only when a drag starts or ends. */
    var session: DragSession? by mutableStateOf(null)
        private set

    /** True while an item follows the finger. */
    val dragging: Boolean get() = session?.phase == DragPhase.DRAGGING

    private class Armed(val pickUp: PickUp, val press: Offset)

    private var armed: Armed? = null
    private var pointer: Offset = Offset.Zero
    private var pointerDown = false

    private val targets = LinkedHashMap<String, Pair<DropTarget, LayoutCoordinates>>()
    private val folderGrids = LinkedHashMap<String, FolderGridSpot>()
    private val icons = HashMap<String, LayoutCoordinates>()
    private var folderCard: LayoutCoordinates? = null
    private var pager: LayoutCoordinates? = null

    private val shifts = mutableStateMapOf<String, PreviewShift>()
    private var highlighted by mutableStateOf<String?>(null)

    /** How much the highlighted tile grows: less for a large folder, so it doesn't climb over its neighbours. */
    private var highlightGrowth = HIGHLIGHT_GROWTH
    private val highlight = Animatable(0f)

    /** The drop the push preview shows now, if any. */
    private var previewed: Drop? = null

    private var dwellJob: Job? = null
    private var edgeJob: Job? = null
    private var leaveJob: Job? = null

    /** The widget or stack whose middle a dragged widget is over, and the one it has been held over long enough to join. */
    private var stackOver: String? = null
    private var stackHeld: String? = null
    private var stackJob: Job? = null

    private val dragSlopPx get() = with(density) { DRAG_SLOP.toPx() }
    private val edgePx get() = with(density) { EDGE.toPx() }

    init {
        // Back and HOME cancel a drag first; Back then does nothing else.
        state.interrupt = {
            val dragged = session?.takeIf { it.phase == DragPhase.DRAGGING }
            armed = null
            dragged?.let { springBack(it) }
            dragged != null
        }
        // Turning the home screen lock on ends a drag armed or under way the same way (HomeState.setLock).
        state.dragging = { ownsPointer }
    }

    // Registration.

    /** Registers [target] at [coordinates] under [key], replacing what was there. */
    fun register(key: String, target: DropTarget, coordinates: LayoutCoordinates) {
        targets[key] = target to coordinates
    }

    /** Forgets the target [key], if [coordinates] (when given) are still the ones registered. */
    fun unregister(key: String, coordinates: LayoutCoordinates? = null) {
        if (coordinates == null || targets[key]?.second === coordinates) targets.remove(key)
        if (coordinates == null || folderGrids[key]?.viewport === coordinates) folderGrids.remove(key)
    }

    /**
     * Registers the open folder [folderId]'s grid under [key]: [columns] × [rows] slots over [content], taking drops
     * where [viewport] shows it (the card's, or the full-screen folder's). Its slots are measured as drawn when a drop
     * is resolved, never from the numbers of the last layout.
     */
    fun registerFolderGrid(key: String, folderId: String, columns: Int, rows: Int, viewport: LayoutCoordinates, content: LayoutCoordinates) {
        folderGrids[key] = FolderGridSpot(folderId, columns.coerceAtLeast(1), rows.coerceAtLeast(1), viewport, content)
    }

    /** Tracks the icon of item [id], so a drop can fly to it and a menu can anchor to it. */
    fun trackIcon(id: String, coordinates: LayoutCoordinates) {
        icons[id] = coordinates
    }

    fun untrackIcon(id: String, coordinates: LayoutCoordinates) {
        if (icons[id] === coordinates) icons.remove(id)
    }

    /** The open folder card, so a drag that leaves it closes the folder. */
    fun trackFolderCard(coordinates: LayoutCoordinates?) {
        folderCard = coordinates
    }

    /**
     * The pager, as drawn (edit mode's zoom and the drag's shrink included): pages take drops only where it shows
     * them, and holding the finger at a side edge level with it flips the page.
     */
    fun trackPager(coordinates: LayoutCoordinates) {
        pager = coordinates
    }

    /** The root bounds of item [id]'s icon, when it is on screen. */
    fun iconBounds(id: String): Rect? = icons[id]?.takeIf { it.isAttached }?.let(::rootBounds)

    /** The root bounds (as drawn) of the drop target registered under [key] (say "page:<id>"), when it is on screen. */
    fun targetBounds(key: String): Rect? = targets[key]?.second?.takeIf { it.isAttached }?.let(::rootBounds)

    // What tiles read while drawing.

    /** True for the item whose picture is being dragged: its own tile stays hidden until the drag ends. */
    override fun isHidden(id: String): Boolean = session?.item?.id == id

    /**
     * How far, in cells, the push preview shows item [id] away from [cell], where it stands. Zero once the item is
     * somewhere else (the layout was written), so a tile never moves twice.
     */
    override fun shiftOf(id: String, cell: Cell): Offset {
        val shift = shifts[id] ?: return Offset.Zero
        return if (shift.from == cell) shift.shift.value else Offset.Zero
    }

    /** 1 for most tiles; a little larger for the icon or folder a drop would merge into. */
    override fun scaleOf(id: String): Float = if (highlighted == id) 1f + highlightGrowth * highlight.value else 1f

    // Input.

    /**
     * A long press on an item: opens its menu and arms a drag that starts once the finger moves away. A previous drop
     * still settling (its picture in flight) ends at once, so the new press is never lost; its write carries on.
     * While home is locked (I4) nothing is armed: every drag (on home, in the dock, out of a folder, from the drawer)
     * starts here, so the menu opens and moving on does nothing.
     */
    fun longPress(pickUp: PickUp, at: Offset) {
        val previous = session
        if (previous != null) {
            if (previous.phase == DragPhase.DRAGGING) return
            end(previous)
        }
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        pickUp.menu?.let(state::openMenu)
        armed = if (pointerDown && state.allows(HomeAction.DRAG)) Armed(pickUp, at) else null
    }

    /** True while the controller owns the pointer stream: the root consumes every change then. */
    val ownsPointer: Boolean get() = armed != null || dragging

    internal fun onDown(at: Offset) {
        pointerDown = true
        pointer = at
    }

    internal fun onMove(at: Offset) {
        pointer = at
        val arm = armed
        if (arm != null && !dragging) {
            if (hypot(at.x - arm.press.x, at.y - arm.press.y) > dragSlopPx) start(arm, at)
            return
        }
        val s = session ?: return
        if (s.phase != DragPhase.DRAGGING) return
        s.finger = at
        hover(s)
    }

    /** The finger lifted; true when the controller owned the gesture. */
    internal fun onUp(at: Offset): Boolean {
        pointerDown = false
        pointer = at
        if (armed != null && !dragging) {
            // A long press without a drag: the menu stays open.
            armed = null
            return true
        }
        val s = session ?: return false
        if (s.phase != DragPhase.DRAGGING) return false
        s.finger = at
        hover(s)
        release(s)
        return true
    }

    internal fun onCancel() {
        pointerDown = false
        armed = null
        session?.takeIf { it.phase == DragPhase.DRAGGING }?.let { springBack(it) }
    }

    private fun start(arm: Armed, at: Offset) {
        armed = null
        val pick = arm.pickUp
        val icon = pick.icon.takeIf { it.isAttached }?.let(::rootBounds) ?: return
        arm.pickUp.menu?.let { state.closeMenu(it) }
        pick.onDragStart()
        val size = pick.size ?: icon.size
        val press = arm.press - icon.topLeft
        val grab = if (pick.size == null || icon.width <= 0f || icon.height <= 0f) press else Offset(press.x * size.width / icon.width, press.y * size.height / icon.height)
        val s = DragSession(pick, size, grab, at)
        session = s
        scope.launch { s.lift.animateTo(LIFTED_SCALE, liftSpec) }
        hover(s)
    }

    // Hovering.

    private fun activeAreas(): List<TargetArea> {
        val folderOpen = state.folder != null
        val shown = pagerBox()
        val folderAreas = if (!folderOpen) {
            emptyList()
        } else {
            folderGrids.values.mapNotNull { spot ->
                if (!spot.viewport.isAttached || !spot.content.isAttached) return@mapNotNull null
                val grid = rootBounds(spot.content)
                val target = DropTarget.FolderGrid(
                    folderId = spot.folderId,
                    columns = spot.columns,
                    slotWidth = grid.width / spot.columns,
                    slotHeight = grid.height / spot.rows,
                    originX = grid.left,
                    originY = grid.top,
                )
                TargetArea(target, rootBounds(spot.viewport).toBox())
            }
        }
        return folderAreas + targets.values.mapNotNull { (target, coordinates) ->
            if (!coordinates.isAttached) return@mapNotNull null
            // While a folder is open only it and the top targets take drops; home is under its scrim.
            val allowed = when (target) {
                DropTarget.Remove, DropTarget.Uninstall -> true
                is DropTarget.FolderGrid -> folderOpen
                else -> !folderOpen
            }
            if (!allowed) return@mapNotNull null
            val bounds = rootBounds(coordinates).toBox()
            // A page takes drops only where the pager shows it: never a neighbour beyond edit mode's zoom.
            val visible = if ((target is DropTarget.Page || target is DropTarget.NewPage) && shown != null) bounds.clippedTo(shown) else bounds
            TargetArea(target, bounds, visible)
        }
    }

    private fun pagerBox(): Box? = pager?.takeIf { it.isAttached }?.let { rootBounds(it).toBox() }

    private fun hover(s: DragSession) {
        val model = host.shown() ?: return
        val areas = activeAreas()
        val finger = Point(s.finger.x, s.finger.y)
        val centre = Point(s.centre.x, s.centre.y)
        val area = hitTest(areas, finger, centre)
        if (s.hovered != area?.target) s.hovered = area?.target
        val over = if (s.pickUp.isNew) null else stackCandidate(model.layout, s.item, area, centre)
        val overChanged = holdForStack(s, over)
        val drop = resolveDrop(model.layout, s.item, area, centre, held = stackHeld)
        if (drop != s.drop || overChanged) {
            s.drop = drop
            showPreview(model, s, drop)
        }
        flipAtEdges(finger)
        closeFolderWhenLeft(s)
    }

    /**
     * Times the hold that stacks widgets: a placed widget held over the middle of a widget or a stack it can join
     * ([over]) for [STACK_HOLD_MS] joins it on release; leaving the middle starts over. Returns whether [over] changed.
     */
    private fun holdForStack(s: DragSession, over: String?): Boolean {
        if (over == stackOver) return false
        stackOver = over
        stackHeld = null
        stackJob?.cancel()
        stackJob = over?.let { id ->
            scope.launch {
                delay(STACK_HOLD_MS)
                stackHeld = id
                if (session === s && s.phase == DragPhase.DRAGGING) hover(s)
            }
        }
        return true
    }

    private fun showPreview(model: HomeModel, s: DragSession, drop: Drop) {
        dwellJob?.cancel()
        when (drop) {
            is Drop.Merge, is Drop.Join, is Drop.Stack -> {
                clearShifts()
                val id = when (drop) {
                    is Drop.Merge -> drop.targetId
                    is Drop.Join -> drop.folderId
                    else -> (drop as Drop.Stack).targetId
                }
                setHighlight(id, model.layout)
            }
            is Drop.OnPage, is Drop.InDock, is Drop.InFolder -> {
                setHighlight(null, null)
                // Over the middle of a widget it could join, nothing moves aside while the hold decides.
                if (stackOver != null) {
                    clearShifts()
                    return
                }
                dwellJob = scope.launch {
                    delay(DWELL_MS)
                    applyShifts(model, previewDrop(model.layout, s.item, drop, model.geometry, isNew = s.pickUp.isNew))
                    previewed = drop
                }
            }
            else -> {
                setHighlight(null, null)
                clearShifts()
            }
        }
    }

    private fun setHighlight(id: String?, layout: Layout?) {
        if (highlighted == id) return
        highlightGrowth = HIGHLIGHT_GROWTH / (id?.let { layout?.item(it)?.span?.w } ?: 1).coerceAtLeast(1)
        highlighted = id
        scope.launch {
            highlight.snapTo(0f)
            if (id != null) highlight.animateTo(1f, Motion.dragHighlight())
        }
    }

    private fun applyShifts(model: HomeModel, preview: DropPreview) {
        val layout = model.layout
        val wanted = HashMap<String, Pair<Cell, Offset>>()
        for ((id, cell) in preview.cells) {
            val was = layout.item(id) ?: continue
            wanted[id] = was.cell to Offset((cell.x - was.cell.x).toFloat(), (cell.y - was.cell.y).toFloat())
        }
        for ((id, rank) in preview.ranks) {
            val was = layout.item(id) ?: continue
            val folderId = (was.container as? Container.Folder)?.folderId ?: continue
            // The open grid's own columns (the full-screen folder uses the drawer's), else the card's for its size.
            val columns = folderGrids.values.firstOrNull { it.folderId == folderId }?.columns
                ?: folderColumns(model.folders[folderId]?.members?.size ?: continue)
            val from = rankCell(was.rank, columns)
            val to = rankCell(rank, columns)
            wanted[id] = from to Offset((to.x - from.x).toFloat(), (to.y - from.y).toFloat())
        }
        for ((id, shift) in shifts.toMap()) {
            if (id !in wanted) scope.launch { shift.shift.animateTo(Offset.Zero, flightSpec) }
        }
        for ((id, target) in wanted) {
            val existing = shifts[id]
            val shift = if (existing != null && existing.from == target.first) existing else PreviewShift(target.first, Animatable(Offset.Zero, Offset.VectorConverter)).also { shifts[id] = it }
            scope.launch { shift.shift.animateTo(target.second, flightSpec) }
        }
    }

    private fun clearShifts() {
        previewed = null
        for (shift in shifts.values) scope.launch { shift.shift.animateTo(Offset.Zero, flightSpec) }
    }

    /**
     * Holding the finger at a side edge, level with the pager, for [EDGE_HOLD_MS] flips the page, then again every
     * [EDGE_REPEAT_MS]. The side comes from the finger alone (`:core`'s [edgeFlip]), whatever lies under the picture.
     */
    private fun flipAtEdges(finger: Point) {
        val width = rootWidth()
        val side = if (width == null || state.folder != null) 0 else edgeFlip(finger, width, pagerBox(), edgePx)
        if (side == 0) {
            edgeJob?.cancel()
            edgeJob = null
            return
        }
        if (edgeJob?.isActive == true) return
        edgeJob = scope.launch {
            var wait = EDGE_HOLD_MS
            while (true) {
                delay(wait)
                val next = host.currentPage() + side
                if (next in 0 until host.pageCount()) {
                    host.showPage(next)
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
                wait = EDGE_REPEAT_MS
            }
        }
    }

    /** A drag that stays outside the open folder card for [FOLDER_LEAVE_MS] closes the folder and goes on over home. */
    private fun closeFolderWhenLeft(s: DragSession) {
        val card = folderCard?.takeIf { it.isAttached && state.folder != null }
        if (card == null) {
            leaveJob?.cancel()
            leaveJob = null
            return
        }
        val inside = rootBounds(card).contains(s.finger)
        if (inside) {
            leaveJob?.cancel()
            leaveJob = null
        } else if (leaveJob?.isActive != true) {
            leaveJob = scope.launch {
                delay(FOLDER_LEAVE_MS)
                state.closeFolder()
                session?.takeIf { it.phase == DragPhase.DRAGGING }?.let { hover(it) }
            }
        }
    }

    // Release.

    private fun release(s: DragSession) {
        stopHoverJobs()
        // A preview for another spot than the one dropped on (the finger moved on before the dwell): items go back.
        if (previewed != s.drop) clearShifts()
        s.phase = DragPhase.SETTLING
        when (val drop = s.drop) {
            Drop.Nowhere -> springBack(s, reject = true)
            Drop.Uninstall -> {
                s.pickUp.uninstall?.let(host::uninstall)
                springBack(s)
            }
            else -> {
                val place = s.pickUp.place
                if (place != null) handOff(s, drop, place) else scope.launch { write(s, drop) }
            }
        }
    }

    /** Hands [drop] to the pick-up's own [place] (it places the item itself), and fades the picture where it is. */
    private fun handOff(s: DragSession, drop: Drop, place: suspend (Drop, String) -> Unit) {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        val pageId = host.newPageId()
        scope.launch { place(drop, pageId) }
        scope.launch { vanish(s) }
    }

    /**
     * Writes the drop, then shows where it went. The write always completes and a refusal is always reported; only
     * the picture's part is skipped once a new long press has ended this session early.
     */
    private suspend fun write(s: DragSession, drop: Drop) {
        var created: String? = null
        val pageId = host.newPageId()
        val newId: () -> String = {
            (if (drop is Drop.OnNewPage) pageId else UUID.randomUUID().toString()).also { if (created == null) created = it }
        }
        val result = host.edit(undoable = drop == Drop.Remove) { layout, geometry ->
            applyDrop(layout, s.item, drop, geometry, newId, keepPages = host.keepPages(), isNew = s.pickUp.isNew)
        }
        when (result) {
            is EditResult.Saved -> {
                if (session === s) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                if (drop == Drop.Remove) {
                    host.removed(result.before, result.layout)
                    vanish(s)
                    return
                }
                if (session !== s) return
                host.awaitShown(result.layout)
                val landed = when (drop) {
                    is Drop.Merge -> created
                    is Drop.Join -> drop.folderId
                    // Onto the stack it joined: the target itself, or the stack made around it.
                    is Drop.Stack -> drop.targetId.takeIf { result.layout.item(it)?.kind == ItemKind.STACK } ?: created
                    else -> s.item.id
                }
                // The tile is laid out at its new place within a frame of the model showing it.
                delay(FRAME_MS)
                val target = if (drop is Drop.Join) joinedBounds(s, drop.folderId) else landed?.let(::iconBounds)
                if (target != null) fly(s, target) else vanish(s)
            }
            is EditResult.Refused -> {
                host.say(R.string.home_save_failed)
                springBack(s, reject = true)
            }
            is EditResult.Unchanged, is EditResult.NotPossible -> springBack(s, reject = result is EditResult.NotPossible)
        }
    }

    /**
     * Where an icon that joined folder [folderId] flies: onto its own icon when the folder shows it (a large folder's
     * grid), else onto the folder's icon; but never grown onto a large folder's whole card, many times its size (it
     * fades where it is instead).
     */
    private fun joinedBounds(s: DragSession, folderId: String): Rect? =
        iconBounds(s.item.id) ?: iconBounds(folderId)?.takeIf { it.width <= s.size.width * MAX_LANDING_GROWTH }

    private fun stopHoverJobs() {
        dwellJob?.cancel()
        edgeJob?.cancel()
        leaveJob?.cancel()
        stackJob?.cancel()
        stackOver = null
        stackHeld = null
    }

    /**
     * Sends [s]'s picture back to where it came from (or fades it, for a new item whose source is gone), then ends it.
     * Does nothing once [s] is no longer the session (a new long press ended it early).
     */
    private fun springBack(s: DragSession, reject: Boolean = false) {
        if (session !== s) return
        // Nothing was written: whatever moved aside goes back while the picture does.
        clearShifts()
        setHighlight(null, null)
        stopHoverJobs()
        s.phase = DragPhase.SETTLING
        if (reject) haptics.performHapticFeedback(HapticFeedbackType.Reject)
        scope.launch {
            val origin = s.pickUp.icon.takeIf { it.isAttached && !s.pickUp.isNew }?.let(::rootBounds)
            if (origin != null) fly(s, origin) else vanish(s)
        }
    }

    /**
     * Flies [s]'s picture onto [to], the tile's bounds as drawn (root pixels), and ends it. The picture scales to the
     * tile's drawn size, not back to 1: while the drag's shrink (or edit mode's zoom) is on, the pages, and so the
     * tile, are smaller than the picture, so landing at full size would pop as it ends. It is scaled about its centre,
     * so it flies centre to centre.
     */
    private suspend fun fly(s: DragSession, to: Rect) {
        if (session !== s) return
        val scale = if (s.size.width > 0f) to.width / s.size.width else 1f
        val topLeft = to.center - Offset(s.size.width / 2f, s.size.height / 2f)
        val flight = Animatable(s.topLeft, Offset.VectorConverter)
        s.flight = flight
        scope.launch { s.lift.animateTo(scale, liftSpec) }
        flight.animateTo(topLeft, flightSpec)
        end(s)
    }

    private suspend fun vanish(s: DragSession) {
        if (session !== s) return
        s.flight = Animatable(s.topLeft, Offset.VectorConverter)
        scope.launch { s.lift.animateTo(VANISH_SCALE, liftSpec) }
        s.fade.animateTo(0f, Motion.dragVanish())
        end(s)
    }

    /**
     * Ends [s], if it is still the session: its picture goes, its tile shows again, and the preview's shifts and
     * highlight are dropped. Called when the settle flight lands, and at once when a new long press comes first.
     */
    private fun end(s: DragSession) {
        if (session !== s) return
        session = null
        setHighlight(null, null)
        // The tiles stand at their new cells now (or never moved): their shifts no longer apply.
        shifts.clear()
        previewed = null
    }

    // Geometry.

    private fun rootBounds(coordinates: LayoutCoordinates): Rect =
        coordinates.findRootCoordinates().localBoundingBoxOf(coordinates, clipBounds = false)

    private fun rootWidth(): Float? =
        targets.values.firstOrNull { it.second.isAttached }?.second?.findRootCoordinates()?.size?.width?.toFloat()

    private fun Rect.toBox() = Box(left, top, right, bottom)

    private fun rankCell(rank: Int, columns: Int) = Cell(rank % columns, rank / columns)

    companion object {
        /** How far the finger moves from the long-press point before the menu gives way to a drag. */
        val DRAG_SLOP = 12.dp

        /** The side strips where holding flips the page. */
        val EDGE = 24.dp

        const val EDGE_HOLD_MS = 600L
        const val EDGE_REPEAT_MS = 750L
        const val DWELL_MS = 150L

        /** How long a widget is held over the middle of another widget, or a stack, before a drop there stacks it. */
        const val STACK_HOLD_MS = 450L
        const val FOLDER_LEAVE_MS = 300L
        const val LIFTED_SCALE = 1.12f
        private const val VANISH_SCALE = 0.6f
        private const val HIGHLIGHT_GROWTH = 0.18f
        private const val FRAME_MS = 32L
        private const val MAX_LANDING_GROWTH = 1.5f
    }
}
