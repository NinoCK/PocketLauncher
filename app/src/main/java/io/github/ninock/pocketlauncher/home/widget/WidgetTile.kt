package io.github.ninock.pocketlauncher.home.widget

import android.appwidget.AppWidgetProviderInfo
import android.util.Log
import android.view.View
import android.view.ViewParent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.drawToBitmap
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.home.HOME_TILE_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeTile
import io.github.ninock.pocketlauncher.home.LocalHomeController
import io.github.ninock.pocketlauncher.home.drag.dragIcon
import io.github.ninock.pocketlauncher.home.drag.itemGestures
import io.github.ninock.pocketlauncher.widgets.LauncherWidgetHostView
import io.github.ninock.pocketlauncher.widgets.WidgetViewRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A widget's provider info while it loads: not known yet, known, or gone (the id isn't bound any more). */
private sealed interface InfoState {
    data object Loading : InfoState

    data class Ready(val info: AppWidgetProviderInfo) : InfoState

    data object Missing : InfoState
}

/**
 * A placed widget in its cell span (spec §5.1): the widget's own view, from the app's view registry, in an
 * `AndroidView`. The view is made once per widget id and kept outside composition, so recomposition, paging away and
 * back, and edit mode all show the very same view; leaving composition only takes it off its holder.
 *
 * A long press (reported by the view, through its content) opens the widget's menu and arms a drag; in edit mode a tap
 * leaves edit mode instead of reaching the widget. A widget whose id isn't bound any more (its app was removed, say)
 * shows a placeholder that can still be long-pressed and removed, and a restored widget not added again yet (L2) its
 * "Tap to add" placeholder ([PendingWidgetTile]). Outside the home window (the settings preview) the placeholder
 * stands in for the widget.
 *
 * Inside a widget [stack] (L7) the long press is the stack's (its menu, and a drag moves the whole stack), and the
 * stack carries the tag, the drag's tracking and the accessibility actions instead of each of its widgets.
 */
@Composable
fun WidgetTileView(tile: HomeTile, modifier: Modifier = Modifier, stack: HomeTile? = null) {
    val controller = LocalHomeController.current
    val ref = tile.widget
    // L2: a restored widget not added again yet is its placeholder, which adds it when tapped.
    val pending = tile.pendingWidget
    if (controller != null && pending != null) {
        PendingWidgetTile(controller, tile, pending, modifier)
        return
    }
    if (controller == null || ref == null) {
        WidgetPlaceholder(tile.label, unavailable = ref == null && pending == null, modifier = modifier)
        return
    }
    val host = controller.widgets.host
    val state by produceState(host.cachedInfo(ref.widgetId)?.let { InfoState.Ready(it) } ?: InfoState.Loading, ref.widgetId) {
        value = withContext(Dispatchers.IO) { host.info(ref.widgetId) }?.let { InfoState.Ready(it) } ?: InfoState.Missing
    }
    when (val current = state) {
        InfoState.Loading -> Box(modifier.testTag(HOME_TILE_TAG_PREFIX + tile.id))
        InfoState.Missing -> MissingWidget(controller, tile, modifier, stack)
        is InfoState.Ready -> key(ref.widgetId) { HostedWidget(controller, tile, ref.widgetId, current.info, modifier, stack) }
    }
}

@Composable
private fun HostedWidget(controller: HomeController, tile: HomeTile, widgetId: Int, info: AppWidgetProviderInfo, modifier: Modifier, stack: HomeTile?) {
    val host = controller.widgets.host
    val spec = remember(info) { host.sizeSpecOf(info) }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // What a long press opens and drags: the widget, or the stack it is in.
    val latest by rememberUpdatedState(stack ?: tile)
    val editMode = controller.state.editMode
    val listener = remember(controller) {
        object : LauncherWidgetHostView.Listener {
            override fun onLongPress(view: LauncherWidgetHostView, x: Float, y: Float) {
                val at = coordinates[0]?.takeIf { it.isAttached } ?: return
                val label = latest.label
                // The picture is drawn only once a drag starts (just before the widget is lifted), never for a long
                // press that only opens the menu: a full-size software draw of the widget, on the main thread.
                val snapshot = lazy(LazyThreadSafetyMode.NONE) { snapshotOf(view) }
                controller.onWidgetLongPress(latest, at, at.localToRoot(Offset(x, y)), beforeDrag = { snapshot.value }) {
                    WidgetPicture(snapshot.value, label)
                }
            }

            override fun onTap(view: LauncherWidgetHostView) {
                if (controller.state.editMode) controller.state.exitEditMode()
            }
        }
    }
    val optionsLabel = stringResource(R.string.a11y_widget_options, tile.label)
    RegisteredView(
        registry = host.registry,
        widgetId = widgetId,
        create = { host.view(widgetId, info) },
        modifier = modifier
            .fillMaxSize()
            // I4: inset in its cells unless its Padding is off, or its cells can't hold its provider's size inset (I fix
            // wave); the view (and so its reported size) is the inset size.
            .widgetInset(tile.span, tile.widget?.padding ?: true, spec)
            .onPlaced { coordinates[0] = it }
            .then(
                if (stack != null) {
                    Modifier
                } else {
                    Modifier
                        .testTag(HOME_TILE_TAG_PREFIX + tile.id)
                        .dragIcon(controller.drag, tile.id)
                        .semantics {
                            // The widget's own content stays readable; its menu (Remove, Resize…) is one action away.
                            customActions = listOf(
                                CustomAccessibilityAction(optionsLabel) {
                                    coordinates[0]?.takeIf { it.isAttached }?.let { controller.showWidgetMenu(latest, it) }
                                    true
                                },
                            ) + controller.tileActions(latest) { coordinates[0] }
                        }
                },
            ),
        onRelease = { view -> view.listener = null },
        update = { view ->
            view.listener = listener
            view.blockContent = editMode
        },
    )
}

/**
 * Shows the registry's view of [widgetId] in an `AndroidView` (spec §6.6): [create] makes it the first time (the
 * registry keeps it from then on, outside composition), it is detached from any old parent before it is attached, and
 * on release it is only detached, never destroyed, and only from this `AndroidView`'s own holder: a new `AndroidView`
 * (the widget moved to another page, or a page composed again before the old one let go) may hold it already.
 */
@Composable
fun <V : View> RegisteredView(
    registry: WidgetViewRegistry<V>,
    widgetId: Int,
    create: () -> V,
    modifier: Modifier = Modifier,
    onRelease: (V) -> Unit = {},
    update: (V) -> Unit = {},
) {
    val holder = remember { arrayOfNulls<ViewParent>(1) }
    AndroidView(
        factory = { registry.attach(widgetId, create) },
        modifier = modifier,
        onRelease = { view ->
            if (registry.detachFrom(view, holder[0])) onRelease(view)
            holder[0] = null
        },
        update = { view ->
            holder[0] = view.parent
            update(view)
        },
    )
}

/** A widget whose id isn't bound any more: a placeholder, long-pressed for its (or its [stack]'s) menu (Remove). */
@Composable
private fun MissingWidget(controller: HomeController, tile: HomeTile, modifier: Modifier, stack: HomeTile?) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val latest by rememberUpdatedState(stack ?: tile)
    Box(
        modifier
            .fillMaxSize()
            .onPlaced { coordinates[0] = it }
            .then(if (stack != null) Modifier else Modifier.testTag(HOME_TILE_TAG_PREFIX + tile.id).dragIcon(controller.drag, tile.id))
            .itemGestures(
                interactionSource = null,
                onTap = { if (controller.state.editMode) controller.state.exitEditMode() },
                onLongPress = { at ->
                    coordinates[0]?.takeIf { it.isAttached }?.let { view ->
                        controller.onWidgetLongPress(latest, view, at) { WidgetPlaceholder(latest.label, unavailable = true, Modifier.fillMaxSize()) }
                    }
                },
            ),
    ) {
        WidgetPlaceholder(tile.label, unavailable = true, modifier = Modifier.fillMaxSize())
    }
}

/** What a dragged widget looks like under the finger: its snapshot, or a placeholder when it couldn't be taken. */
@Composable
private fun WidgetPicture(snapshot: ImageBitmap?, label: String) {
    if (snapshot != null) {
        Image(snapshot, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
    } else {
        WidgetPlaceholder(label, unavailable = false, modifier = Modifier.fillMaxSize())
    }
}

/** A quiet rounded plate with the widget's app name, where a widget can't be drawn. */
@Composable
fun WidgetPlaceholder(label: String, unavailable: Boolean, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.padding(4.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
            Text(
                if (unavailable) stringResource(R.string.widget_unavailable, label) else label,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * A picture of [view] as it is now, for the drag. Drawn in software, so a widget showing hardware bitmaps can't be
 * captured; the drag then shows a placeholder.
 */
private fun snapshotOf(view: View): ImageBitmap? = try {
    if (view.isLaidOut && view.width > 0 && view.height > 0) view.drawToBitmap().asImageBitmap() else null
} catch (e: RuntimeException) {
    Log.d("WidgetTile", "No snapshot of the widget for the drag", e)
    null
}
