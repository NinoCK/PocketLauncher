package io.github.ninock.pocketlauncher.home.folder

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.home.FOLDER_PULL_RANGE
import io.github.ninock.pocketlauncher.core.home.folderStandBack
import io.github.ninock.pocketlauncher.drawer.DrawerIconSize
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeFolder
import io.github.ninock.pocketlauncher.home.HomeInsets
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.LocalLabelScale
import io.github.ninock.pocketlauncher.home.OpenFolder
import io.github.ninock.pocketlauncher.home.drag.DragPageClearance
import io.github.ninock.pocketlauncher.home.labelHeight
import io.github.ninock.pocketlauncher.ui.theme.Motion

/** Test tags of the full-screen folder, and of its close button. */
const val FOLDER_SCREEN_TAG = "folder_screen"
const val FOLDER_SCREEN_CLOSE_TAG = "folder_screen_close"

/**
 * A large folder open full screen: an in-tree layer over the whole screen, never the pop-up card. It grows out of the
 * folder's card on home, container-transform-like (the outline morphs from the card's rounded plate to the screen as
 * the surface fills in and the content fades in), and shrinks back into the card on close, both moved by [progress].
 *
 * - **At the top**: the folder's name (tap to rename, as in the card) and a close button.
 * - **The apps**: all of them, with labels, in a scrollable grid of the drawer's column count, as home tiles: a tap
 *   launches, a long press shows the app's menu, and moving on drags it. Dropped in the grid, it reorders, as in the
 *   card. While an app is dragged the folder stands back (`:core` folderStandBack), home showing around it; a drag
 *   that stays outside it for a moment closes the folder and carries on over home, as one leaving the card does.
 * - **Closing**: Back, HOME, the close button, or a pull down from the top of the grid, which the folder follows back
 *   toward its card ([PullToClose]).
 */
@Composable
internal fun FolderScreen(
    controller: HomeController,
    open: OpenFolder,
    folder: HomeFolder,
    progress: () -> Float,
    closing: Boolean,
) {
    val state = controller.state
    val density = LocalDensity.current
    val scheme = MaterialTheme.colorScheme
    val columns by controller.drawerColumns.collectAsState()
    var renaming by remember(open) { mutableStateOf(false) }
    // Changes only when a drag starts or ends; the stand-back itself is read while drawing. It lasts until the picture
    // has landed, so a drop flies onto its tile where the tile is drawn, and only then does the folder come forward.
    val standing = controller.drag.session != null && !closing
    val standBack = animateFloatAsState(if (standing) 1f else 0f, Motion.standBack(), label = "folderStandBack")
    val scroll = rememberScrollState()
    val heightPx = remember { intArrayOf(1) }
    val pull = remember(state, scroll) { PullToClose(state, scroll) { heightPx[0] } }
    val name = folder.title.ifEmpty { stringResource(R.string.folder_unnamed) }
    BoxWithConstraints(Modifier.fillMaxSize().onSizeChanged { heightPx[0] = it.height.coerceAtLeast(1) }) {
        val screenHeight = constraints.maxHeight.toFloat()
        // Standing back, it fits below the Remove and Uninstall pills and above the navigation bar, with home at its sides.
        val back = with(density) {
            folderStandBack(
                width = constraints.maxWidth.toFloat(),
                height = screenHeight,
                top = HomeInsets.getTop(this) + DragPageClearance.toPx(),
                bottom = screenHeight - HomeInsets.getBottom(this) - CardMargin.toPx(),
                margin = CardMargin.toPx(),
            )
        }
        val anchor = open.iconBounds
        val fromCornerPx = with(density) { PlateCorner.toPx() }
        val cornerPx = with(density) { CardCorner.toPx() }
        val surface = scheme.surfaceContainer
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress().coerceIn(0f, 1f) }
                .background(scheme.scrim.copy(alpha = SCRIM_ALPHA)),
        )
        Box(
            Modifier
                .fillMaxSize()
                .testTag(FOLDER_SCREEN_TAG)
                .semantics { paneTitle = name }
                .graphicsLayer {
                    val s = standBack.value
                    val scale = lerp(1f, back.scale, s)
                    scaleX = scale
                    scaleY = scale
                    translationY = back.offsetY * s
                    // From the card's plate to the whole screen; standing back, it takes the card's corners.
                    shape = GrowShape(anchor, fromCornerPx, cornerPx * s, progress())
                    clip = true
                    shadowElevation = StandBackElevation.toPx() * s
                }
                // Inside the layer, so its bounds are as drawn, standing back included: a drag that leaves it for a
                // moment closes it, as one leaving the card does.
                .onGloballyPositioned { controller.drag.trackFolderCard(it) }
                .drawBehind { drawRect(surface.copy(alpha = surface.alpha * (progress() * SURFACE_FILL).coerceIn(0f, 1f))) }
                // Taps on it are its own, never home's underneath; one ends a rename.
                .then(if (closing) Modifier else Modifier.pointerInput(open) { detectTapGestures { if (renaming) renaming = false } }),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(HomeInsets)
                    .graphicsLayer { alpha = contentAlpha(progress()) },
            ) {
                Row(
                    Modifier.fillMaxWidth().height(HeaderHeight).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // As wide as the close button, so the name stays centred.
                    Spacer(Modifier.size(HeaderButton))
                    FolderTitle(controller, folder, renaming, onRenaming = { renaming = it }, modifier = Modifier.weight(1f))
                    IconButton(onClick = { state.closeFolder() }, modifier = Modifier.size(HeaderButton).testTag(FOLDER_SCREEN_CLOSE_TAG)) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.folder_close))
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val across = columns.coerceAtLeast(1)
                    val rows = (folder.members.size.coerceAtLeast(1) + across - 1) / across
                    val slotWidth = (maxWidth - GridPadding * 2) / across
                    // The drawer's icon size, smaller only when the slots are too narrow for it.
                    val icon = min(DrawerIconSize, slotWidth - SlotPadding * 2).coerceAtLeast(24.dp)
                    val slotHeight = icon + SlotPadding * 2 + labelHeight(LocalLabelScale.current)
                    FolderGrid(
                        controller = controller,
                        folder = folder,
                        columns = across,
                        rows = rows,
                        slotWidth = slotWidth,
                        slotHeight = slotHeight,
                        iconSize = icon,
                        showLabels = true,
                        modifier = Modifier.fillMaxSize().padding(horizontal = GridPadding),
                        scroll = scroll,
                        nestedScroll = pull,
                    )
                }
            }
        }
    }
}

/**
 * A pull down on the full-screen folder's grid while it is scrolled to its top: the folder follows the finger back
 * toward its card (a pull of [FOLDER_PULL_RANGE] of the screen's height all the way), and up again until it is fully
 * open, when the grid scrolls once more. On release it closes or springs back open (HomeState.settleFolder). A pull
 * that began before the last Back or HOME, or after the folder started closing, moves nothing.
 */
private class PullToClose(
    private val state: HomeState,
    private val scroll: ScrollState,
    private val heightPx: () -> Int,
) : NestedScrollConnection {
    private var token: Int? = null

    private val range: Float get() = heightPx().coerceAtLeast(1) * FOLDER_PULL_RANGE

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        val dy = available.y
        val current = token
        if (current != null) {
            if (state.folder == null || !state.isCurrent(current)) {
                token = null
                return Offset.Zero
            }
            // Back up to fully open: the pull is over, and the grid scrolls again.
            if (dy < 0f && state.folderProgress >= 1f) {
                token = null
                return Offset.Zero
            }
            state.dragFolderBy(-dy / range, current)
            return Offset(0f, dy)
        }
        if (dy <= 0f || scroll.value > 0 || state.folder == null) return Offset.Zero
        val gesture = state.beginDrag().also { token = it }
        state.dragFolderBy(-dy / range, gesture)
        return Offset(0f, dy)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val gesture = token ?: return Velocity.Zero
        token = null
        state.settleFolder(-available.y / range, gesture)
        return available
    }
}

/** How quickly the surface fills in as it grows: opaque by 40 % of the way. */
private const val SURFACE_FILL = 2.5f
private val HeaderHeight = 64.dp
private val HeaderButton = 48.dp
private val GridPadding = 8.dp
private val StandBackElevation = 8.dp
