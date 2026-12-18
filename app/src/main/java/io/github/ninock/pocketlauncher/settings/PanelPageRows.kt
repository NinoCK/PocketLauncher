package io.github.ninock.pocketlauncher.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.panel.GoogleCheck
import io.github.ninock.pocketlauncher.core.panel.ModeBlock
import io.github.ninock.pocketlauncher.core.panel.PanelPage
import io.github.ninock.pocketlauncher.core.panel.PanelPages
import io.github.ninock.pocketlauncher.core.panel.panelPageChoices
import io.github.ninock.pocketlauncher.feed.GoogleFeedClient
import io.github.ninock.pocketlauncher.news.FeedCheck
import io.github.ninock.pocketlauncher.panel.panelPageName
import io.github.ninock.pocketlauncher.prefs.Prefs
import java.util.UUID

/** Test tag of a panel page's row in the settings: this prefix plus the page's id (`google` for Google's Discover). */
const val PANEL_PAGE_ROW_TAG_PREFIX = "setting:panel_page:"

/** Test tag of a page's Remove in the settings: this prefix plus the page's id. */
const val PANEL_PAGE_REMOVE_TAG_PREFIX = "setting:panel_page_remove:"

/** Test tag of "Add a Cards page" and "Add a News page": this prefix plus the kind's name (CARDS, NEWS). */
const val PANEL_PAGE_ADD_TAG_PREFIX = "setting:panel_page_add:"

/**
 * Settings › Panel › Pages (L20, L21): a note on how the pages lie, then one list item per page in the panel's order,
 * each with Move up / Move down and Remove (never the only page); then Google's Discover, a switch, always the last
 * page; then "Add a Cards page" and "Add a News page" (up to the most a panel can have). A News page can be added only
 * while PocketNews works, Google's Discover turned on only while the Google app gives its panel (L21: Google app 17.82
 * and later refuses it); otherwise their rows say what is missing. [feed] and [google] are PocketNews and Google's Discover as last checked.
 */
@Composable
internal fun panelPageCells(feed: FeedCheck?, google: GoogleCheck?): List<CustomCell> {
    val vm = LocalSettingsViewModel.current
    val stored = rememberStored(Prefs.PanelPages) ?: return emptyList()
    val legacy = rememberStored(Prefs.PanelMode)
    val pages = remember(stored, legacy) { PanelPages.decode(stored, legacy) }
    val refused by GoogleFeedClient.overlayRefused.collectAsState()
    val choices = panelPageChoices(feed?.status, google?.status, refused).associateBy { it.page }
    val note = CustomCell("note") { shapes, highlighted ->
        SegmentedListItem(
            shapes = shapes,
            colors = rowColors(highlighted),
            supportingContent = { Text(stringResource(R.string.settings_panel_pages_note)) },
        ) { Text(stringResource(R.string.settings_panel_pages)) }
    }
    // Every change starts from what is stored now, the old mode's pages while nothing is.
    fun change(edit: (PanelPages) -> PanelPages) = vm.update(Prefs.PanelPages) { edit(PanelPages.decode(it, legacy)).encode() }
    val rows = pages.pages.map { page ->
        CustomCell(page.id) { shapes, highlighted ->
            val name = panelPageName(page, pages)
            val block = choices.getValue(page.kind).blockedBy
            SegmentedListItem(
                shapes = shapes,
                modifier = Modifier.testTag(PANEL_PAGE_ROW_TAG_PREFIX + page.id),
                colors = rowColors(highlighted),
                leadingContent = { Icon(painterResource(page.kind.icon()), contentDescription = null) },
                supportingContent = { Text(if (block != null) blockText(page.kind, block) else stringResource(page.kind.summary())) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { change { it.moved(page.id, -1) } }, enabled = pages.canMove(page.id, -1)) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.settings_item_move_up, name))
                        }
                        IconButton(onClick = { change { it.moved(page.id, 1) } }, enabled = pages.canMove(page.id, 1)) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.settings_item_move_down, name))
                        }
                        IconButton(
                            onClick = { change { it.removed(page.id) } },
                            enabled = pages.canRemove(page.id),
                            modifier = Modifier.testTag(PANEL_PAGE_REMOVE_TAG_PREFIX + page.id),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.settings_panel_page_remove, name))
                        }
                    }
                },
            ) { Text(name) }
        }
    }
    val googleRow = CustomCell(PanelPage.GOOGLE.name) { shapes, highlighted ->
        val choice = choices.getValue(PanelPage.GOOGLE)
        val on = pages.google
        val enabled = if (on) pages.pages.isNotEmpty() else choice.canTurnOn
        val block = choice.blockedBy
        SegmentedListItem(
            checked = on,
            onCheckedChange = { checked -> change { it.withGoogle(checked) } },
            shapes = shapes,
            enabled = enabled,
            modifier = Modifier.testTag(PANEL_PAGE_ROW_TAG_PREFIX + "google"),
            colors = rowColors(highlighted),
            leadingContent = { Icon(painterResource(PanelPage.GOOGLE.icon()), contentDescription = null) },
            supportingContent = {
                // Refused, it says so even while on: it stays out of the panel until the Google app gives it again.
                Text(if (block != null && (!on || block == ModeBlock.GOOGLE_REFUSED)) blockText(PanelPage.GOOGLE, block) else stringResource(PanelPage.GOOGLE.summary()))
            },
            trailingContent = { Switch(checked = on, onCheckedChange = null, enabled = enabled) },
        ) { Text(stringResource(PanelPage.GOOGLE.label())) }
    }
    val adds = listOf(PanelPage.CARDS, PanelPage.NEWS).map { kind ->
        CustomCell("add_" + kind.name) { shapes, highlighted ->
            val block = choices.getValue(kind).blockedBy
            SegmentedListItem(
                onClick = { change { it.added(kind, newPageId()) } },
                enabled = pages.canAdd && block == null,
                shapes = shapes,
                modifier = Modifier.testTag(PANEL_PAGE_ADD_TAG_PREFIX + kind.name),
                colors = rowColors(highlighted),
                leadingContent = { Icon(Icons.Rounded.Add, contentDescription = null) },
                supportingContent = {
                    Text(
                        when {
                            !pages.canAdd -> stringResource(R.string.settings_panel_pages_full)
                            block != null -> blockText(kind, block)
                            else -> stringResource(kind.addSummary())
                        },
                    )
                },
            ) { Text(stringResource(kind.addLabel())) }
        }
    }
    return listOf(note) + rows + googleRow + adds
}

/** A new page's id: short, and as good as unique. */
private fun newPageId(): String = UUID.randomUUID().toString().replace("-", "").take(10)

@Composable
private fun blockText(page: PanelPage, block: ModeBlock): String = stringResource(
    when (block) {
        ModeBlock.INSTALL_POCKETNEWS -> R.string.settings_panel_install_pocketnews
        ModeBlock.UPDATE_POCKETNEWS -> R.string.settings_panel_update_pocketnews
        ModeBlock.REINSTALL_LAUNCHER -> R.string.settings_panel_reinstall_launcher
        ModeBlock.CHECKING -> if (page == PanelPage.GOOGLE) R.string.settings_panel_checking_google else R.string.settings_panel_checking
        ModeBlock.INSTALL_GOOGLE_APP -> R.string.settings_panel_install_google_app
        ModeBlock.INSTALL_FEED_BRIDGE -> R.string.settings_panel_install_feed_bridge
        ModeBlock.GOOGLE_REFUSED -> R.string.settings_panel_google_refused
    },
)

private fun PanelPage.label(): Int = when (this) {
    PanelPage.CARDS -> R.string.settings_panel_page_cards
    PanelPage.NEWS -> R.string.settings_panel_page_news
    PanelPage.GOOGLE -> R.string.settings_panel_page_google
}

private fun PanelPage.summary(): Int = when (this) {
    PanelPage.CARDS -> R.string.settings_panel_page_cards_summary
    PanelPage.NEWS -> R.string.settings_panel_page_news_summary
    PanelPage.GOOGLE -> R.string.settings_panel_page_google_summary
}

private fun PanelPage.addLabel(): Int = when (this) {
    PanelPage.NEWS -> R.string.settings_panel_add_news_page
    else -> R.string.settings_panel_add_cards_page
}

private fun PanelPage.addSummary(): Int = when (this) {
    PanelPage.NEWS -> R.string.settings_panel_add_news_page_summary
    else -> R.string.settings_panel_add_cards_page_summary
}

private fun PanelPage.icon(): Int = when (this) {
    PanelPage.CARDS -> R.drawable.ic_dashboard
    PanelPage.NEWS -> R.drawable.ic_newspaper
    PanelPage.GOOGLE -> R.drawable.ic_search_web
}
