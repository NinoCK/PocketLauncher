package io.github.ninock.pocketlauncher.panel

import android.appwidget.AppWidgetProviderInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.backup.pendingWidgetSerial
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.panel.PANEL_CARD_MIN_HEIGHT_DP
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.clampCardHeight
import io.github.ninock.pocketlauncher.core.widgets.WIDGET_CELL_PADDING_DP
import io.github.ninock.pocketlauncher.core.widgets.panelDrawsPadded
import io.github.ninock.pocketlauncher.home.PendingWidgetRef
import io.github.ninock.pocketlauncher.home.widget.PendingWidgetPlate
import io.github.ninock.pocketlauncher.home.widget.RegisteredView
import io.github.ninock.pocketlauncher.home.widget.WidgetPlaceholder
import io.github.ninock.pocketlauncher.home.widget.pendingWidgetName
import io.github.ninock.pocketlauncher.widgets.LauncherWidgetHostView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Test tag of a widget card's height handle: this prefix plus the card's id. */
const val PANEL_CARD_HANDLE_TAG_PREFIX = "panel_card_handle:"

private sealed interface CardInfo {
    data object Loading : CardInfo

    data class Ready(val info: AppWidgetProviderInfo) : CardInfo

    data object Missing : CardInfo
}

/**
 * A widget card (spec §5.4, §6.6): any widget, hosted by the launcher's one widget host and view registry, exactly as
 * home's widgets are: its view is made once and kept outside composition, so scrolling the list, switching tabs or
 * closing the panel never recreates it. It is as tall as the user made it with the handle below it (by default, as
 * tall as it would be on home), within what its provider allows (I4, `PanelController.heights`: its vertical resize
 * mode and its minimum and maximum heights, inside the panel's own 72–720 dp); its width is the panel's.
 *
 * With its Padding on (I4, the default) the widget is inset in the card as a home widget is in its cells, unless the
 * card is too short (or narrow) for its provider's smallest size once inset (I fix wave, `:core`'s panelDrawsPadded:
 * a card made shorter before the inset existed); off, it
 * fills the card edge to edge. The view is laid out at that size, so that is the size its provider hears.
 *
 * The handle follows the finger, and the new height is written once, on release; meanwhile the widget keeps its laid
 * out size (shown clipped, or with room below), so its provider hears one new size, not one per frame. The handle
 * shows only in the panel's edit mode (or after the card menu's Resize); there is none while home is locked, nor for
 * a widget that can't be resized vertically. A long press on the widget (its view reports it) opens
 * the card's menu and arms the list's drag. A widget whose id isn't bound any more shows a placeholder, still
 * long-pressed for Remove; a restored card not added again yet (L2) shows "Tap to add", which runs the add flow.
 */
@Composable
internal fun WidgetCard(
    controller: PanelController,
    card: PanelCard,
    onLongPress: (PanelCard, LayoutCoordinates) -> Unit,
    moves: List<CustomAccessibilityAction>,
) {
    val widgets = controller.widgets
    val host = widgets.host
    val widgetId = card.widgetId
    val info by produceState(widgetId?.let { id -> host.cachedInfo(id)?.let { CardInfo.Ready(it) } } ?: CardInfo.Loading, widgetId) {
        value = if (widgetId == null) {
            CardInfo.Missing
        } else {
            withContext(Dispatchers.IO) { host.info(widgetId) }?.let { CardInfo.Ready(it) } ?: CardInfo.Missing
        }
    }
    when (val shown = info) {
        CardInfo.Loading -> PanelCardFrame(card, onLongPress, moves) { Box(Modifier.fillMaxWidth().height(PANEL_CARD_MIN_HEIGHT_DP.dp)) }
        CardInfo.Missing -> PanelCardFrame(card, onLongPress, moves) {
            val provider = card.widgetProvider
            val serial = pendingWidgetSerial(card.extras)
            if (widgetId == null && provider != null && serial != null) {
                // L2: a restored widget card not added again yet: tapping it runs the add flow for its provider.
                val pending = PendingWidgetRef(provider, serial)
                PendingWidgetPlate(
                    pendingWidgetName(host, pending, stringResource(R.string.panel_card_widget)),
                    Modifier
                        .fillMaxWidth()
                        .height(PANEL_CARD_MIN_HEIGHT_DP.dp)
                        .clickable { widgets.addToPanelPlaceholder(card.id, provider, serial) },
                )
            } else {
                WidgetPlaceholder(stringResource(R.string.panel_card_widget), unavailable = true, modifier = Modifier.fillMaxWidth().height(PANEL_CARD_MIN_HEIGHT_DP.dp))
            }
        }
        is CardInfo.Ready -> HostedCard(controller, card, requireNotNull(widgetId), shown.info, onLongPress, moves)
    }
}

@Composable
private fun HostedCard(
    controller: PanelController,
    card: PanelCard,
    widgetId: Int,
    info: AppWidgetProviderInfo,
    onLongPress: (PanelCard, LayoutCoordinates) -> Unit,
    moves: List<CustomAccessibilityAction>,
) {
    val host = controller.widgets.host
    val defaultHeight = remember(info, card.padding) { controller.widgets.defaultCardHeightDp(info, card.padding) }
    val spec = remember(info) { host.sizeSpecOf(info) }
    val stored = card.heightDp ?: defaultHeight
    val heights = remember(info, card.padding) { controller.heights(info, card.padding) }
    val canResize = controller.state.allows(HomeAction.PANEL_RESIZE)
    val editing = canResize && controller.editing
    val resizingThis = canResize && controller.resizing == card.id
    // The height bar shows in edit mode (or the menu's Resize), never while home is locked.
    val showHandle = heights != null && (editing || resizingThis)
    val emphasised = showHandle
    // While the handle is dragged: the height it shows, in dp; null otherwise.
    var live by remember(card.id) { mutableStateOf<Float?>(null) }
    val frame = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val latestCard by rememberUpdatedState(card)
    val listener = remember(controller) {
        object : LauncherWidgetHostView.Listener {
            override fun onLongPress(view: LauncherWidgetHostView, x: Float, y: Float) {
                frame[0]?.takeIf { it.isAttached }?.let { onLongPress(latestCard, it) }
            }

            override fun onTap(view: LauncherWidgetHostView) = Unit
        }
    }
    // Edit mode outlines every card itself.
    val outline = if (resizingThis && !editing) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CardShape) else Modifier
    PanelCardFrame(
        card,
        onLongPress,
        moves,
        modifier = Modifier.onPlaced { frame[0] = it }.then(outline),
        longPress = false,
        footer = if (showHandle && heights != null) {
            { HeightHandle(controller, card, stored, heights, emphasised, live, onLive = { live = it }) }
        } else {
            null
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().height((live ?: stored.toFloat()).dp).clipToBounds()) {
            // The widget area's width as laid out, for the size a new widget card's bind carries (I fix wave).
            val widthPx = constraints.maxWidth
            SideEffect { host.onPanelCardLaidOut(widthPx) }
            val inset = if (panelDrawsPadded(spec, maxWidth.value, stored.toFloat(), card.padding)) WIDGET_CELL_PADDING_DP.dp else 0.dp
            RegisteredView(
                registry = host.registry,
                widgetId = widgetId,
                create = { host.view(widgetId, info) },
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(Alignment.Top, unbounded = true)
                    .height(stored.dp)
                    // I4: its Padding; the view, and so its reported size, is the inset size.
                    .padding(inset),
                onRelease = { view -> view.listener = null },
                update = { view ->
                    view.listener = listener
                    view.blockContent = false
                },
            )
        }
    }
}

/**
 * The handle under a widget card: dragged, the card follows the finger within [heights], and the new height is written
 * once on release; [emphasised] (the menu's Resize) draws it larger in the theme's primary colour.
 */
@Composable
private fun HeightHandle(
    controller: PanelController,
    card: PanelCard,
    stored: Int,
    heights: IntRange,
    emphasised: Boolean,
    live: Float?,
    onLive: (Float?) -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val handleLabel = stringResource(R.string.a11y_card_height)
    val tallerLabel = stringResource(R.string.a11y_card_taller)
    val shorterLabel = stringResource(R.string.a11y_card_shorter)
    val latestLive by rememberUpdatedState(live)
    Box(
        Modifier
            .fillMaxWidth()
            .height(HandleHeight)
            .testTag(PANEL_CARD_HANDLE_TAG_PREFIX + card.id)
            .semantics {
                contentDescription = handleLabel
                // The handle without dragging: a step taller or shorter.
                customActions = listOf(
                    CustomAccessibilityAction(tallerLabel) {
                        scope.launch { controller.setHeight(card.id, (stored + HEIGHT_STEP_DP).coerceIn(heights)) }
                        true
                    },
                    CustomAccessibilityAction(shorterLabel) {
                        scope.launch { controller.setHeight(card.id, (stored - HEIGHT_STEP_DP).coerceIn(heights)) }
                        true
                    },
                )
            }
            .pointerInput(card.id, stored, heights) {
                detectVerticalDragGestures(
                    onDragStart = { onLive(stored.toFloat()) },
                    onDragEnd = {
                        val height = clampCardHeight((latestLive ?: stored.toFloat()).roundToInt().coerceIn(heights))
                        scope.launch {
                            controller.setHeight(card.id, height)
                            onLive(null)
                            controller.stopResize()
                        }
                    },
                    onDragCancel = { onLive(null) },
                    onVerticalDrag = { change, dy ->
                        change.consume()
                        val next = (latestLive ?: stored.toFloat()) + with(density) { dy.toDp().value }
                        onLive(next.coerceIn(heights.first.toFloat(), heights.last.toFloat()))
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val scheme = MaterialTheme.colorScheme
        Box(
            Modifier
                .size(width = if (emphasised) 48.dp else 32.dp, height = if (emphasised) 6.dp else 4.dp)
                .clip(CircleShape)
                .background(if (emphasised) scheme.primary else scheme.onSurfaceVariant.copy(alpha = if (live != null) 0.9f else 0.4f)),
        )
    }
}

private val HandleHeight = 24.dp
private const val HEIGHT_STEP_DP = 48
