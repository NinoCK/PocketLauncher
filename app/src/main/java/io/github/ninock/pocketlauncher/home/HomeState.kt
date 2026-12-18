package io.github.ninock.pocketlauncher.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.core.home.LayerStack
import io.github.ninock.pocketlauncher.core.home.LayoutMode
import io.github.ninock.pocketlauncher.core.home.folderPullCloses
import io.github.ninock.pocketlauncher.core.home.homeAllows
import io.github.ninock.pocketlauncher.core.home.lockCloses
import io.github.ninock.pocketlauncher.core.onboarding.OnboardingStep
import io.github.ninock.pocketlauncher.core.panel.PanelDragTarget
import io.github.ninock.pocketlauncher.core.panel.overlayScroll
import io.github.ninock.pocketlauncher.core.panel.panelDragTarget
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import io.github.ninock.pocketlauncher.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/** A request to show home page [index]; see [HomeState.pageRequests]. */
data class PageRequest(val index: Int, val animate: Boolean)

/**
 * A folder open in place: [folderId], growing out of its icon (or, for a large folder, its card) at [iconBounds] (root
 * pixels); [fullScreen] for a large folder, which opens over the whole screen instead of as the small card.
 */
data class OpenFolder(val folderId: String, val iconBounds: Rect, val fullScreen: Boolean = false)

/**
 * What the widget picker adds to: home (the page in view), a card of the left panel (Milestone F), or a widget stack
 * on home (L7).
 */
sealed interface PickerTarget {
    data object Home : PickerTarget

    /** A widget card at [position] of the panel (the end when null). */
    data class PanelCard(val position: Int? = null) : PickerTarget

    /** The widget stack [itemId], or a new stack with the widget [itemId] (Add to stack): only widgets that fit it. */
    data class Stack(val itemId: String) : PickerTarget
}

/** The widget item [itemId] (on page [pageId]) showing its resize handles. */
data class WidgetResize(val itemId: String, val pageId: String)

/**
 * The one holder of home-screen UI state: which layers are open (drawer, the left panel, menu, folder, edit mode, the
 * widget picker, a widget's resize frame and the built-in search), how far the drawer, the panel, the picker and
 * search are in, and requests to change the home page. Every drag, settle, open, close or HOME cancels the running drawer animation first, so the
 * last request always wins. The current page itself lives in the pager, so paging never recomposes this holder's
 * readers.
 */
@Stable
class HomeState(
    private val scope: CoroutineScope,
    private val settleSpec: AnimationSpec<Float> = spring(),
    private val editEnterSpec: AnimationSpec<Float> = settleSpec,
    private val editExitSpec: AnimationSpec<Float> = settleSpec,
    private val folderOpenSpec: AnimationSpec<Float> = settleSpec,
    private val folderCloseSpec: AnimationSpec<Float> = settleSpec,
) {
    var layers: LayerStack by mutableStateOf(LayerStack())
        private set

    private val progress = Animatable(0f).apply { updateBounds(0f, 1f) }

    /** 0 = closed, 1 = open. */
    val drawerProgress: Float get() = progress.value

    private var job: Job? = null

    // Latest value known synchronously. The Animatable itself only catches up once its coroutine has run.
    private var known = 0f

    /** Bumped by Back and HOME. A gesture started before the bump is stale and can no longer move the drawer. */
    var generation: Int = 0
        private set

    /** The token a drag passes to [dragDrawerBy] and [settleDrawer]. A new drag has no panel swipe owner yet. */
    fun beginDrag(): Int {
        panelSwipeOwner = null
        return generation
    }

    /** False once Back or HOME came after [gesture] began: whatever it was about to do is stale. */
    fun isCurrent(gesture: Int): Boolean = gesture == generation

    fun dragDrawerBy(deltaFraction: Float, gesture: Int = generation) {
        if (gesture != generation) return
        drawerSettledOpen = false
        val next = (known + deltaFraction).coerceIn(0f, 1f)
        if (next > 0f) openLayer() else closeLayer()
        known = next
        start { progress.snapTo(next) }
    }

    /** Ends a drag: opens if past halfway or flung up, closes if flung down. Velocity is in screen fractions per second, up positive. */
    fun settleDrawer(velocityFractionPerSec: Float, gesture: Int = generation) {
        if (gesture != generation) return
        val open = when {
            velocityFractionPerSec > FLING -> true
            velocityFractionPerSec < -FLING -> false
            else -> known > 0.5f
        }
        animateTo(if (open) 1f else 0f, velocityFractionPerSec)
    }

    fun openDrawer() = animateTo(1f, 0f)

    /**
     * True once the drawer has settled fully open (its opening finished, with no drag since), false from the moment it
     * starts to move away: a close, a drag, a drag of an app to home. Snapshot state; the drawer's keyboard follows it.
     */
    var drawerSettledOpen: Boolean by mutableStateOf(false)
        private set

    /**
     * The drawer's search field (spec §5.2). Its text filters the drawer; it is emptied when the drawer closes, and Back
     * empties it before it closes the drawer.
     */
    val drawerField = TextFieldState()

    /**
     * L11: the drawer folder open now, in place over the drawer's grid (its id, and its tile's bounds to grow from); null
     * when none is. Back closes it first, and it closes with the drawer.
     */
    var drawerFolder: OpenFolder? by mutableStateOf(null)
        private set

    fun openDrawerFolder(open: OpenFolder) {
        drawerFolder = open
    }

    fun closeDrawerFolder() {
        drawerFolder = null
    }

    fun closeDrawer(animate: Boolean = true) {
        if (animate) {
            animateTo(0f, 0f)
        } else {
            snapClosed()
        }
    }

    /** The page HOME returns to; the workspace keeps it current (clamped to the pages that exist). */
    var defaultPage: Int = 0

    private val _pageRequests = MutableSharedFlow<PageRequest>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Page changes asked for by HOME and [goToPage]; the pager collects them. */
    val pageRequests: SharedFlow<PageRequest> = _pageRequests.asSharedFlow()

    /** Asks the pager to show page [index], scrolling there when [animate], jumping otherwise. */
    fun goToPage(index: Int, animate: Boolean) {
        _pageRequests.tryEmit(PageRequest(index, animate))
    }

    /** The in-tree menu showing now (an item's long-press menu, or its rename field); null when none is. */
    var menu: MenuRequest? by mutableStateOf(null)
        private set

    /** Shows [request] as the MENU layer, replacing any menu already up. */
    fun openMenu(request: MenuRequest) {
        menu = request
        layers = layers.push(Layer.MENU)
    }

    /** Closes the menu, if [request] (or any, when null) is the one showing. */
    fun closeMenu(request: MenuRequest? = null) {
        if (request != null && menu !== request) return
        menu = null
        if (Layer.MENU in layers.layers) layers = layers.close(Layer.MENU)
    }

    private val folderAnim = FolderProgress()

    /**
     * The folder open now (or opening), in place over home; null when none is, and from the moment one starts to
     * close, so drops and taps treat it as gone at once. [Layer.FOLDER] itself stays in the stack until it has closed
     * ([folderProgress] back at 0), like every layer.
     */
    val folder: OpenFolder? get() = folderAnim.open

    /** The folder drawn now: the open one, or the one closing, until it has gone. */
    val folderShown: OpenFolder? get() = folderAnim.shown

    /**
     * How far the folder is open: 0 = in its icon (or a large folder's card), 1 = open. Read it while drawing, never in
     * composition.
     */
    val folderProgress: Float get() = folderAnim.progress

    /** Opens [open], growing out of its icon or card (or turns a close around, from where it is). */
    fun openFolder(open: OpenFolder) = folderAnim.open(open)

    /** Closes the open folder back into its icon or card. */
    fun closeFolder() = folderAnim.close(0f)

    /**
     * The full-screen folder follows a pull down from the top of its grid: [deltaFraction] of its progress, negative
     * closing. A [gesture] (from [beginDrag]) that began before the last Back or HOME can no longer move it.
     */
    fun dragFolderBy(deltaFraction: Float, gesture: Int = generation) {
        if (gesture == generation) folderAnim.dragBy(deltaFraction)
    }

    /**
     * Ends a pull: the folder closes when flung down or pulled far enough (`:core` folderPullCloses), else it springs
     * back open. Velocity in progress per second, opening positive.
     */
    fun settleFolder(velocityFractionPerSec: Float, gesture: Int = generation) {
        if (gesture == generation) folderAnim.settle(velocityFractionPerSec)
    }

    private val edit = EditProgress()

    /**
     * Edit mode: pages shrink, with the add-page slot and the Widgets, Wallpaper and Home settings bar. True while it
     * comes in or is in, false from the moment it starts to leave; [Layer.EDIT] itself stays in the stack until it has
     * gone ([editProgress] back at 0), like every layer.
     */
    val editMode: Boolean get() = Layer.EDIT in layers.layers && edit.target > 0f

    /**
     * How far edit mode is in: 0 = home, 1 = edit mode (a hair past 1 as its spring settles). This one value drives
     * the whole transition; read it while drawing, never in composition.
     */
    val editProgress: Float get() = edit.progress

    /** Where the long press that entered edit mode was, in the workspace's own pixels; null when none was. */
    val editPressedAt: Offset? get() = edit.pressedAt

    /**
     * Enters edit mode, growing out of [at] (where the long press was), or turns a leave around from where it is.
     * While home is [locked] it doesn't: the "Home screen is locked" message shows instead ([onLocked]).
     */
    fun enterEditMode(at: Offset? = null) {
        if (!allows(HomeAction.EDIT_MODE)) {
            onLocked?.invoke()
            return
        }
        edit.enter(at)
    }

    /** Leaves edit mode, the way it came but a little faster, from wherever it is. */
    fun exitEditMode() {
        if (editMode) edit.leave()
    }

    /** The widget picker's target; it is open while [Layer.WIDGET_PICKER] is in [layers]. */
    var pickerTarget: PickerTarget by mutableStateOf(PickerTarget.Home)
        private set

    private val picker = SheetProgress(Layer.WIDGET_PICKER)

    /** How far the widget picker sheet is up: 0 = closed, 1 = open. Read it while drawing. */
    val pickerProgress: Float get() = picker.progress

    /**
     * Opens the widget picker, sliding up, to add to [target]. A menu, a folder or a widget's resize frame closes
     * first: the resize frame draws above the picker, and an accessibility action can open the picker while it shows.
     */
    fun openWidgetPicker(target: PickerTarget = PickerTarget.Home) {
        if (!allows(HomeAction.ADD_WIDGET)) {
            onLocked?.invoke()
            return
        }
        closeForSearch()
        pickerTarget = target
        picker.animateTo(1f, 0f)
    }

    fun closeWidgetPicker(animate: Boolean = true) {
        if (animate) picker.animateTo(0f, 0f) else picker.snapClosed()
    }

    /** The picker's sheet follows a drag on its handle; see [beginDrag] for [gesture]. */
    fun dragPickerBy(deltaFraction: Float, gesture: Int = generation) {
        if (gesture == generation) picker.dragBy(deltaFraction)
    }

    fun settlePicker(velocityFractionPerSec: Float, gesture: Int = generation) {
        if (gesture == generation) picker.settle(velocityFractionPerSec)
    }

    /** The widget showing its resize handles, if any; [Layer.WIDGET_RESIZE] is in [layers] exactly while it is set. */
    var resize: WidgetResize? by mutableStateOf(null)
        private set

    /** Shows [request]'s resize handles; never while home is locked. */
    fun startResize(request: WidgetResize) {
        if (!allows(HomeAction.WIDGET_RESIZE)) return
        resize = request
        layers = layers.push(Layer.WIDGET_RESIZE)
    }

    fun stopResize() {
        resize = null
        if (Layer.WIDGET_RESIZE in layers.layers) layers = layers.close(Layer.WIDGET_RESIZE)
    }

    /**
     * The panel's widget card in its menu's Resize (I4: its height handle stands out, the card outlined) until a resize
     * is let go, another card is long-pressed or the tab goes; null otherwise. It is drawn inside the panel's own layer,
     * so it is not a layer of its own. Kept here with the rest of what the lock closes.
     */
    var panelResize: String? by mutableStateOf(null)
        private set

    /** Card [cardId]'s height handle stands out; never while home is locked. */
    fun startPanelResize(cardId: String) {
        if (allows(HomeAction.PANEL_RESIZE)) panelResize = cardId
    }

    fun stopPanelResize() {
        panelResize = null
    }

    /**
     * True while the panel's Cards tab is in its edit mode (a long press on a card, or its Edit button): every card
     * shows its handles, Remove and options, and its content takes no touches. Back leaves it before closing the panel;
     * the panel closing, the tab going and turning the lock on end it too.
     */
    var panelEditing: Boolean by mutableStateOf(false)
        private set

    /** The panel's edit mode comes in; never while home is locked. */
    fun startPanelEdit(): Boolean {
        if (allows(HomeAction.PANEL_REORDER)) panelEditing = true
        return panelEditing
    }

    fun stopPanelEdit() {
        panelEditing = false
        panelResize = null
    }

    private val panel = SheetProgress(Layer.PANEL)

    /**
     * How far the left panel is in (spec §5.4): 0 = closed, 1 = open. It is a layer with its own progress, never a page
     * of the pager; [Layer.PANEL] is in [layers] exactly while this is above 0. Read it while drawing.
     */
    val panelProgress: Float get() = panel.progress

    /** True while the panel is in the stack: shown, or sliding in or out. Snapshot state. */
    val panelShown: Boolean get() = Layer.PANEL in layers.layers

    /**
     * L19: a left panel another app draws (Google's Discover), set by home's activity while it can be used. While it
     * is set, the panel's swipe, [openPanel] and HOME go to it, and our panel stays closed; our panel, once open,
     * still closes by its own swipe.
     */
    var externalPanel: ExternalPanel? by mutableStateOf(null)

    /** How far the running swipe has taken [externalPanel], as a fraction of the width (0–1); null when none runs. */
    private var externalTravel: Float? = null

    /** The external panel the running swipe sent `startScroll` to: its `endScroll` reaches it even if it went since. */
    private var externalScrolling: ExternalPanel? = null

    /**
     * Who the running panel swipe ([dragPanelBy]) belongs to, from its first movement on (null until then; [beginDrag]
     * and [settlePanel] clear it). A swipe that closes our open panel stays ours past closed, never reaching on into the
     * external one; one the external panel took and then lost is dropped for the rest of the gesture.
     */
    private var panelSwipeOwner: PanelDragTarget? = null

    /**
     * L20: a left panel another app draws (Google's Discover) after our panel's last page, set by home's activity
     * while it can be used: a swipe right on that page slides it in ([dragPanelEndBy]), over our panel. HOME and Back
     * end its swipe and close it as they do [externalPanel]'s.
     */
    var panelEndExternal: ExternalPanel? by mutableStateOf(null)

    /** How far the running swipe has taken [panelEndExternal] (0–1); null when none runs. */
    private var panelEndTravel: Float? = null

    /** The panel the running end swipe sent `startScroll` to: its `endScroll` reaches it even if it went since. */
    private var panelEndScrolling: ExternalPanel? = null

    /** How far a left panel, ours or [externalPanel], covers home: home's content fades and moves by it. */
    val homePanelProgress: Float get() = maxOf(panel.progress, externalPanel?.progress ?: 0f)

    /** Opens the panel, sliding in from the left; a menu, a folder or a widget's resize frame closes first. */
    fun openPanel() {
        closeForSearch()
        val external = externalPanel
        if (external != null) external.open() else panel.animateTo(1f, 0f)
    }

    /**
     * HOME, a return to home or Back ends a swipe the external panel was following, and closes it if it shows.
     * Returns whether there was anything of it to end.
     */
    private fun endExternalPanel(): Boolean {
        val external = externalPanel
        val swiping = externalTravel != null
        externalTravel = null
        if (swiping) (externalScrolling ?: external)?.endScroll()
        externalScrolling = null
        val shown = external != null && external.progress > 0f
        if (shown) external.close()
        val end = panelEndExternal
        val endSwiping = panelEndTravel != null
        panelEndTravel = null
        if (endSwiping) (panelEndScrolling ?: end)?.endScroll()
        panelEndScrolling = null
        val endShown = end != null && end.progress > 0f
        if (endShown) end.close()
        return swiping || shown || endSwiping || endShown
    }

    /**
     * L20: a swipe right on our panel's last page moves [panelEndExternal] in by [deltaFraction] of the width (right
     * positive). False when there is none to move (or the [gesture] began before the last Back or HOME); a swipe
     * whose panel went meanwhile is ended.
     */
    fun dragPanelEndBy(deltaFraction: Float, gesture: Int = generation): Boolean {
        if (gesture != generation) return false
        val end = panelEndExternal
        val travel = panelEndTravel
        if (end == null) {
            // It went mid-swipe: the one that was scrolling still hears the swipe end.
            if (travel != null) panelEndScrolling?.endScroll()
            panelEndScrolling = null
            panelEndTravel = null
            return false
        }
        if (travel == null) {
            end.startScroll()
            panelEndScrolling = end
        }
        val next = overlayScroll((travel ?: 0f) + deltaFraction)
        panelEndTravel = next
        end.scroll(next)
        return true
    }

    /** Ends a swipe of [panelEndExternal]: it settles open or closed by itself. */
    fun settlePanelEnd(gesture: Int = generation) {
        if (gesture != generation || panelEndTravel == null) return
        panelEndTravel = null
        (panelEndScrolling ?: panelEndExternal)?.endScroll()
        panelEndScrolling = null
    }

    fun closePanel(animate: Boolean = true) {
        if (animate) panel.animateTo(0f, 0f) else panel.snapClosed()
    }

    /**
     * The panel follows a swipe: [deltaFraction] of the window's width, right positive. A [gesture] (from [beginDrag])
     * that began before the last Back or HOME can no longer move it.
     */
    fun dragPanelBy(deltaFraction: Float, gesture: Int = generation) {
        if (gesture != generation) return
        val external = externalPanel
        val travel = externalTravel
        val target = when (val owner = panelSwipeOwner) {
            null -> panelDragTarget(external != null, travel != null, panel.progress).also { panelSwipeOwner = it }
            PanelDragTarget.EXTERNAL -> if (external != null) owner else PanelDragTarget.DROP.also { panelSwipeOwner = it }
            else -> owner
        }
        when (target) {
            PanelDragTarget.OURS -> panel.dragBy(deltaFraction)
            PanelDragTarget.DROP -> if (travel != null) {
                // The external panel went mid-swipe: the one that was scrolling still hears the swipe end.
                externalScrolling?.endScroll()
                externalScrolling = null
                externalTravel = null
            }
            PanelDragTarget.EXTERNAL -> {
                if (external == null) return
                if (travel == null) {
                    external.startScroll()
                    externalScrolling = external
                }
                val next = overlayScroll((travel ?: 0f) + deltaFraction)
                externalTravel = next
                external.scroll(next)
            }
        }
    }

    /** Ends a panel swipe: open if past halfway or flung right, closed if flung left. Velocity in widths per second. */
    fun settlePanel(velocityFractionPerSec: Float, gesture: Int = generation) {
        if (gesture != generation) return
        panelSwipeOwner = null
        if (externalTravel != null) {
            // The external panel settles open or closed by itself.
            externalTravel = null
            (externalScrolling ?: externalPanel)?.endScroll()
            externalScrolling = null
            return
        }
        panel.settle(velocityFractionPerSec)
    }

    private val onboarding = SheetProgress(Layer.ONBOARDING)

    /** How far the first-run flow is in: 0 = gone, 1 = shown. Read it while drawing. */
    val onboardingProgress: Float get() = onboarding.progress

    /** The first-run flow's step showing now. */
    var onboardingStep: OnboardingStep by mutableStateOf(OnboardingStep.WELCOME)
        private set

    /**
     * Told of every step the flow moves to in this window (Next, Back, opening, [onboardingGoTo]), so it can be kept
     * in the one stored place the setup screen reads too.
     */
    var onOnboardingStep: ((OnboardingStep) -> Unit)? = null

    /**
     * True once the flow was finished or skipped in this window, so it never shows again while its stored flag is
     * still being written.
     */
    var onboardingDismissed: Boolean by mutableStateOf(false)
        private set

    /**
     * Shows the first-run flow (spec §5.1) at once, over everything, at step [from] (its first, or the stored one it
     * had reached, in this window or the setup screen): it is in the stack before the splash screen goes, so home never
     * flashes first.
     */
    fun showOnboarding(from: OnboardingStep = OnboardingStep.WELCOME) {
        if (onboardingDismissed || Layer.ONBOARDING in layers.layers) return
        onboardingStep = from
        onOnboardingStep?.invoke(from)
        onboarding.snapOpen()
    }

    /** The next step of the flow; nothing after the last (finishing is [dismissOnboarding]). */
    fun onboardingNext() {
        onboardingStep.next?.let(::onboardingGoTo)
    }

    /**
     * Shows step [step] of the flow while it is up: the one the setup screen moved to, or the next one by itself once
     * the home role is granted on the home-app step.
     */
    fun onboardingGoTo(step: OnboardingStep) {
        if (step == onboardingStep || Layer.ONBOARDING !in layers.layers || onboardingDismissed) return
        onboardingStep = step
        onOnboardingStep?.invoke(step)
    }

    /** Back in the flow: the step before, or nothing on the first (Skip leaves it). */
    private fun onboardingBack() {
        onboardingStep.previous?.let(::onboardingGoTo)
    }

    /** The flow was finished or skipped: it fades away, and doesn't come back in this window. */
    fun dismissOnboarding() {
        onboardingDismissed = true
        onboarding.animateTo(0f, 0f)
    }

    private val search = SheetProgress(Layer.SEARCH)

    /** How far the built-in search layer is in: 0 = closed, 1 = open. Read it while drawing. */
    val searchProgress: Float get() = search.progress

    /** The built-in search's field. Its text is the query; it is emptied whenever search opens afresh or closes. */
    val searchField = TextFieldState()

    /**
     * Opens the built-in search layer (spec §5.3) over whatever is open, closing a menu, a folder or a widget's resize
     * frame first. [text] prefills a fresh search; while search is already open (keys typed before its field took
     * focus) it is added to the query instead. Reopened while it is closing, it starts afresh. A [gesture] that began
     * before the last Back or HOME can't open it.
     */
    fun openSearch(text: String? = null, gesture: Int = generation) {
        if (gesture != generation) return
        closeForSearch()
        // Open, or on its way in: add to it. Closed, or on its way out: a fresh search.
        if (searchOpen) {
            if (!text.isNullOrEmpty()) {
                searchField.edit {
                    append(text)
                    placeCursorAtEnd()
                }
            }
        } else {
            searchField.setTextAndPlaceCursorAtEnd(text.orEmpty())
        }
        search.animateTo(1f, 0f)
    }

    /**
     * Closes what search opens over without keeping (an item's menu, a folder, a widget's resize frame): before the
     * built-in search, and before PocketSearch's overlay covers home.
     */
    fun closeForSearch() {
        if (menu != null) closeMenu()
        if (folder != null) closeFolder()
        if (resize != null) stopResize()
    }

    /** Closes the built-in search layer and empties its field once it is gone. */
    fun closeSearch(animate: Boolean = true) {
        if (animate) search.animateTo(0f, 0f) { searchField.clearText() } else snapSearchClosed()
    }

    /** True while the built-in search is open, or opening (not while it is closing). */
    val searchOpen: Boolean get() = Layer.SEARCH in layers.layers && search.target > 0f

    private fun snapSearchClosed() {
        search.snapClosed()
        searchField.clearText()
    }

    /**
     * Home's window was stopped (an app opened over it, say): the built-in search, a passing overlay, is put away, so
     * coming back with Back finds home, not an old query.
     */
    fun onStopped() {
        if (Layer.SEARCH in layers.layers) snapSearchClosed()
    }

    // I4: the home screen lock, in one place.

    private var lockedNow by mutableStateOf(false)

    /**
     * Settings › Home › Lock home screen, as home sees it now (the home controller follows the setting, [setLock]).
     * Snapshot state, so what hides with it (the panel's Add card, a card's height handle) follows it.
     */
    val locked: Boolean get() = lockedNow

    /**
     * True once the lock's stored value has reached home ([setLock]). It is read a moment after a cold start, and home
     * holds its model back until then, so a long press in the first moments can't open edit mode on a locked home.
     */
    var lockKnown: Boolean by mutableStateOf(false)
        private set

    /**
     * The lock's setting as stored now. Turning it on closes at once whatever is open only to change the layout
     * (`:core`'s [lockCloses]): edit mode (opened before the lock, from edit mode's Settings, say), a drag, a widget's
     * resize frame, the widget picker and a panel card's Resize. Edit mode's leaving then removes the pages left empty,
     * as it always does.
     */
    fun setLock(on: Boolean) {
        lockKnown = true
        lockedNow = on
        for (mode in lockCloses(openLayoutModes(), on)) {
            when (mode) {
                LayoutMode.EDIT_MODE -> exitEditMode()
                LayoutMode.DRAG -> interrupt?.invoke()
                LayoutMode.WIDGET_RESIZE -> stopResize()
                LayoutMode.WIDGET_PICKER -> closeWidgetPicker()
                LayoutMode.PANEL_RESIZE -> stopPanelResize()
                LayoutMode.PANEL_EDIT -> stopPanelEdit()
            }
        }
    }

    private fun openLayoutModes(): Set<LayoutMode> = buildSet {
        if (editMode) add(LayoutMode.EDIT_MODE)
        if (dragging?.invoke() == true) add(LayoutMode.DRAG)
        if (resize != null) add(LayoutMode.WIDGET_RESIZE)
        if (Layer.WIDGET_PICKER in layers.layers) add(LayoutMode.WIDGET_PICKER)
        if (panelResize != null) add(LayoutMode.PANEL_RESIZE)
        if (panelEditing) add(LayoutMode.PANEL_EDIT)
    }

    /** True while a drag is armed or under way (set by the drag controller), so the lock can end it. */
    var dragging: (() -> Boolean)? = null

    /**
     * The lock's gate (`:core`'s [homeAllows]): everything that would change the layout from home, the dock, folders,
     * the drawer or the panel's cards asks here first, and only goes ahead when it is allowed.
     */
    fun allows(action: HomeAction): Boolean = homeAllows(action, locked)

    /** Shows the "Home screen is locked" message (set by the home controller); run when a gated action is refused. */
    var onLocked: (() -> Unit)? = null

    /**
     * Asked first by Back and HOME: the drag controller cancels a drag in progress here (the item springs back) and
     * returns true for Back, which then does nothing else.
     */
    var interrupt: (() -> Boolean)? = null

    fun onBack() {
        generation++
        if (interrupt?.invoke() == true) return
        // L19: Google's panel, swiping in or showing, goes first.
        if (endExternalPanel()) return
        if (layers.top == Layer.DRAWER && drawerFolder != null) {
            closeDrawerFolder()
            return
        }
        // Typed in the drawer's field: Back empties it first, and closes the drawer the next time.
        if (layers.top == Layer.DRAWER && drawerField.text.isNotEmpty()) {
            drawerField.clearText()
            return
        }
        closeTop()
    }

    fun onHome(event: HomeEvent) {
        generation++
        interrupt?.invoke()
        endExternalPanel()
        when (event) {
            // Close the top layer; with none open, go to the default page (spec §5.5). The first-run flow stays.
            HomeEvent.PRESSED_ON_HOME -> when (layers.top) {
                null -> goToPage(defaultPage, animate = true)
                Layer.ONBOARDING -> Unit
                else -> closeTop()
            }
            // Coming back from an app (or a system screen the flow opened): home quietly, on the default page; the
            // first-run flow, if it shows, stays where it was.
            HomeEvent.RETURNED_TO_HOME -> {
                menu = null
                folderAnim.snapClosed()
                resize = null
                layers = if (Layer.ONBOARDING in layers.layers) LayerStack(listOf(Layer.ONBOARDING)) else LayerStack()
                edit.snapClosed()
                snapClosed()
                panel.snapClosed()
                stopPanelEdit()
                picker.snapClosed()
                snapSearchClosed()
                goToPage(defaultPage, animate = false)
            }
        }
    }

    private fun closeTop() {
        when (layers.top) {
            Layer.DRAWER -> closeDrawer()
            // Back leaves the panel's edit mode first, and closes the panel the next time.
            Layer.PANEL -> if (panelEditing) stopPanelEdit() else closePanel()
            Layer.MENU -> closeMenu()
            Layer.FOLDER -> closeFolder()
            Layer.WIDGET_PICKER -> closeWidgetPicker()
            Layer.WIDGET_RESIZE -> stopResize()
            Layer.SEARCH -> closeSearch()
            // Back leaves edit mode; while it is already leaving, there is nothing more to do.
            Layer.EDIT -> exitEditMode()
            // Back goes a step back in the flow; it never leaves it (Skip does).
            Layer.ONBOARDING -> onboardingBack()
            null -> Unit
        }
    }

    // DRAWER is in layers exactly while progress > 0: pushed as it leaves 0, removed once it reaches 0.
    private fun snapClosed() {
        closeLayer()
        known = 0f
        drawerSettledOpen = false
        start { progress.snapTo(0f) }
    }

    private fun animateTo(target: Float, velocity: Float) {
        if (target > 0f) openLayer()
        val from = known
        known = target
        // Asked to open while already open (say, by accessibility): it stays settled, so its keyboard doesn't blink.
        if (target < 1f || from < 1f) drawerSettledOpen = false
        start {
            progress.snapTo(from)
            progress.animateTo(target, settleSpec, velocity) { known = value }
            known = target
            if (target == 0f) closeLayer()
            if (target == 1f) drawerSettledOpen = true
        }
    }

    private fun openLayer() {
        if (Layer.DRAWER !in layers.layers) layers = layers.push(Layer.DRAWER)
    }

    private fun closeLayer() {
        drawerFolder = null
        if (Layer.DRAWER in layers.layers) layers = layers.close(Layer.DRAWER)
    }

    private fun start(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) { block() }
    }

    /**
     * A sheet that slides up as its own [layer], with the drawer's contract: the layer is in [layers] exactly while
     * its progress is above 0 (pushed as it leaves 0, removed once it is back at 0), and every drag, settle, open or
     * close cancels the running animation first, so the last request wins.
     */
    private inner class SheetProgress(private val layer: Layer) {
        private val anim = Animatable(0f).apply { updateBounds(0f, 1f) }
        private var known = 0f
        private var sheetJob: Job? = null

        val progress: Float get() = anim.value

        /** Where the sheet is heading (or is): above 0 while opening or open, 0 while closing or closed. Snapshot state. */
        var target by mutableFloatStateOf(0f)
            private set

        fun dragBy(delta: Float) {
            val next = (known + delta).coerceIn(0f, 1f)
            if (next > 0f) open() else close()
            known = next
            target = next
            run { anim.snapTo(next) }
        }

        fun settle(velocity: Float) {
            val open = when {
                velocity > FLING -> true
                velocity < -FLING -> false
                else -> known > 0.5f
            }
            animateTo(if (open) 1f else 0f, velocity)
        }

        /** Animates to [target]; [onClosed] runs once a close has finished (not if a later request cut it short). */
        fun animateTo(target: Float, velocity: Float, onClosed: () -> Unit = {}) {
            if (target > 0f) open()
            val from = known
            known = target
            this.target = target
            run {
                anim.snapTo(from)
                anim.animateTo(target, settleSpec, velocity) { known = value }
                known = target
                if (target == 0f) {
                    close()
                    onClosed()
                }
            }
        }

        fun snapClosed() {
            close()
            known = 0f
            target = 0f
            run { anim.snapTo(0f) }
        }

        fun snapOpen() {
            open()
            known = 1f
            target = 1f
            run { anim.snapTo(1f) }
        }

        private fun open() {
            if (layer !in layers.layers) layers = layers.push(layer)
        }

        private fun close() {
            if (layer in layers.layers) layers = layers.close(layer)
        }

        private fun run(block: suspend () -> Unit) {
            sheetJob?.cancel()
            sheetJob = scope.launch(start = CoroutineStart.UNDISPATCHED) { block() }
        }
    }

    /**
     * The open folder's progress, with the layer contract: [Layer.FOLDER] is pushed as a folder opens and removed once
     * its close has run out (or a pull took it to 0). [open] turns null the moment a close starts, [shown] once it has
     * gone. Every open, close, pull or settle cancels the running animation first, so the last request wins; it runs in
     * the composition's scope, under the window's animator duration scale.
     */
    private inner class FolderProgress {
        private val anim = Animatable(0f).apply { updateBounds(0f, 1f) }
        private var known = 0f
        private var folderJob: Job? = null

        var open: OpenFolder? by mutableStateOf(null)
            private set

        var shown: OpenFolder? by mutableStateOf(null)
            private set

        val progress: Float get() = anim.value

        fun open(folder: OpenFolder) {
            open = folder
            shown = folder
            layers = layers.push(Layer.FOLDER)
            animateTo(1f, 0f, folderOpenSpec)
        }

        fun close(velocity: Float) {
            if (open == null) return
            open = null
            animateTo(0f, velocity, folderCloseSpec)
        }

        fun dragBy(delta: Float) {
            if (open == null) return
            val next = (known + delta).coerceIn(0f, 1f)
            known = next
            if (next == 0f) {
                // Pulled all the way back into its card: closed.
                snapClosed()
                return
            }
            run { anim.snapTo(next) }
        }

        fun settle(velocity: Float) {
            if (open == null) return
            if (folderPullCloses(known, velocity)) close(velocity) else animateTo(1f, velocity, folderOpenSpec)
        }

        fun snapClosed() {
            open = null
            shown = null
            known = 0f
            run { anim.snapTo(0f) }
            if (Layer.FOLDER in layers.layers) layers = layers.close(Layer.FOLDER)
        }

        private fun animateTo(target: Float, velocity: Float, spec: AnimationSpec<Float>) {
            val from = known
            known = target
            run {
                anim.snapTo(from)
                anim.animateTo(target, spec, velocity) { known = value }
                known = target
                if (target == 0f) {
                    shown = null
                    if (Layer.FOLDER in layers.layers) layers = layers.close(Layer.FOLDER)
                }
            }
        }

        private fun run(block: suspend () -> Unit) {
            folderJob?.cancel()
            folderJob = scope.launch(start = CoroutineStart.UNDISPATCHED) { block() }
        }
    }

    /**
     * Edit mode's one progress value, with the layer contract: [Layer.EDIT] is pushed as it leaves 0 and removed once
     * it is back at 0. It has no upper bound, so the entering spring is never cut short at 1. Every enter or leave
     * animates on from the current value and velocity, so a quick leave while it is still coming in turns around
     * smoothly. It runs in the composition's scope, under the window's animator duration scale: with animations
     * removed it lands at once.
     */
    private inner class EditProgress {
        private val anim = Animatable(0f)
        private var editJob: Job? = null

        /** 1 while entering or in, 0 while leaving or gone. Snapshot state. */
        var target by mutableFloatStateOf(0f)
            private set

        var pressedAt: Offset? by mutableStateOf(null)
            private set

        val progress: Float get() = anim.value

        fun enter(at: Offset?) {
            if (Layer.EDIT !in layers.layers) {
                pressedAt = at
                layers = layers.push(Layer.EDIT)
            } else if (target > 0f) {
                return
            }
            target = 1f
            run { anim.animateTo(1f, editEnterSpec) }
        }

        fun leave() {
            target = 0f
            run {
                anim.animateTo(0f, editExitSpec)
                close()
            }
        }

        fun snapClosed() {
            target = 0f
            run { anim.snapTo(0f) }
            close()
        }

        private fun close() {
            pressedAt = null
            if (Layer.EDIT in layers.layers) layers = layers.close(Layer.EDIT)
        }

        private fun run(block: suspend () -> Unit) {
            editJob?.cancel()
            editJob = scope.launch(start = CoroutineStart.UNDISPATCHED) { block() }
        }
    }

    private companion object {
        const val FLING = 1f
    }
}

@Composable
fun rememberHomeState(): HomeState {
    val scope = rememberCoroutineScope()
    // The app's calm springs (ui.theme.Motion): the sheets and edit mode's enter on the spatial spring, edit mode's
    // leave critically damped, a folder opening on the spatial spring and closing on the fast one.
    return remember(scope) {
        HomeState(
            scope,
            Motion.sheet(),
            editEnterSpec = Motion.editEnter(),
            editExitSpec = Motion.editLeave(),
            folderOpenSpec = Motion.folderOpen(),
            folderCloseSpec = Motion.folderClose(),
        )
    }
}
