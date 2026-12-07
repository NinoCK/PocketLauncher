package io.github.ninock.pocketlauncher.panel

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.pocketcards.PocketCardStatus
import io.github.ninock.pocketlauncher.core.pocketcards.pocketCardRef
import io.github.ninock.pocketlauncher.core.pocketcards.pocketCardStatus
import io.github.ninock.pocketlauncher.home.AppIcon
import io.github.ninock.pocketlauncher.pocketcards.LauncherPocketCard
import io.github.ninock.pocketlauncher.pocketcards.PocketCardsProvider

/**
 * A Pocket card (L13, `docs/contracts/pocket-cards.md`): a card another Pocket app offers, drawn in the panel's own
 * card style. Its header (the card's glyph, or its app's icon, with its title and subtitle) opens the card's subject in
 * its app; then up to 5 lines, each with its own tap, or the card's "empty" text; then up to 4 tonal actions, dimmed
 * and still while the card says its subject is unavailable. Every tap sends the card's own `PendingIntent` through the
 * window's action runner, which lends it the launcher's right to open an activity.
 *
 * Until its app first answers it shows a quiet placeholder under the app's name; when the app's "Show cards in
 * PocketLauncher" is off it says so, with a way into the app; when the app or the card has gone, "No longer available"
 * with Remove; when the app couldn't be read (and never answered before), "Couldn't load". A failed later call leaves
 * the last answer showing. Its app is asked for its cards, and watched for changes, only while [active].
 */
@Composable
internal fun PocketCard(
    controller: PanelController,
    card: PanelCard,
    active: Boolean,
    onLongPress: (PanelCard, LayoutCoordinates) -> Unit,
    moves: List<CustomAccessibilityAction>,
) {
    val pocket = controller.sources.pocket
    val ref = remember(card) { pocketCardRef(card) }
    if (ref != null) ConnectWhileShown(active, ref.authority, { pocket.watch(ref.authority) }, { pocket.unwatch(ref.authority) })
    val state by pocket.state.collectAsStateWithLifecycle()
    val provider = ref?.let { state.provider(it.authority) }
    val status = pocketCardStatus(ref, state.authorities, ref?.let { state.cards[it.authority] })
    PanelCardFrame(card, onLongPress, moves) {
        Column(Modifier.padding(CardPadding)) {
            when (status) {
                is PocketCardStatus.Shown -> Shown(controller, status.card, provider)
                PocketCardStatus.Loading -> {
                    AppHeading(controller, provider)
                    Placeholder()
                }
                PocketCardStatus.SwitchedOff -> {
                    AppHeading(controller, provider)
                    val name = provider?.label.orEmpty()
                    Detail(stringResource(R.string.pocket_card_off, name))
                    val app = remember(provider?.packageName) { provider?.let { controller.appKeyOf(it.packageName) } }
                    if (app != null) {
                        Spacer(Modifier.height(12.dp))
                        FilledTonalButton(onClick = { controller.run(Action.LaunchApp(app), R.string.launch_failed) }) {
                            Text(stringResource(R.string.pocket_card_open_app, name))
                        }
                    }
                }
                PocketCardStatus.Gone -> {
                    AppHeading(controller, provider)
                    Text(stringResource(R.string.pocket_card_gone), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    Detail(if (provider != null) stringResource(R.string.pocket_card_gone_text, provider.label) else stringResource(R.string.pocket_card_app_gone))
                    if (controller.state.allows(HomeAction.PANEL_REMOVE)) {
                        Spacer(Modifier.height(12.dp))
                        FilledTonalButton(onClick = { controller.remove(card) }) { Text(stringResource(R.string.menu_remove)) }
                    }
                }
                PocketCardStatus.Unreadable -> {
                    AppHeading(controller, provider)
                    Detail(stringResource(R.string.pocket_card_unreadable))
                }
            }
        }
    }
}

/** A card [shown] as its app last answered: its header, its lines (or its empty text) and its actions. */
@Composable
private fun Shown(controller: PanelController, shown: LauncherPocketCard, provider: PocketCardsProvider?) {
    val openIn = stringResource(R.string.pocket_card_open_in, provider?.label.orEmpty())
    val intent = shown.intent
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(MaterialTheme.shapes.medium)
            .then(if (intent != null) Modifier.clickable(onClickLabel = openIn) { controller.run(Action.SendPendingIntent(intent)) } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val icon = shown.icon
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        } else {
            ProviderIcon(controller, provider)
        }
        Column(Modifier.weight(1f)) {
            Text(shown.title, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
            shown.subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (shown.lines.isEmpty()) {
        shown.empty?.let { Detail(it) }
    } else {
        Spacer(Modifier.height(4.dp))
        for (line in shown.lines) {
            val lineIntent = line.intent
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .then(if (lineIntent != null) Modifier.clickable { controller.run(Action.SendPendingIntent(lineIntent)) } else Modifier)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                line.icon?.let { Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(line.text, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    line.secondary?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                line.image?.let { Thumbnail(it) }
            }
        }
    }
    if (shown.actions.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (action in shown.actions) {
                FilledTonalButton(
                    onClick = { controller.run(Action.SendPendingIntent(action.intent)) },
                    enabled = shown.available,
                    contentPadding = if (action.icon != null) ButtonDefaults.ButtonWithIconContentPadding else ButtonDefaults.ContentPadding,
                ) {
                    action.icon?.let {
                        Icon(it, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    }
                    Text(action.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A line's trailing thumbnail, cropped to a rounded square. */
@Composable
private fun Thumbnail(image: ImageBitmap) {
    Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.medium))
}

/** The heading of a card that shows no answer: its app's icon and name, or a plain "Pocket card" once the app is gone. */
@Composable
private fun AppHeading(controller: PanelController, provider: PocketCardsProvider?) {
    Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ProviderIcon(controller, provider)
        Text(
            provider?.label ?: stringResource(R.string.pocket_card_name),
            style = MaterialTheme.typography.titleMediumEmphasized,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The icon of the card's app, untinted; the panel's card glyph, tinted, when the app has none to show. */
@Composable
private fun ProviderIcon(controller: PanelController, provider: PocketCardsProvider?) {
    val app = remember(provider?.packageName) { provider?.let { controller.appKeyOf(it.packageName) } }
    if (app != null) {
        AppIcon(app, greyed = false, modifier = Modifier.size(24.dp))
    } else {
        Icon(painterResource(R.drawable.ic_dashboard), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
    }
}

/** A card's quiet text under its heading. */
@Composable
private fun Detail(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/** While the card's app hasn't answered yet: two still, soft lines where its rows will be (no motion: the panel is calm). */
@Composable
private fun Placeholder() {
    val loading = stringResource(R.string.pocket_card_loading)
    val color = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .semantics { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (fraction in PlaceholderWidths) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(12.dp))
                Box(Modifier.fillMaxWidth(fraction).height(14.dp).clip(CircleShape).background(color))
            }
        }
    }
}

private val PlaceholderWidths = listOf(0.8f, 0.55f)
