package io.github.ninock.pocketlauncher.home.widget

import android.appwidget.AppWidgetProviderInfo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.widgets.stackSettle
import io.github.ninock.pocketlauncher.core.widgets.widgetInsetPx
import io.github.ninock.pocketlauncher.home.HOME_TILE_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeTile
import io.github.ninock.pocketlauncher.home.LocalHomeController
import io.github.ninock.pocketlauncher.home.drag.dragIcon
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MenuGroup
import io.github.ninock.pocketlauncher.home.menu.MenuItem
import io.github.ninock.pocketlauncher.home.menu.MenuScope
import io.github.ninock.pocketlauncher.panel.ReorderColumn
import io.github.ninock.pocketlauncher.ui.theme.Motion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Home's widget stacks (L7), for the root's swipe arbitration: each stack on screen registers where it is and how it
 * follows a swipe. A vertical swipe that starts on a stack is the stack's ([claim]): it shows the next or previous
 * widget, over home's own swipe up or down and over the stack's widgets' own scrolling. A swipe that starts anywhere
 * else is home's as before, and a sideways one is never a stack's. Main thread only.
 */
class StackSwipes {
    /** A stack on screen, and how it follows a swipe. */
    interface Target {
        /** Its stacking order on its page: where stacks overlap, the one drawn on top takes the swipe. */
        val z: Int

        /** Where it is now, in root pixels; null while it isn't placed. */
        fun bounds(): Rect?

        /** The finger moved [dy] pixels (down is positive). */
        fun drag(dy: Float)

        /** The finger let go at [velocity] pixels per second (down is positive), or the gesture ended otherwise (0). */
        fun release(velocity: Float)
    }

    private val targets = HashMap<String, Target>()
    private var active: Target? = null

    /** Stack [id] is on screen as [target]. */
    fun register(id: String, target: Target) {
        targets[id] = target
    }

    /** Stack [id]'s [target] left the screen. */
    fun unregister(id: String, target: Target) {
        if (targets[id] === target) targets.remove(id)
        if (active === target) active = null
    }

    /**
     * Whether a swipe [direction] that went down at [start] (root pixels) is a stack's: vertical, and starting on one.
     * That stack then follows it ([drag], [release]).
     */
    fun claim(direction: SwipeDirection, start: Offset): Boolean {
        active = null
        if (direction != SwipeDirection.UP && direction != SwipeDirection.DOWN) return false
        active = targets.values.filter { it.bounds()?.contains(start) == true }.maxByOrNull { it.z }
        return active != null
    }

    /** True while a stack follows the swipe under way. */
    val claimed: Boolean get() = active != null

    /** The claimed swipe moved [dy] pixels. */
    fun drag(dy: Float) {
        active?.drag(dy)
    }

    /** The claimed swipe ended at [velocity] pixels per second (down is positive). */
    fun release(velocity: Float) {
        active?.release(velocity)
        active = null
    }
}

/** One stack's motion between its widgets. */
@Stable
private class StackMotion {
    /** Where the stack is between its widgets: 0 at the one shown, 1 at the next, -1 at the previous. */
    val offset = Animatable(0f)

    /** The widget a settled swipe showed, until home shows it stored. */
    var requested by mutableStateOf<String?>(null)

    /** While it moves (a swipe, then its settling): its neighbours are composed, so they can slide in. */
    var moving by mutableStateOf(false)

    /** The position indicator shows: while it moves, and for a moment after. */
    var indicating by mutableStateOf(false)

    /** A finger is on it (a claimed swipe). */
    var dragging = false

    /** How far the finger has gone this swipe, as a fraction of the stack's height (up is positive). */
    var pull = 0f

    var heightPx = 0

    var hide: Job? = null
}

/**
 * A widget stack on home (L7): one of its widgets in the stack's cells. A vertical swipe that starts on it (claimed
 * at home's root through [StackSwipes]) slides the next or previous one in, following the finger and settling on a
 * calm spring ([stackSettle] decides where; the first and the last are the ends, it doesn't wrap around); a small
 * position indicator shows at its side while it moves and for a moment after. Nothing rotates by itself. The widget a
 * swipe settles on is stored as the stack's shown one.
 *
 * Only the widget shown is composed at rest; its neighbours join while the stack moves. Their views are made ahead,
 * once the stack has rested a moment, and like every widget's view they are kept from then on (the view registry), so
 * a swipe shows a ready widget; a widget further along gets its view when it becomes a neighbour. Every widget of the
 * stack is told the stack's size whenever the stack is laid out, shown or not.
 *
 * A long press on the widget shown opens the stack's menu and drags the whole stack. Screen readers get the stack's
 * position, and Next and Previous beside its menu and the moves.
 */
@Composable
fun StackTileView(tile: HomeTile, modifier: Modifier = Modifier) {
    val controller = LocalHomeController.current
    val members = tile.stackMembers
    if (controller == null || members.isEmpty()) {
        val shown = members.getOrNull(tile.stackShown)
        if (shown != null) WidgetTileView(shown, modifier) else WidgetPlaceholder(tile.label, unavailable = true, modifier = modifier)
        return
    }
    val host = controller.widgets.host
    val scope = rememberCoroutineScope()
    val motion = remember(tile.id) { StackMotion() }
    val shownId = motion.requested?.takeIf { id -> members.any { it.id == id } } ?: members[tile.stackShown.coerceIn(0, members.lastIndex)].id
    val index = members.indexOfFirst { it.id == shownId }.coerceAtLeast(0)
    val latestTile by rememberUpdatedState(tile)
    val latestIndex by rememberUpdatedState(index)
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    /** Slides to member [target] (from [velocity], stack heights per second, up positive) and shows it. */
    fun settle(target: Int, velocity: Float) {
        scope.launch {
            val from = latestIndex
            motion.moving = true
            motion.hide?.cancel()
            motion.indicating = true
            try {
                motion.offset.animateTo((target - from).toFloat(), Motion.stackSettle(), initialVelocity = velocity)
                val id = latestTile.stackMembers.getOrNull(target)?.id
                if (target != from && id != null) {
                    motion.requested = id
                    motion.offset.snapTo(0f)
                    motion.moving = false
                    controller.showInStack(latestTile.id, id)
                    if (motion.requested == id) motion.requested = null
                }
                motion.moving = false
            } finally {
                // Also when a new swipe takes it over, or the stack leaves the screen.
                if (!motion.dragging) {
                    motion.hide?.cancel()
                    motion.hide = scope.launch {
                        delay(INDICATOR_LINGER_MS)
                        motion.indicating = false
                    }
                }
            }
        }
    }

    DisposableEffect(controller, tile.id) {
        val target = object : StackSwipes.Target {
            override val z: Int get() = latestTile.z

            override fun bounds(): Rect? = coordinates[0]?.takeIf { it.isAttached }?.boundsInRoot()

            override fun drag(dy: Float) {
                val height = motion.heightPx.takeIf { it > 0 } ?: return
                if (!motion.dragging) {
                    // From wherever a settling it interrupts had got to.
                    motion.dragging = true
                    motion.pull = motion.offset.value
                    motion.moving = true
                    motion.hide?.cancel()
                    motion.indicating = true
                }
                motion.pull -= dy / height
                val count = latestTile.stackMembers.size
                val at = latestIndex
                val pull = motion.pull
                // Past the first or the last widget it only gives a little, and springs back.
                val shaped = when {
                    pull > 0f && at >= count - 1 -> pull * EDGE_RESISTANCE
                    pull < 0f && at <= 0 -> pull * EDGE_RESISTANCE
                    else -> pull.coerceIn(-1f, 1f)
                }
                scope.launch(start = CoroutineStart.UNDISPATCHED) { motion.offset.snapTo(shaped) }
            }

            override fun release(velocity: Float) {
                motion.dragging = false
                val height = motion.heightPx.takeIf { it > 0 } ?: return
                val upward = -velocity / height
                settle(stackSettle(latestTile.stackMembers.size, latestIndex, motion.pull, upward), upward)
            }
        }
        controller.stacks.register(tile.id, target)
        onDispose { controller.stacks.unregister(tile.id, target) }
    }

    // Every widget hears the stack's size, inset by the stack's Padding as its own provider's sizes need.
    val memberIds = remember(members) { members.mapNotNull { it.widget?.widgetId } }
    val infos by produceState(memberIds.associateWith { host.cachedInfo(it) }, memberIds) {
        value = withContext(Dispatchers.IO) { memberIds.associateWith { host.info(it) } }
    }
    val density = LocalDensity.current.density
    val padding = tile.widget?.padding ?: true
    LaunchedEffect(size, infos, padding, tile.span) {
        if (size.width <= 0 || size.height <= 0) return@LaunchedEffect
        for ((id, info) in infos) {
            val spec = info?.let(host::sizeSpecOf) ?: continue
            val inset = widgetInsetPx(size.width, size.height, tile.span, density, padding, spec)
            host.reportSize(id, size.width - 2 * inset, size.height - 2 * inset)
        }
    }
    // Once it has rested a moment, its neighbours' views are made ahead of a swipe (the registry keeps them).
    LaunchedEffect(index, infos) {
        delay(PREPARE_DELAY_MS)
        for (neighbour in listOfNotNull(members.getOrNull(index - 1), members.getOrNull(index + 1))) {
            val id = neighbour.widget?.widgetId ?: continue
            val info: AppWidgetProviderInfo = infos[id] ?: continue
            if (host.registry.peek(id) == null) host.view(id, info)
        }
    }

    val optionsLabel = stringResource(R.string.a11y_widget_options, tile.label)
    val nextLabel = stringResource(R.string.a11y_stack_next)
    val previousLabel = stringResource(R.string.a11y_stack_previous)
    val position = stringResource(R.string.a11y_stack_position, index + 1, members.size)
    val indicator by animateFloatAsState(if (motion.indicating) 1f else 0f, Motion.effects(), label = "stack indicator")
    Box(
        modifier
            .fillMaxSize()
            .testTag(HOME_TILE_TAG_PREFIX + tile.id)
            .onPlaced { coordinates[0] = it }
            .onSizeChanged {
                size = it
                motion.heightPx = it.height
            }
            .clipToBounds()
            .dragIcon(controller.drag, tile.id)
            .semantics {
                stateDescription = position
                customActions = listOfNotNull(
                    CustomAccessibilityAction(optionsLabel) {
                        coordinates[0]?.takeIf { it.isAttached }?.let { controller.showWidgetMenu(latestTile, it) }
                        true
                    },
                    CustomAccessibilityAction(nextLabel) {
                        settle(latestIndex + 1, 0f)
                        true
                    }.takeIf { index < members.lastIndex },
                    CustomAccessibilityAction(previousLabel) {
                        settle(latestIndex - 1, 0f)
                        true
                    }.takeIf { index > 0 },
                ) + controller.tileActions(latestTile) { coordinates[0] }
            },
    ) {
        val shown = if (motion.moving) (index - 1)..(index + 1) else index..index
        for (i in shown) {
            val member = members.getOrNull(i) ?: continue
            key(member.id) {
                WidgetTileView(
                    member,
                    Modifier.fillMaxSize().graphicsLayer { translationY = (i - index - motion.offset.value) * this.size.height },
                    stack = tile,
                )
            }
        }
        StackIndicator(
            count = members.size,
            position = { index + motion.offset.value },
            alpha = { indicator },
            heightPx = size.height,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp),
        )
    }
}

/**
 * A stack's position: a quiet column of dots at its side, one per widget, with the one shown marked; the mark slides
 * with the swipe. [position] is the index shown, between two while it moves; drawn at [alpha].
 */
@Composable
private fun StackIndicator(count: Int, position: () -> Float, alpha: () -> Float, heightPx: Int, modifier: Modifier) {
    if (count < 2 || heightPx <= 0) return
    val scheme = MaterialTheme.colorScheme
    val track = scheme.surfaceContainerHigh.copy(alpha = 0.8f)
    val dot = scheme.onSurfaceVariant.copy(alpha = 0.45f)
    val mark = scheme.onSurface
    val density = LocalDensity.current
    // A dot every 10 dp, closer when the stack is too short for that.
    val height = with(density) { minOf(count * DOT_STEP_DP.dp.toPx() + 2 * END_DP.dp.toPx(), heightPx * 0.8f).toDp() }
    Canvas(modifier.size(width = INDICATOR_WIDTH_DP.dp, height = height).graphicsLayer { this.alpha = alpha() }) {
        drawRoundRect(track, cornerRadius = CornerRadius(size.width / 2f))
        val end = END_DP.dp.toPx()
        val step = (size.height - 2 * end) / count
        val x = size.width / 2f
        for (i in 0 until count) drawCircle(dot, radius = 2.dp.toPx(), center = Offset(x, end + step * (i + 0.5f)))
        val at = position().coerceIn(0f, count - 1f)
        drawCircle(mark, radius = 3.dp.toPx(), center = Offset(x, end + step * (at + 0.5f)))
    }
}

/**
 * A stack's Edit stack (L7), in its menu: its widgets in order, each with a handle to drag it to another place and a
 * button that takes it out of the stack (Undo brings it back; a stack left with one widget turns back into it, and the
 * menu closes). A tap on a widget's row shows it in the stack. The list follows what is stored, so each change shows
 * once it is saved.
 */
@Composable
fun MenuScope.EditStackMenu(controller: HomeController, stackId: String) {
    val model by controller.model.collectAsState()
    val stack = model?.tile(stackId)?.takeIf { it.kind == ItemKind.STACK }
    if (stack == null) {
        LaunchedEffect(Unit) { dismiss() }
        return
    }
    val members = stack.stackMembers
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val host = controller.widgets.host
    // Each widget by its own name (its provider's label), which tells two of one app apart; else its app's.
    val ids = remember(members) { members.mapNotNull { m -> m.widget?.widgetId?.let { m.id to it } } }
    val names by produceState(emptyMap<String, String>(), ids) {
        value = withContext(Dispatchers.IO) {
            ids.mapNotNull { (id, widgetId) -> host.info(widgetId)?.loadLabel(context.packageManager)?.let { id to it } }.toMap()
        }
    }
    val shownId = members.getOrNull(stack.stackShown)?.id
    MenuGroup {
        ReorderColumn(
            ids = remember(members) { members.map { it.id } },
            moveUp = stringResource(R.string.a11y_card_move_up),
            moveDown = stringResource(R.string.a11y_card_move_down),
            onReorder = { controller.reorderStack(stackId, it) },
        ) { id, reorder ->
            val member = members.firstOrNull { it.id == id } ?: return@ReorderColumn
            val name = names[id] ?: member.label
            val lifted = if (reorder.lifted) reorder.row.background(MaterialTheme.colorScheme.surfaceContainerHighest) else reorder.row
            MenuItem(
                name,
                icon = null,
                onClick = { scope.launch { controller.showInStack(stackId, id) } },
                modifier = lifted.testTag(MENU_ITEM_TAG_PREFIX + "stack_$id"),
                leading = {
                    // A full-size target around the row's 24 dp icon.
                    Box(reorder.handle.requiredSize(48.dp), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_drag_indicator), contentDescription = null)
                    }
                },
                trailing = {
                    IconButton(onClick = { controller.removeFromStack(stackId, id) }) {
                        Icon(
                            rememberVectorPainter(Icons.Rounded.Close),
                            contentDescription = stringResource(R.string.a11y_stack_remove_widget, name),
                            tint = if (id == shownId) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        }
    }
}

/** Past the first or the last widget, a swipe moves the stack this much of the finger's travel. */
private const val EDGE_RESISTANCE = 0.25f

/** How long the position indicator stays after the stack has settled. */
private const val INDICATOR_LINGER_MS = 800L

/** How long a stack rests before its neighbours' views are made ahead. */
private const val PREPARE_DELAY_MS = 600L

private const val DOT_STEP_DP = 10
private const val END_DP = 3
private const val INDICATOR_WIDTH_DP = 10
