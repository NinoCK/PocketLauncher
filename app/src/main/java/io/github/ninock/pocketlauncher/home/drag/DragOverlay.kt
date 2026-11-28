package io.github.ninock.pocketlauncher.home.drag

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.drag.DropTarget
import io.github.ninock.pocketlauncher.home.HomeInsets

/** Test tags of the drag overlay: the picture under the finger, and the Remove and Uninstall targets. */
const val DRAG_PICTURE_TAG = "drag_picture"
const val DRAG_REMOVE_TAG = "drag_remove"
const val DRAG_UNINSTALL_TAG = "drag_uninstall"

/**
 * What a drag draws above everything else in the home window: the *Remove* and *Uninstall* targets at the top (each
 * only when it applies: Remove for placed items, Uninstall for apps that can be uninstalled), and the picture of the
 * dragged item, lifted a little, following the finger. The picture moves in a graphics layer, so following the finger
 * never recomposes anything.
 */
@Composable
fun DragOverlay(controller: DragController) {
    val session = controller.session
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = session != null && session.phase == DragPhase.DRAGGING,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) + slideInVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { -it },
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            val shown = controller.session
            Row(
                // The same top inset home's grid uses, so the pages' drag shrink (DragPageClearance) always clears it.
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(HomeInsets.only(WindowInsetsSides.Top))
                    .padding(start = 16.dp, end = 16.dp, top = TopTargetsTopPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            ) {
                if (shown != null && !shown.pickUp.isNew) {
                    TopTarget(
                        controller,
                        shown,
                        DropTarget.Remove,
                        stringResource(R.string.drag_remove),
                        rememberVectorPainter(Icons.Rounded.Close),
                        Modifier.weight(1f).testTag(DRAG_REMOVE_TAG),
                    )
                }
                if (shown?.pickUp?.uninstall != null) {
                    TopTarget(
                        controller,
                        shown,
                        DropTarget.Uninstall,
                        stringResource(R.string.drag_uninstall),
                        rememberVectorPainter(Icons.Rounded.Delete),
                        Modifier.weight(1f).testTag(DRAG_UNINSTALL_TAG),
                    )
                }
            }
        }
        if (session != null) {
            val size = with(LocalDensity.current) { session.size.width.toDp() to session.size.height.toDp() }
            Box(
                Modifier
                    .size(size.first, size.second)
                    .testTag(DRAG_PICTURE_TAG)
                    .graphicsLayer {
                        val at = session.topLeft
                        translationX = at.x
                        translationY = at.y
                        scaleX = session.scale
                        scaleY = session.scale
                        alpha = session.alpha
                        shadowElevation = 12.dp.toPx() * (session.scale - 1f).coerceAtLeast(0f) / (DragController.LIFTED_SCALE - 1f)
                    },
            ) { session.pickUp.picture() }
        }
    }
}

/** One of the top targets: a pill that fills and grows while the dragged item is over it. */
@Composable
private fun TopTarget(
    controller: DragController,
    session: DragSession,
    target: DropTarget,
    label: String,
    icon: Painter,
    modifier: Modifier,
) {
    val over = session.hovered == target
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(if (over) scheme.errorContainer else scheme.surfaceContainerHigh, MaterialTheme.motionScheme.fastEffectsSpec(), label = "target")
    val content by animateColorAsState(if (over) scheme.onErrorContainer else scheme.onSurface, MaterialTheme.motionScheme.fastEffectsSpec(), label = "targetContent")
    val grow by animateFloatAsState(if (over) 1.06f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "targetGrow")
    Surface(
        shape = CircleShape,
        color = container,
        contentColor = content,
        shadowElevation = 4.dp,
        modifier = modifier
            .height(TopTargetHeight)
            .graphicsLayer {
                scaleX = grow
                scaleY = grow
            }
            .dropTarget(controller, target.toString(), target),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/** Where the Remove and Uninstall pills sit: this far below home's top inset… */
internal val TopTargetsTopPadding = 4.dp

/** …and this tall. A drop on them needs the finger on the pill itself. */
internal val TopTargetHeight = 48.dp

/**
 * How far the pages' top edge moves down while dragging: past the pills' bottom, with a gap. The pages shrink by this
 * much (`:core` pageScale), so the first row never lies under the pills and a drop aimed at it reaches the page.
 */
internal val DragPageClearance = TopTargetsTopPadding + TopTargetHeight + 8.dp
