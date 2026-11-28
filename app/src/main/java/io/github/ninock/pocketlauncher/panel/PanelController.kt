package io.github.ninock.pocketlauncher.panel

import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Rect
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.core.news.Headline
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.panel.addBuiltInCard
import io.github.ninock.pocketlauncher.core.panel.missingBuiltIns
import io.github.ninock.pocketlauncher.core.panel.movePanelCard
import io.github.ninock.pocketlauncher.core.panel.removePanelCard
import io.github.ninock.pocketlauncher.core.panel.setPanelCardHeight
import io.github.ninock.pocketlauncher.core.panel.undoPanelRemoval
import io.github.ninock.pocketlauncher.data.PanelEditResult
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.PickerTarget
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import io.github.ninock.pocketlauncher.news.RefreshAsked
import io.github.ninock.pocketlauncher.widgets.WidgetController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * What the left panel's cards and headlines do (spec §5.4), in one place: card management (reorder, height, remove
 * with Undo, Add card), the card and headline menus (B's in-tree [MenuRequest]), and the actions cards and headlines
 * run, all through the window's one [ActionRunner]. Every card change goes through [HomeViewModel.editor]'s single
 * writer; a refusal says "Couldn't save the change". A removed widget card keeps its widget id while its Undo is offered
 * (the orphan sweep spares it meanwhile), through the same [HomeController.offerUndo] home's removals use.
 */
@Stable
class PanelController(
    val state: HomeState,
    private val vm: HomeViewModel,
    private val home: HomeController,
    private val runner: ActionRunner,
    private val scope: CoroutineScope,
) {
    val sources: PanelSources get() = vm.panel

    /** The shared widget host and add flow, for widget cards. */
    val widgets: WidgetController get() = vm.widgets

    /** Runs [action]; [failed] is said when it couldn't be carried out. */
    fun run(action: Action, failed: Int = R.string.panel_action_failed) {
        if (!runner.run(action)) vm.say(failed)
    }

    /** Shows [message] in home's snackbar. */
    fun say(message: Int) = vm.say(message)

    // Cards.

    /** Moves card [id] to index [to] (a long-press drag let go there); false when it wasn't saved. */
    suspend fun move(id: String, to: Int): Boolean = when (vm.editor.editPanel { movePanelCard(it, id, to) }) {
        is PanelEditResult.Saved, is PanelEditResult.Unchanged -> true
        is PanelEditResult.Refused -> {
            vm.say(R.string.home_save_failed)
            false
        }
        is PanelEditResult.NotPossible -> false
    }

    /** Gives widget card [id] the height [heightDp] (its handle let go); false when it wasn't saved. */
    suspend fun setHeight(id: String, heightDp: Int): Boolean = when (vm.editor.editPanel { setPanelCardHeight(it, id, heightDp) }) {
        is PanelEditResult.Saved, is PanelEditResult.Unchanged -> true
        is PanelEditResult.Refused -> {
            vm.say(R.string.home_save_failed)
            false
        }
        is PanelEditResult.NotPossible -> false
    }

    /**
     * Removes [card] and offers Undo, which puts it back where it was. A widget card's widget stays bound until the
     * offer is decided, and is freed only if it didn't come back.
     */
    fun remove(card: PanelCard) {
        scope.launch {
            when (val result = vm.editor.editPanel(undoable = true) { removePanelCard(it, card.id) }) {
                is PanelEditResult.Saved -> home.offerUndo(
                    R.string.panel_card_removed,
                    undo = {
                        val undone = vm.editor.editPanel { current -> undoPanelRemoval(result.before, result.cards, current) }
                        if (undone is PanelEditResult.Refused) vm.say(R.string.home_save_failed)
                    },
                    decided = { vm.editor.releasePanelWidgets(result.before, result.cards) },
                )
                is PanelEditResult.Refused -> vm.say(R.string.home_save_failed)
                is PanelEditResult.NotPossible, is PanelEditResult.Unchanged -> Unit
            }
        }
    }

    /**
     * "Add card": the widget picker, adding a widget card at the end (spec §5.4). When a built-in card (media,
     * calendar) was removed, a small menu at [anchor] offers it back beside "Widget".
     */
    fun addCard(anchor: Rect?) {
        val missing = missingBuiltIns(sources.cards.value.orEmpty())
        if (missing.isEmpty() || anchor == null) {
            addWidgetCard()
            return
        }
        state.openMenu(MenuRequest(anchor, tag = PANEL_ADD_MENU_TAG) { AddCardMenu(this@PanelController, missing) })
    }

    /** The widget picker, its target a new panel card at the end; a tap there adds it through the add flow. */
    fun addWidgetCard() = state.openWidgetPicker(PickerTarget.PanelCard(null))

    /** Adds the built-in card [kind] at the end. */
    fun addBuiltIn(kind: PanelCardKind) {
        scope.launch {
            val result = vm.editor.editPanel { addBuiltInCard(it, kind) { UUID.randomUUID().toString() } }
            if (result is PanelEditResult.Refused) vm.say(R.string.home_save_failed)
        }
    }

    /** [card]'s menu at [anchor] (its bounds, root pixels): Remove, and Reconfigure for a widget that allows it. */
    fun cardMenu(card: PanelCard, anchor: Rect): MenuRequest = MenuRequest(anchor, tag = PANEL_CARD_MENU_TAG) { CardMenu(this@PanelController, card) }

    /** Opens widget card [card]'s configure screen again. */
    fun reconfigure(card: PanelCard) {
        val id = card.widgetId ?: return
        vm.widgets.reconfigure(id)
    }

    // Headlines.

    fun openArticle(packageName: String, headline: Headline) =
        run(Action.OpenArticle(packageName, headline.id, headline.link), R.string.news_open_failed)

    fun share(headline: Headline) = run(Action.Share(headline.link, headline.title), R.string.news_share_failed)

    /** Saves [headline] for later in PocketNews, and says how it went. */
    fun save(headline: Headline) {
        scope.launch { vm.say(if (sources.news.save(headline)) R.string.news_saved else R.string.news_save_failed) }
    }

    /** Pull to refresh; says so when PocketNews's headlines were fresh already, or when it couldn't be asked. */
    suspend fun pullToRefresh() {
        when (sources.news.pullToRefresh()) {
            RefreshAsked.STARTED -> Unit
            RefreshAsked.UP_TO_DATE -> vm.say(R.string.news_up_to_date)
            RefreshAsked.UNAVAILABLE -> vm.say(R.string.news_refresh_failed)
        }
    }

    /** A headline's long-press menu at [anchor]: Save for later, and Share. */
    fun headlineMenu(headline: Headline, anchor: Rect): MenuRequest =
        MenuRequest(anchor, tag = PANEL_HEADLINE_MENU_TAG) { HeadlineMenu(this@PanelController, headline) }

    companion object {
        const val PANEL_CARD_MENU_TAG = "panel_card_menu"
        const val PANEL_ADD_MENU_TAG = "panel_add_menu"
        const val PANEL_HEADLINE_MENU_TAG = "panel_headline_menu"
    }
}
