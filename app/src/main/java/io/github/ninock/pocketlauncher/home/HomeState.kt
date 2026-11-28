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
import kotlinx.coroutines.launch

/**
 * The one holder of home-screen UI state: which layers are open and how far the drawer is pulled up.
 * Every drag, settle, open, close or HOME cancels the running animation first, so the last request always wins.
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

    fun dragDrawerBy(deltaFraction: Float) {
        val next = (known + deltaFraction).coerceIn(0f, 1f)
        if (next > 0f) openLayer() else closeLayer()
        known = next
        start { progress.snapTo(next) }
    }

    /** Ends a drag: opens if past halfway or flung up, closes if flung down. Velocity is in screen fractions per second, up positive. */
    fun settleDrawer(velocityFractionPerSec: Float) {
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
            closeLayer()
            known = 0f
            start { progress.snapTo(0f) }
        }
    }

    fun onBack() {
        layers = layers.back()
        syncDrawerToLayers()
    }

    fun onHome(event: HomeEvent) {
        layers = layers.home(event)
        when (event) {
            HomeEvent.PRESSED_ON_HOME -> syncDrawerToLayers()
            HomeEvent.RETURNED_TO_HOME -> {
                known = 0f
                start { progress.snapTo(0f) }
            }
        }
    }

    private fun syncDrawerToLayers() {
        if (Layer.DRAWER !in layers.layers && known > 0f) animateTo(0f, 0f)
    }

    private fun animateTo(target: Float, velocity: Float) {
        if (target > 0f) openLayer() else closeLayer()
        val from = known
        known = target
        start {
            progress.snapTo(from)
            progress.animateTo(target, settleSpec, velocity) { known = value }
            known = target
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
