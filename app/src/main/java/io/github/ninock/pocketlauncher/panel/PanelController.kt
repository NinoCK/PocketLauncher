package io.github.ninock.pocketlauncher.panel

import android.appwidget.AppWidgetProviderInfo
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.apps.AppShortcut
import io.github.ninock.pocketlauncher.apps.CatalogState
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.news.Headline
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.panel.PanelShortcut
import io.github.ninock.pocketlauncher.core.panel.Person
import io.github.ninock.pocketlauncher.core.panel.addBuiltInCard
import io.github.ninock.pocketlauncher.core.panel.addContentCard
import io.github.ninock.pocketlauncher.core.panel.missingCards
import io.github.ninock.pocketlauncher.core.panel.moveCardToPage
import io.github.ninock.pocketlauncher.core.panel.moveCardWithinPage
import io.github.ninock.pocketlauncher.core.panel.putCardOnPage
import io.github.ninock.pocketlauncher.core.panel.removePanelCard
import io.github.ninock.pocketlauncher.core.panel.setPanelCardHeight
import io.github.ninock.pocketlauncher.core.panel.setPanelCardPadding
import io.github.ninock.pocketlauncher.core.panel.undoPanelRemoval
import io.github.ninock.pocketlauncher.core.pocketcards.PocketCardRef
import io.github.ninock.pocketlauncher.core.pocketcards.addPocketCard
import io.github.ninock.pocketlauncher.core.widgets.WIDGET_CELL_PADDING_DP
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuFacts
import io.github.ninock.pocketlauncher.core.widgets.panelCardHeights
import io.github.ninock.pocketlauncher.core.widgets.widgetMenuRows
import io.github.ninock.pocketlauncher.data.PanelEditResult
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.PickerTarget
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import io.github.ninock.pocketlauncher.news.NewsSource
import io.github.ninock.pocketlauncher.news.RefreshAsked
import io.github.ninock.pocketlauncher.widgets.WidgetController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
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

    /** L21: opens Google's Discover screen (the panel arrived on its page); false, said, when it couldn't. */
    fun openGoogleDiscover(): Boolean {
        val opened = runner.run(Action.OpenGoogleDiscover)
        if (!opened) vm.say(R.string.panel_google_open_failed)
        return opened
    }

    // Cards.

    /**
     * Moves card [id] to index [to] among the cards of its Cards page (a long-press drag let go there; L21: the other
     * pages' cards stay where they are). [cardPages] are the Cards pages' ids in order. False when it wasn't saved.
     */
    suspend fun move(id: String, to: Int, cardPages: List<String>): Boolean {
        if (!allowed(HomeAction.PANEL_REORDER)) return false
        return when (vm.editor.editPanel { moveCardWithinPage(it, id, to, cardPages) }) {
            is PanelEditResult.Saved, is PanelEditResult.Unchanged -> true
            is PanelEditResult.Refused -> {
                vm.say(R.string.home_save_failed)
                false
            }
            is PanelEditResult.NotPossible -> false
        }
    }

    /** Gives widget card [id] the height [heightDp] (its handle let go); false when it wasn't saved. */
    suspend fun setHeight(id: String, heightDp: Int): Boolean {
        if (!allowed(HomeAction.PANEL_RESIZE)) return false
        return when (vm.editor.editPanel { setPanelCardHeight(it, id, heightDp) }) {
            is PanelEditResult.Saved, is PanelEditResult.Unchanged -> true
            is PanelEditResult.Refused -> {
                vm.say(R.string.home_save_failed)
                false
            }
            is PanelEditResult.NotPossible -> false
        }
    }

    /**
     * The widget card showing its height handle for a resize (its menu's Resize, I4), or null. The handle is there for
     * every resizable widget card; in this mode it stands out, with the card outlined, until it is let go. Kept in
     * [HomeState.panelResize], so turning the lock on ends it with everything else that changes the layout.
     */
    val resizing: String? get() = state.panelResize

    /** The card menu's Resize: [card]'s height handle stands out until a resize is let go. */
    fun startResize(card: PanelCard) {
        if (allowed(HomeAction.PANEL_RESIZE)) state.startPanelResize(card.id)
    }

    fun stopResize() = state.stopPanelResize()

    /** True while the Cards tab is in its edit mode ([HomeState.panelEditing]). */
    val editing: Boolean get() = state.panelEditing

    /** A long press on a card, or Edit: the panel's edit mode comes in; while home is locked, the "locked" message. */
    fun startEdit() {
        if (allowed(HomeAction.PANEL_REORDER)) state.startPanelEdit()
    }

    fun stopEdit() = state.stopPanelEdit()

    /**
     * The heights widget card [info]'s widget may have, in dp, with its Padding counted (`:core`'s [panelCardHeights]);
     * null when its provider can't be resized vertically.
     */
    fun heights(info: AppWidgetProviderInfo, padding: Boolean): IntRange? =
        panelCardHeights(widgets.host.sizeSpecOf(info), if (padding) WIDGET_CELL_PADDING_DP else 0f)

    /** The card menu's Padding (I4): widget card [card]'s widget inset in the card, or edge to edge. */
    fun setPadding(card: PanelCard, padding: Boolean) {
        if (!allowed(HomeAction.WIDGET_PADDING)) return
        scope.launch {
            val result = vm.editor.editPanel { setPanelCardPadding(it, card.id, padding) }
            if (result is PanelEditResult.Refused) vm.say(R.string.home_save_failed)
        }
    }

    /**
     * Removes [card] and offers Undo, which puts it back where it was. A widget card's widget stays bound until the
     * offer is decided, and is freed only if it didn't come back.
     */
    fun remove(card: PanelCard) {
        if (!allowed(HomeAction.PANEL_REMOVE)) return
        scope.launch {
            when (val result = vm.editor.editPanel(undoable = true) { removePanelCard(it, card.id) }) {
                is PanelEditResult.Saved -> home.offerUndo(
                    R.string.panel_card_removed,
                    undo = {
                        val undone = vm.editor.editPanel { current -> undoPanelRemoval(result.before, result.cards, current) }
                        if (undone is PanelEditResult.Refused) vm.say(R.string.home_save_failed)
                    },
                    decided = {
                        vm.editor.releasePanelWidgets(result.before, result.cards)
                        sources.releasePhotos(result.before)
                    },
                )
                is PanelEditResult.Refused -> vm.say(R.string.home_save_failed)
                is PanelEditResult.NotPossible, is PanelEditResult.Unchanged -> Unit
            }
        }
    }

    /**
     * L21: moves [card] onto the Cards page [pageId], after its last card; [cardPages] are the Cards pages' ids in
     * order. Says so when it couldn't be saved.
     */
    fun moveToPage(card: PanelCard, pageId: String, cardPages: List<String>) {
        if (!allowed(HomeAction.PANEL_REORDER)) return
        scope.launch {
            when (vm.editor.editPanel { moveCardToPage(it, card.id, pageId, cardPages) }) {
                is PanelEditResult.Saved -> vm.say(R.string.panel_card_moved)
                is PanelEditResult.Refused -> vm.say(R.string.home_save_failed)
                is PanelEditResult.NotPossible, is PanelEditResult.Unchanged -> Unit
            }
        }
    }

    /**
     * L21: edit mode's Move to page for [card] at [anchor]: the other Cards pages ([targets], each its id and name), one
     * tap moving it there. [cardPages] are all the Cards pages' ids in order.
     */
    fun moveToPageMenu(card: PanelCard, anchor: Rect, targets: List<Pair<String, String>>, cardPages: List<String>): MenuRequest =
        MenuRequest(anchor, tag = PANEL_MOVE_MENU_TAG) { MoveToPageMenu(this@PanelController, card, targets, cardPages) }

    /**
     * L21: the Cards page the last "Add card" was opened on: what it adds goes there (null: the first Cards page). Set
     * by [addCard], read by the adds its menu starts.
     */
    private var addTarget: String? = null

    /**
     * "Add card" on the Cards page [pageId]: a small menu at [anchor] with Widget (the widget picker, adding a widget
     * card at the end, spec §5.4), the people and shortcuts cards (L14), the optional screen-time card while the panel
     * doesn't hold it (L16), and any built-in card (media, calendar) that was removed; below them, the cards other
     * Pocket apps offer (L13). What it adds goes on [pageId].
     */
    fun addCard(anchor: Rect?, pageId: String? = null) {
        if (!allowed(HomeAction.PANEL_ADD)) return
        addTarget = pageId
        if (anchor == null) {
            addWidgetCard()
            return
        }
        val missing = missingCards(sources.cards.value.orEmpty())
        state.openMenu(MenuRequest(anchor, tag = PANEL_ADD_MENU_TAG) { AddCardMenu(this@PanelController, missing) })
    }

    /** The widget picker, its target a new panel card at the end; a tap there adds it through the add flow. */
    fun addWidgetCard() = state.openWidgetPicker(PickerTarget.PanelCard(null, addTarget))

    /** Adds the built-in card [kind] at the end. */
    fun addBuiltIn(kind: PanelCardKind) {
        if (!allowed(HomeAction.PANEL_ADD)) return
        scope.launch {
            val id = UUID.randomUUID().toString()
            val page = addTarget
            val result = vm.editor.editPanel { putCardOnPage(addBuiltInCard(it, kind) { id }, id, page) }
            if (result is PanelEditResult.Refused) vm.say(R.string.home_save_failed)
        }
    }

    /** Adds a new, empty people or shortcuts card ([PanelCardKind.PEOPLE], [PanelCardKind.SHORTCUTS]) at the end. */
    fun addContentCard(kind: PanelCardKind) {
        if (!allowed(HomeAction.PANEL_ADD)) return
        scope.launch {
            val id = UUID.randomUUID().toString()
            val page = addTarget
            val result = vm.editor.editPanel { putCardOnPage(addContentCard(it, kind) { id }, id, page) }
            if (result is PanelEditResult.Refused) vm.say(R.string.home_save_failed)
        }
    }

    // L13: Pocket cards.

    /** Adds a card showing the Pocket card [ref] at the end, unless the panel shows it already. */
    fun addPocketCard(ref: PocketCardRef) {
        if (!allowed(HomeAction.PANEL_ADD)) return
        scope.launch {
            val id = UUID.randomUUID().toString()
            val page = addTarget
            val result = vm.editor.editPanel { putCardOnPage(addPocketCard(it, ref) { id }, id, page) }
            if (result is PanelEditResult.Refused) vm.say(R.string.home_save_failed)
        }
    }

    /** An activity of [packageName] in the launcher's own profile, for a Pocket card's app icon and Open; null without one. */
    fun appKeyOf(packageName: String): AppKey? =
        vm.catalog.state.value.apps.firstOrNull { it.key.packageName == packageName && it.profile == ProfileKind.PERSONAL }?.key

    /**
     * [card]'s menu at [anchor] (its bounds, root pixels): for a widget card the same rows as a home widget's (Resize,
     * its height; Padding; Reconfigure; Remove), for a built-in card Remove. Null while home is locked and nothing is
     * left to show (the "locked" message shows instead).
     */
    fun cardMenu(card: PanelCard, anchor: Rect): MenuRequest? {
        // Another long press ends a resize the menu's Resize began.
        stopResize()
        if (state.locked && !lockedCardHasMenu(card)) {
            home.showLocked()
            return null
        }
        return MenuRequest(anchor, tag = PANEL_CARD_MENU_TAG) { CardMenu(this@PanelController, card) }
    }

    /** While home is locked, a card's menu has something to show only for a widget that can be reconfigured. */
    private fun lockedCardHasMenu(card: PanelCard): Boolean {
        val id = card.widgetId?.takeIf { card.kind == PanelCardKind.WIDGET } ?: return false
        val info = widgets.host.cachedInfo(id)
        val facts = WidgetMenuFacts(bound = info != null, resizable = false, reconfigurable = info != null && widgets.host.canReconfigure(info), locked = true)
        return widgetMenuRows(facts).isNotEmpty()
    }

    /** The lock's gate for a card change ([HomeState.allows]): refused while home is locked, with its message. */
    private fun allowed(action: HomeAction): Boolean {
        if (state.allows(action)) return true
        home.showLocked()
        return false
    }

    /** Opens widget card [card]'s configure screen again. */
    fun reconfigure(card: PanelCard) {
        val id = card.widgetId ?: return
        vm.widgets.reconfigure(id)
    }

    // People cards (L14).

    /** Adds the contact the system's picker returned ([picked]) to the people card [cardId], and says if it didn't go in. */
    fun addPerson(cardId: String, picked: Uri) {
        if (!allowed(HomeAction.PANEL_ADD)) return
        scope.launch {
            when (sources.addPerson(cardId, picked)) {
                CardAdd.ADDED -> Unit
                CardAdd.FULL -> vm.say(R.string.people_full)
                CardAdd.DUPLICATE -> vm.say(R.string.people_duplicate)
                CardAdd.UNREADABLE -> vm.say(R.string.people_unreadable)
                CardAdd.FAILED -> vm.say(R.string.home_save_failed)
            }
        }
    }

    fun removePerson(cardId: String, personId: String) {
        if (!allowed(HomeAction.PANEL_REMOVE)) return
        scope.launch { if (!sources.removePerson(cardId, personId)) vm.say(R.string.home_save_failed) }
    }

    fun reorderPeople(cardId: String, ids: List<String>) {
        if (!allowed(HomeAction.PANEL_REORDER)) return
        scope.launch { if (!sources.reorderPeople(cardId, ids)) vm.say(R.string.home_save_failed) }
    }

    /** The system's contact picker wasn't there to open. */
    fun pickerMissing() = vm.say(R.string.people_picker_missing)

    /** [person]'s menu at [anchor]: Call, Message, and Contact when the picker gave a lookup URI. */
    fun personMenu(person: Person, anchor: Rect): MenuRequest =
        MenuRequest(anchor, tag = PANEL_PERSON_MENU_TAG) { PersonMenu(this@PanelController, person) }

    fun call(person: Person) = run(Action.DialNumber(person.number), R.string.launch_failed)

    fun message(person: Person) = run(Action.MessageNumber(person.number), R.string.launch_failed)

    /**
     * Opens [person]'s contact. Without the contacts permission the launcher can't tell whether the lookup URI still
     * leads to a contact (one deleted since leaves nothing to open), so it asks the contacts app and says so when that
     * can't open it.
     */
    fun openContact(person: Person) {
        val lookup = person.lookupUri ?: return
        run(Action.OpenContact(lookup), R.string.people_contact_failed)
    }

    // Shortcuts cards (L14).

    /** The apps the catalog lists, hidden ones included, for the shortcuts picker and the cards. */
    val catalog: StateFlow<CatalogState> get() = vm.catalog.state

    /** The apps the owner hid from the drawer (flattened keys): the picker marks them. */
    val hiddenApps: StateFlow<Set<String>> get() = vm.hiddenApps

    /** [key]'s name as the drawer shows it: the owner's own label, else the app's. */
    fun appLabel(key: AppKey): String? = vm.appLabel(key) ?: vm.originalLabel(key)

    /** [key]'s shortcuts (binder calls: call off the main thread). */
    fun shortcutsOf(key: AppKey): List<AppShortcut> = vm.shortcuts.forApp(key)

    /** Opens what the shortcuts card entry [entry] is, scaling up from [bounds] (root pixels) when given. */
    fun open(entry: PanelShortcut, bounds: IntRect?) = run(
        when (entry) {
            is PanelShortcut.App -> Action.LaunchApp(entry.key, bounds)
            is PanelShortcut.Shortcut -> Action.LaunchShortcut(entry.packageName, entry.shortcutId, entry.userSerial, bounds)
        },
        R.string.launch_failed,
    )

    /** Adds [entry] to the shortcuts card [cardId], and says if it didn't go in. */
    fun addShortcut(cardId: String, entry: PanelShortcut) {
        if (!allowed(HomeAction.PANEL_ADD)) return
        scope.launch { say(sources.addShortcut(cardId, entry)) }
    }

    fun removeShortcut(cardId: String, entryId: String) {
        if (!allowed(HomeAction.PANEL_REMOVE)) return
        scope.launch { if (!sources.removeShortcut(cardId, entryId)) vm.say(R.string.home_save_failed) }
    }

    fun reorderShortcuts(cardId: String, ids: List<String>) {
        if (!allowed(HomeAction.PANEL_REORDER)) return
        scope.launch { if (!sources.reorderShortcuts(cardId, ids)) vm.say(R.string.home_save_failed) }
    }

    /** The picker for the shortcuts card [cardId] at [anchor]: apps, then an app's shortcuts. */
    fun shortcutPicker(cardId: String, anchor: Rect): MenuRequest =
        MenuRequest(anchor, tag = PANEL_SHORTCUT_PICKER_TAG, width = ShortcutPickerWidth) { ShortcutPicker(this@PanelController, cardId) }

    private fun say(added: CardAdd) = when (added) {
        CardAdd.ADDED -> Unit
        CardAdd.FULL -> vm.say(R.string.panel_shortcuts_full)
        CardAdd.DUPLICATE -> vm.say(R.string.panel_shortcuts_duplicate)
        CardAdd.UNREADABLE, CardAdd.FAILED -> vm.say(R.string.home_save_failed)
    }

    // Headlines.

    /** Opens [headline] in PocketNews's reader, or in the default browser when Settings › Panel says so. */
    fun openArticle(packageName: String, headline: Headline) = run(
        if (sources.newsInBrowser.value) Action.OpenLink(headline.link) else Action.OpenArticle(packageName, headline.id, headline.link),
        R.string.news_open_failed,
    )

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

    /** Switches a topic on or off; says so when PocketNews, which keeps them, couldn't. */
    fun setTopic(id: String, enabled: Boolean) = changeTopics { setTopic(id, enabled) }

    fun setTopicOrder(ids: List<String>) = changeTopics { setTopicOrder(ids) }

    /** The same topics in both apps, or the panel's own. */
    fun setTopicsSynced(synced: Boolean) = changeTopics { setTopicsSynced(synced) }

    private fun changeTopics(change: suspend NewsSource.() -> Boolean) {
        scope.launch { if (!sources.news.change()) vm.say(R.string.news_topics_failed) }
    }

    /** The topic picker at [anchor]: every topic, with its switch and its drag handle, and whether they are synced. */
    fun topicsMenu(anchor: Rect): MenuRequest =
        MenuRequest(anchor, tag = PANEL_TOPICS_MENU_TAG, width = TopicsMenuWidth) {
            val news by sources.news.state.collectAsState()
            TopicsMenu(news, ::setTopicsSynced, ::setTopic, ::setTopicOrder)
        }

    /** A headline's long-press menu at [anchor]: Save for later, and Share. */
    fun headlineMenu(headline: Headline, anchor: Rect): MenuRequest =
        MenuRequest(anchor, tag = PANEL_HEADLINE_MENU_TAG) { HeadlineMenu(this@PanelController, headline) }

    companion object {
        const val PANEL_CARD_MENU_TAG = "panel_card_menu"
        const val PANEL_ADD_MENU_TAG = "panel_add_menu"
        const val PANEL_MOVE_MENU_TAG = "panel_move_menu"
        const val PANEL_TOPICS_MENU_TAG = "panel_topics_menu"
        const val PANEL_HEADLINE_MENU_TAG = "panel_headline_menu"
        const val PANEL_PERSON_MENU_TAG = "panel_person_menu"
        const val PANEL_SHORTCUT_PICKER_TAG = "panel_shortcut_picker"
    }
}
