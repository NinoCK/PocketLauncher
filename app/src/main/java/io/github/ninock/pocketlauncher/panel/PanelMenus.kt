package io.github.ninock.pocketlauncher.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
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
import io.github.ninock.pocketlauncher.news.NewsState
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

/**
 * "Add card": the people and shortcuts cards (L14) and a widget are always offered; a built-in card that was removed,
 * and the screen-time card while the panel doesn't hold it (L16), come back here. Below them, the cards the other
 * Pocket apps offer (L13).
 */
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
        if (PanelCardKind.SCREEN_TIME in missing) {
            MenuItem(
                stringResource(R.string.panel_card_screen_time),
                painterResource(R.drawable.ic_hourglass),
                onClick = {
                    dismiss()
                    controller.addBuiltIn(PanelCardKind.SCREEN_TIME)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "add_screen_time"),
            )
        }
        MenuItem(
            stringResource(R.string.panel_card_people),
            rememberVectorPainter(Icons.Rounded.Person),
            onClick = {
                dismiss()
                controller.addContentCard(PanelCardKind.PEOPLE)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "add_people"),
        )
        MenuItem(
            stringResource(R.string.panel_card_shortcuts),
            painterResource(R.drawable.ic_apps),
            onClick = {
                dismiss()
                controller.addContentCard(PanelCardKind.SHORTCUTS)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "add_shortcuts"),
        )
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
    PocketCardChoices(controller)
}

/** L21: a card's Move to page in edit mode: the other Cards pages ([targets]: id and name), a tap moving it there. */
@Composable
fun MenuScope.MoveToPageMenu(controller: PanelController, card: PanelCard, targets: List<Pair<String, String>>, cardPages: List<String>) {
    MenuGroup {
        for ((id, name) in targets) {
            MenuItem(
                stringResource(R.string.panel_move_to_page, name),
                painterResource(R.drawable.ic_dashboard),
                onClick = {
                    dismiss()
                    controller.moveToPage(card, id, cardPages)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "move_to:" + id),
            )
        }
    }
}

/** Wide enough for the longest topic's name beside its handle and switch. */
internal val TopicsMenuWidth = 320.dp

/**
 * The News tab's topic picker: whether it shows PocketNews's own topics, then every topic with a switch and a handle to
 * drag it by. PocketNews keeps them, so while synced a change holds in both apps. The menu stays open, and each switch
 * moves once PocketNews has changed it.
 */
@Composable
fun TopicsMenu(news: NewsState, onSynced: (Boolean) -> Unit, onTopic: (String, Boolean) -> Unit, onOrder: (List<String>) -> Unit) {
    // Taller than the window in landscape.
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MenuGroup {
            SwitchRow(
                stringResource(R.string.news_topics_sync),
                news.synced,
                "topics_sync",
                leading = { Icon(painterResource(R.drawable.ic_newspaper), contentDescription = null) },
                onChange = onSynced,
            )
        }
        MenuGroup {
            ReorderColumn(
                ids = remember(news.choices) { news.choices.map { it.topic.id } },
                moveUp = stringResource(R.string.a11y_card_move_up),
                moveDown = stringResource(R.string.a11y_card_move_down),
                onReorder = onOrder,
            ) { id, reorder ->
                val choice = news.choices.firstOrNull { it.topic.id == id } ?: return@ReorderColumn
                SwitchRow(
                    choice.topic.label,
                    choice.enabled,
                    "topic_$id",
                    modifier = if (reorder.lifted) reorder.row.background(MaterialTheme.colorScheme.surfaceContainerHighest) else reorder.row,
                    leading = {
                        // A full-size target around the row's 24 dp icon.
                        Box(reorder.handle.requiredSize(48.dp), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_drag_indicator), contentDescription = null)
                        }
                    },
                    onChange = { onTopic(id, it) },
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    on: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    leading: @Composable () -> Unit,
    onChange: (Boolean) -> Unit,
) {
    val state = stringResource(if (on) R.string.settings_state_on else R.string.settings_state_off)
    MenuItem(
        label,
        icon = null,
        onClick = { onChange(!on) },
        modifier = modifier
            .testTag(MENU_ITEM_TAG_PREFIX + tag)
            .semantics {
                toggleableState = ToggleableState(on)
                stateDescription = state
            },
        leading = leading,
        trailing = { Switch(checked = on, onCheckedChange = null) },
    )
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
