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
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.core.home.LayerStack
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
 * The one holder of home-screen UI state: which layers are open, how far the drawer is pulled up, and requests to
 * change the home page. Every drag, settle, open, close or HOME cancels the running drawer animation first, so the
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

    fun onBack() {
        generation++
        if (layers.top == Layer.DRAWER) closeDrawer() else layers = layers.back()
    }

    fun onHome(event: HomeEvent) {
        generation++
        when (event) {
            // Close the top layer; with none open, go to the default page (spec §5.5).
            HomeEvent.PRESSED_ON_HOME -> when (layers.top) {
                Layer.DRAWER -> closeDrawer()
                null -> goToPage(defaultPage, animate = true)
                else -> layers = layers.back()
            }
            // Coming back from an app: show home quietly, on the default page.
            HomeEvent.RETURNED_TO_HOME -> {
                layers = LayerStack()
                snapClosed()
                goToPage(defaultPage, animate = false)
            }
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
