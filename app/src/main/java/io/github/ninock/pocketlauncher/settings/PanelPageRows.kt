package io.github.ninock.pocketlauncher.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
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
import io.github.ninock.pocketlauncher.prefs.Prefs

/** Test tag of a panel page's row in the settings: this prefix plus the page's name. */
const val PANEL_PAGE_ROW_TAG_PREFIX = "setting:panel_page:"

/**
 * Settings › Panel › Pages (L20): a note on how the pages lie, then one list item per page in the panel's order, each
 * with its switch and Move up / Move down. Google's Discover is always the last and doesn't move. A page that can't be
 * turned on now (News without a working PocketNews, Google without its panel) says what is missing; one already on can
 * still be turned off, except the only page on. [feed] and [google] are PocketNews and Google's panel as last checked.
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
    return listOf(note) + pages.order.map { page ->
        CustomCell(page.name) { shapes, highlighted ->
            val choice = choices.getValue(page)
            val on = pages.isOn(page)
            val onlyOne = on && pages.on.size == 1
            val enabled = if (on) !onlyOne else choice.canTurnOn
            val name = stringResource(page.label())
            SegmentedListItem(
                checked = on,
                onCheckedChange = { checked -> change { it.turned(page, checked) } },
                shapes = shapes,
                enabled = enabled,
                modifier = Modifier.testTag(PANEL_PAGE_ROW_TAG_PREFIX + page.name),
                colors = rowColors(highlighted),
                leadingContent = { Icon(painterResource(page.icon()), contentDescription = null) },
                supportingContent = {
                    val block = choice.blockedBy
                    Text(
                        when {
                            // Refused, Google says so even while on: it stays out of the panel until the Google app gives it.
                            block != null && (!on || block == ModeBlock.GOOGLE_REFUSED) -> blockText(page, block)
                            else -> stringResource(page.summary())
                        },
                    )
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (page != PanelPage.GOOGLE) {
                            IconButton(onClick = { change { it.moved(page, -1) } }, enabled = pages.canMove(page, -1)) {
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.settings_item_move_up, name))
                            }
                            IconButton(onClick = { change { it.moved(page, 1) } }, enabled = pages.canMove(page, 1)) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.settings_item_move_down, name))
                            }
                        }
                        Switch(checked = on, onCheckedChange = null, enabled = enabled)
                    }
                },
            ) { Text(name) }
        }
    }
}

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

private fun PanelPage.icon(): Int = when (this) {
    PanelPage.CARDS -> R.drawable.ic_dashboard
    PanelPage.NEWS -> R.drawable.ic_newspaper
    PanelPage.GOOGLE -> R.drawable.ic_search_web
}
