package io.github.ninock.pocketlauncher.home

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import io.github.ninock.pocketlauncher.core.look.PageTransition
import io.github.ninock.pocketlauncher.core.look.pageTransform

/**
 * Draws the page at [index] of [pager] as [effect] says (Settings › Home › Page transition), from the page's offset
 * from the pager's centre, read while drawing and placing: a drag stays exactly under the finger, and nothing
 * recomposes as pages move. A page at rest, and one a whole page away, is drawn as the pager draws it. [rtl] is a
 * right-to-left pager.
 *
 * The page that slides over another is placed above it (the layer the effect gives it). Not for [PageTransition.SLIDE],
 * which is the pager's own movement: use no modifier then, and the pages cost nothing extra.
 */
internal fun Modifier.pageEffect(pager: PagerState, index: Int, effect: PageTransition, rtl: Boolean): Modifier {
    fun offset() = index - pager.currentPage - pager.currentPageOffsetFraction
    return this
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                placeable.place(0, 0, zIndex = pageTransform(effect, offset(), rtl).layer.toFloat())
            }
        }
        .graphicsLayer {
            val transform = pageTransform(effect, offset(), rtl)
            alpha = transform.alpha
            scaleX = transform.scale
            scaleY = transform.scale
            rotationY = transform.rotationYDegrees
            translationX = transform.translationFraction * size.width
            transformOrigin = TransformOrigin(transform.pivotX, 0.5f)
            // A turning page needs a camera further away than the default to look like a cube, not a fish-eye.
            cameraDistance = CAMERA_DISTANCE * density
        }
}

private const val CAMERA_DISTANCE = 12f

/**
 * Whether the system's animations are on (its animator duration scale isn't 0), followed live: with them off the page
 * transition is always Slide, as the system asks of every app. Read again whenever the setting changes.
 */
@Composable
internal fun rememberAnimationsOn(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var on by remember(resolver) { mutableStateOf(animationsOn(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                on = animationsOn(resolver)
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return on
}

private fun animationsOn(resolver: ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
