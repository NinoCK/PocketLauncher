package io.github.ninock.pocketlauncher.panel

import android.appwidget.AppWidgetProviderInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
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
import io.github.ninock.pocketlauncher.core.panel.PANEL_CARD_MAX_HEIGHT_DP
import io.github.ninock.pocketlauncher.core.panel.PANEL_CARD_MIN_HEIGHT_DP
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.clampCardHeight
import io.github.ninock.pocketlauncher.home.widget.RegisteredView
import io.github.ninock.pocketlauncher.home.widget.WidgetPlaceholder
import io.github.ninock.pocketlauncher.widgets.LauncherWidgetHostView
import io.github.ninock.pocketlauncher.widgets.WidgetController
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
 * tall as it would be on home), within [PANEL_CARD_MIN_HEIGHT_DP]..[PANEL_CARD_MAX_HEIGHT_DP].
 *
 * The handle follows the finger, and the new height is written once, on release; meanwhile the widget keeps its laid
 * out size (shown clipped, or with room below), so its provider hears one new size, not one per frame. A long press on
 * the widget (its view reports it) opens the card's menu and arms the list's drag. A widget whose id isn't bound any
 * more shows a placeholder, still long-pressed for Remove.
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
            WidgetPlaceholder(stringResource(R.string.panel_card_widget), unavailable = true, modifier = Modifier.fillMaxWidth().height(PANEL_CARD_MIN_HEIGHT_DP.dp))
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
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val defaultHeight = remember(info) { defaultCardHeightDp(controller.widgets, info) }
    val stored = card.heightDp ?: defaultHeight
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
    PanelCardFrame(card, onLongPress, moves, modifier = Modifier.onPlaced { frame[0] = it }, longPress = false) {
        Box(Modifier.fillMaxWidth().height((live ?: stored.toFloat()).dp).clipToBounds()) {
            RegisteredView(
                registry = host.registry,
                widgetId = widgetId,
                create = { host.view(widgetId, info) },
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(Alignment.Top, unbounded = true)
                    .height(stored.dp),
                onRelease = { view -> view.listener = null },
                update = { view ->
                    view.listener = listener
                    view.blockContent = false
                },
            )
        }
        val handleLabel = stringResource(R.string.a11y_card_height)
        val tallerLabel = stringResource(R.string.a11y_card_taller)
        val shorterLabel = stringResource(R.string.a11y_card_shorter)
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
                            scope.launch { controller.setHeight(card.id, stored + HEIGHT_STEP_DP) }
                            true
                        },
                        CustomAccessibilityAction(shorterLabel) {
                            scope.launch { controller.setHeight(card.id, stored - HEIGHT_STEP_DP) }
                            true
                        },
                    )
                }
                .pointerInput(card.id, stored) {
                    detectVerticalDragGestures(
                        onDragStart = { live = stored.toFloat() },
                        onDragEnd = {
                            val height = clampCardHeight((live ?: stored.toFloat()).roundToInt())
                            scope.launch {
                                controller.setHeight(card.id, height)
                                live = null
                            }
                        },
                        onDragCancel = { live = null },
                        onVerticalDrag = { change, dy ->
                            change.consume()
                            val next = (live ?: stored.toFloat()) + with(density) { dy.toDp().value }
                            live = next.coerceIn(PANEL_CARD_MIN_HEIGHT_DP.toFloat(), PANEL_CARD_MAX_HEIGHT_DP.toFloat())
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(width = 32.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (live != null) 0.9f else 0.4f)),
            )
        }
    }
}

/** A widget card's height before the user sets one: the widget's height on home ([WidgetController.spansFor]). */
private fun defaultCardHeightDp(widgets: WidgetController, info: AppWidgetProviderInfo): Int {
    val spans = widgets.spansFor(widgets.host.sizeSpecOf(info))
    return clampCardHeight((spans.span.h * widgets.cellSizeNow().heightDp).roundToInt())
}

private val HandleHeight = 24.dp
private const val HEIGHT_STEP_DP = 48
