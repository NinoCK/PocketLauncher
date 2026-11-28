package io.github.ninock.pocketlauncher.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.core.home.LayerStack
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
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

/** A folder open in place: [folderId], growing out of its icon at [iconBounds] (root pixels). */
data class OpenFolder(val folderId: String, val iconBounds: Rect)

/**
 * The one holder of home-screen UI state: which layers are open (drawer, menu, folder, edit mode), how far the drawer
 * is pulled up, and requests to change the home page. Every drag, settle, open, close or HOME cancels the running drawer animation first, so the
 * last request always wins. The current page itself lives in the pager, so paging never recomposes this holder's
 * readers.
 */
@Stable
class HomeState(
    private val scope: CoroutineScope,
    private val settleSpec: AnimationSpec<Float> = spring(),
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

    /** The token a drag passes to [dragDrawerBy] and [settleDrawer]. */
    fun beginDrag(): Int = generation

    fun dragDrawerBy(deltaFraction: Float, gesture: Int = generation) {
        if (gesture != generation) return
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

    /** The folder open now, in place over home; null when none is. */
    var folder: OpenFolder? by mutableStateOf(null)
        private set

    fun openFolder(open: OpenFolder) {
        folder = open
        layers = layers.push(Layer.FOLDER)
    }

    fun closeFolder() {
        folder = null
        if (Layer.FOLDER in layers.layers) layers = layers.close(Layer.FOLDER)
    }

    /** Edit mode: pages shrink, with the add-page slot and the Widgets, Wallpaper and Home settings bar. */
    val editMode: Boolean get() = Layer.EDIT in layers.layers

    fun enterEditMode() {
        if (!editMode) layers = layers.push(Layer.EDIT)
    }

    fun exitEditMode() {
        if (editMode) layers = layers.close(Layer.EDIT)
    }

    /**
     * Asked first by Back and HOME: the drag controller cancels a drag in progress here (the item springs back) and
     * returns true for Back, which then does nothing else.
     */
    var interrupt: (() -> Boolean)? = null

    fun onBack() {
        generation++
        if (interrupt?.invoke() == true) return
        closeTop()
    }

    fun onHome(event: HomeEvent) {
        generation++
        interrupt?.invoke()
        when (event) {
            // Close the top layer; with none open, go to the default page (spec §5.5).
            HomeEvent.PRESSED_ON_HOME -> if (layers.top == null) goToPage(defaultPage, animate = true) else closeTop()
            // Coming back from an app: show home quietly, on the default page.
            HomeEvent.RETURNED_TO_HOME -> {
                menu = null
                folder = null
                layers = LayerStack()
                snapClosed()
                goToPage(defaultPage, animate = false)
            }
        }
    }

    private fun closeTop() {
        when (layers.top) {
            Layer.DRAWER -> closeDrawer()
            Layer.MENU -> closeMenu()
            Layer.FOLDER -> closeFolder()
            null -> Unit
            else -> layers = layers.back()
        }
    }

    // DRAWER is in layers exactly while progress > 0: pushed as it leaves 0, removed once it reaches 0.
    private fun snapClosed() {
        closeLayer()
        known = 0f
        start { progress.snapTo(0f) }
    }

    private fun animateTo(target: Float, velocity: Float) {
        if (target > 0f) openLayer()
        val from = known
        known = target
        start {
            progress.snapTo(from)
            progress.animateTo(target, settleSpec, velocity) { known = value }
            known = target
            if (target == 0f) closeLayer()
        }
    }

    private fun openLayer() {
        if (Layer.DRAWER !in layers.layers) layers = layers.push(Layer.DRAWER)
    }

    private fun closeLayer() {
        if (Layer.DRAWER in layers.layers) layers = layers.close(Layer.DRAWER)
    }

    private fun start(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) { block() }
    }

    private companion object {
        const val FLING = 1f
    }
}

@Composable
fun rememberHomeState(): HomeState {
    val scope = rememberCoroutineScope()
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    return remember(scope) { HomeState(scope, spec) }
}
