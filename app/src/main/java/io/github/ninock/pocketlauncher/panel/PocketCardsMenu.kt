package io.github.ninock.pocketlauncher.panel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.pocketcards.ProviderCards
import io.github.ninock.pocketlauncher.core.pocketcards.pocketCardChoices
import io.github.ninock.pocketlauncher.home.AppIcon
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MenuGroup
import io.github.ninock.pocketlauncher.home.menu.MenuItem
import io.github.ninock.pocketlauncher.home.menu.MenuItemHeight
import io.github.ninock.pocketlauncher.home.menu.MenuRowInset
import io.github.ninock.pocketlauncher.home.menu.MenuScope
import io.github.ninock.pocketlauncher.pocketcards.PocketCardsProvider

/** Test tag of a Pocket card in "Add card": this prefix plus its app's authority, a slash and the card's id. */
const val ADD_POCKET_CARD_TAG_PREFIX = "add_pocket:"

/**
 * "Add card"'s Pocket cards (L13): one group per app that offers them, its icon and name over its cards' titles, below
 * the built-in choices and "Widget". Opening the menu asks every app for its cards once (the groups fill in as they
 * answer); a card the panel shows already is checked and can't be added twice; an app that has switched its cards off
 * or couldn't be read says so. Taller than the window allows, the groups scroll.
 */
@Composable
internal fun MenuScope.PocketCardChoices(controller: PanelController) {
    val pocket = controller.sources.pocket
    LaunchedEffect(pocket) { pocket.askAll() }
    val state by pocket.state.collectAsState()
    val panel by controller.sources.cards.collectAsState()
    val providers = state.providers?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    if (providers.isNullOrEmpty()) return
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (provider in providers) {
            key(provider.authority) {
                MenuGroup {
                    AppHeader(controller, provider)
                    when (val answer = state.cards[provider.authority]) {
                        null, ProviderCards.Loading -> Note(R.string.pocket_cards_menu_loading)
                        ProviderCards.Unreadable -> Note(R.string.pocket_cards_menu_unreadable)
                        is ProviderCards.Answered -> if (answer.cards.isEmpty()) {
                            Note(R.string.pocket_cards_menu_off)
                        } else {
                            val added = stringResource(R.string.pocket_cards_menu_added)
                            for (choice in pocketCardChoices(provider.authority, answer.cards, panel.orEmpty())) {
                                key(choice.ref.cardId) {
                                    val glyph = choice.card.icon
                                    MenuItem(
                                        choice.card.title,
                                        if (glyph != null) remember(glyph) { BitmapPainter(glyph) } else painterResource(R.drawable.ic_dashboard),
                                        onClick = {
                                            dismiss()
                                            controller.addPocketCard(choice.ref)
                                        },
                                        enabled = !choice.added,
                                        modifier = Modifier
                                            .testTag(MENU_ITEM_TAG_PREFIX + ADD_POCKET_CARD_TAG_PREFIX + choice.ref.authority + "/" + choice.ref.cardId)
                                            .then(if (choice.added) Modifier.semantics { stateDescription = added } else Modifier),
                                        trailing = if (choice.added) {
                                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.padding(end = 12.dp)) }
                                        } else {
                                            null
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A group's header: the app's icon and name, where the rows' icons and labels start. */
@Composable
private fun AppHeader(controller: PanelController, provider: PocketCardsProvider) {
    val app = remember(provider.packageName) { controller.appKeyOf(provider.packageName) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .padding(horizontal = MenuRowInset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (app != null) {
            AppIcon(app, greyed = false, modifier = Modifier.size(24.dp))
        } else {
            Icon(painterResource(R.drawable.ic_dashboard), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        }
        Text(
            provider.label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A quiet line in a group where its cards would be: loading, switched off, or couldn't be read. */
@Composable
private fun Note(text: Int) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = MenuItemHeight)
            .padding(horizontal = MenuRowInset),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
