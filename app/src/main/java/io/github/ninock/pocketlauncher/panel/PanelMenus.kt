package io.github.ninock.pocketlauncher.panel

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.news.Headline
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuFacts
import io.github.ninock.pocketlauncher.core.widgets.widgetMenuRows
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MenuGroup
import io.github.ninock.pocketlauncher.home.menu.MenuItem
import io.github.ninock.pocketlauncher.home.menu.MenuScope
import io.github.ninock.pocketlauncher.home.widget.WidgetMenuRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A card's long-press menu. A widget card has a home widget's rows (I4, `:core`'s [widgetMenuRows]): Resize (its
 * height; its width is the panel's), Padding, Reconfigure when the provider allows it, and Remove (with Undo). A
 * built-in card has Remove. While home is locked only Reconfigure is left.
 */
@Composable
fun MenuScope.CardMenu(controller: PanelController, card: PanelCard) {
    val host = controller.widgets.host
    val widgetId = card.widgetId?.takeIf { card.kind == PanelCardKind.WIDGET }
    val info by produceState(widgetId?.let { host.cachedInfo(it) }, widgetId) {
        if (widgetId != null) value = withContext(Dispatchers.IO) { host.info(widgetId) }
    }
    if (card.kind != PanelCardKind.WIDGET) {
        if (!controller.state.allows(HomeAction.PANEL_REMOVE)) return
        MenuGroup {
            MenuItem(
                stringResource(R.string.menu_remove),
                rememberVectorPainter(Icons.Rounded.Close),
                onClick = {
                    dismiss()
                    controller.remove(card)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "remove"),
            )
        }
        return
    }
    val provider = info
    val rows = widgetMenuRows(
        WidgetMenuFacts(
            bound = provider != null,
            // In edit mode every widget card shows its height bar, so the menu needs no Resize.
            resizable = provider != null && !controller.editing && controller.heights(provider, card.padding) != null,
            reconfigurable = provider != null && host.canReconfigure(provider),
            locked = controller.state.locked,
        ),
    )
    // The card's Padding as stored now, so the switch shows what was saved (I fix wave), not what was tapped.
    val cards by controller.sources.cards.collectAsState()
    WidgetMenuRows(
        rows,
        padding = cards?.firstOrNull { it.id == card.id }?.padding ?: card.padding,
        onResize = {
            dismiss()
            controller.startResize(card)
        },
        onPadding = { on -> controller.setPadding(card, on) },
        onReconfigure = {
            dismiss()
            controller.reconfigure(card)
        },
        onRemove = {
            dismiss()
            controller.remove(card)
        },
    )
}

/** "Add card" when a built-in card was removed: those back, or a widget. */
@Composable
fun MenuScope.AddCardMenu(controller: PanelController, missing: List<PanelCardKind>) {
    MenuGroup {
        if (PanelCardKind.MEDIA in missing) {
            MenuItem(
                stringResource(R.string.panel_card_media),
                painterResource(R.drawable.ic_music_note),
                onClick = {
                    dismiss()
                    controller.addBuiltIn(PanelCardKind.MEDIA)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "add_media"),
            )
        }
        if (PanelCardKind.CALENDAR in missing) {
            MenuItem(
                stringResource(R.string.panel_card_calendar),
                rememberVectorPainter(Icons.Rounded.DateRange),
                onClick = {
                    dismiss()
                    controller.addBuiltIn(PanelCardKind.CALENDAR)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "add_calendar"),
            )
        }
        MenuItem(
            stringResource(R.string.panel_card_widget),
            painterResource(R.drawable.ic_widgets),
            onClick = {
                dismiss()
                controller.addWidgetCard()
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "add_widget"),
        )
    }
}

/**
 * The News tab's topic picker: every topic PocketNews has, in its order, with a switch. It is PocketNews's own setting,
 * so the choice holds in both apps. The menu stays open, and each switch moves once PocketNews has changed it.
 */
@Composable
fun MenuScope.TopicsMenu(controller: PanelController) {
    val news by controller.sources.news.state.collectAsState()
    val onLabel = stringResource(R.string.settings_state_on)
    val offLabel = stringResource(R.string.settings_state_off)
    // Nine rows: taller than the window in landscape.
    MenuGroup(Modifier.verticalScroll(rememberScrollState())) {
        for (choice in news.choices) {
            val on = choice.enabled
            MenuItem(
                choice.topic.label,
                icon = null,
                onClick = { controller.setTopic(choice.topic.id, !on) },
                modifier = Modifier
                    .testTag(MENU_ITEM_TAG_PREFIX + "topic_" + choice.topic.id)
                    .semantics {
                        toggleableState = ToggleableState(on)
                        stateDescription = if (on) onLabel else offLabel
                    },
                trailing = { Switch(checked = on, onCheckedChange = null) },
            )
        }
    }
}

/** A headline's long-press menu (spec §5.4): Save for later (in PocketNews), and Share its link. */
@Composable
fun MenuScope.HeadlineMenu(controller: PanelController, headline: Headline) {
    MenuGroup {
        MenuItem(
            stringResource(R.string.news_save),
            painterResource(R.drawable.ic_bookmark_add),
            onClick = {
                dismiss()
                controller.save(headline)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "save"),
        )
        MenuItem(
            stringResource(R.string.news_share),
            rememberVectorPainter(Icons.Rounded.Share),
            onClick = {
                dismiss()
                controller.share(headline)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "share"),
        )
    }
}
