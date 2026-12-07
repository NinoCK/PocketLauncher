package io.github.ninock.pocketlauncher.panel

import android.net.Uri
import android.util.Log
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.panel.PanelMode
import io.github.ninock.pocketlauncher.core.panel.PanelShortcut
import io.github.ninock.pocketlauncher.core.panel.PanelTab
import io.github.ninock.pocketlauncher.core.panel.PersonAdded
import io.github.ninock.pocketlauncher.core.panel.ShortcutAdded
import io.github.ninock.pocketlauncher.core.panel.addContentCard
import io.github.ninock.pocketlauncher.core.panel.addPanelShortcut
import io.github.ninock.pocketlauncher.core.panel.addPerson
import io.github.ninock.pocketlauncher.core.panel.editPanelShortcuts
import io.github.ninock.pocketlauncher.core.panel.editPeople
import io.github.ninock.pocketlauncher.core.panel.orderPanelShortcuts
import io.github.ninock.pocketlauncher.core.panel.orderPeople
import io.github.ninock.pocketlauncher.core.panel.peoplePhotoName
import io.github.ninock.pocketlauncher.core.panel.removePanelShortcut
import io.github.ninock.pocketlauncher.core.panel.removePerson
import io.github.ninock.pocketlauncher.core.panel.seedPanelCards
import io.github.ninock.pocketlauncher.core.panel.shortcutsCardFor
import io.github.ninock.pocketlauncher.core.panel.stillInstalled
import io.github.ninock.pocketlauncher.core.panel.unusedPhotos
import io.github.ninock.pocketlauncher.data.PanelEditResult
import io.github.ninock.pocketlauncher.news.NewsSource
import io.github.ninock.pocketlauncher.pocketcards.PocketCardsSource
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/** What adding a person or a shortcut to a card came to. */
enum class CardAdd {
    /** It is on the card now. */
    ADDED,

    /** The card holds as many as it may. */
    FULL,

    /** It is on the card already. */
    DUPLICATE,

    /** The picked contact couldn't be read. */
    UNREADABLE,

    /** The change couldn't be saved (or the card is gone). */
    FAILED,
}

/**
 * What the left panel shows and where it comes from (spec §5.4, §6.7), owned by home's view model: the mode and last
 * tab settings, the panel's cards (stored with the layout, through the one writer), and the sources, each dormant until
 * a shown card or tab connects it: [media], [calendar], [news], [screenTime] and [pocket]. It also makes the changes to
 * the people and shortcuts cards (L14), so the panel's own editing and home's "Add to panel" share them. [scope] is
 * the view model's (main thread).
 */
class PanelSources(private val graph: AppGraph, private val scope: CoroutineScope) {
    /** Settings › Panel: Cards only, News only, or Both. */
    val mode: StateFlow<PanelMode> = graph.settings.flow(Prefs.PanelMode).stateIn(scope, SharingStarted.Eagerly, Prefs.PanelMode.default)

    /** The tab last shown in Both mode. */
    val lastTab: StateFlow<PanelTab> = graph.settings.flow(Prefs.PanelLastTab).stateIn(scope, SharingStarted.Eagerly, Prefs.PanelLastTab.default)

    /** Settings › Panel: headlines open in the default browser rather than PocketNews. */
    val newsInBrowser: StateFlow<Boolean> =
        graph.settings.flow(Prefs.NewsInBrowser).stateIn(scope, SharingStarted.Eagerly, Prefs.NewsInBrowser.default)

    /** The panel's cards in order; null until they are read (or while they can't be: a read-only session). */
    val cards: StateFlow<List<PanelCard>?> get() = graph.layout.panel

    val media = MediaSource(graph.app)

    val calendar = CalendarSource(graph.app, scope)

    val news = NewsSource(graph.app, scope)

    /** The people cards' saved photos. */
    val people = PeopleStore(graph.app)

    /** L16: the screen-time card's source. */
    val screenTime = ScreenTimeSource(graph, scope)

    /** L13: the cards other Pocket apps offer, asked for only while one shows (or "Add card" lists them). */
    val pocket = PocketCardsSource(graph.app, scope, graph.catalog.packageChanges)

    private val seeding = Mutex()

    /** Home's view model is cleared: the media thread ends (the other sources run on the view model's scope). */
    fun close() = media.close()

    /** Home resumed: PocketNews may have been installed, updated or removed meanwhile (presence only, spec §6.9). */
    fun refreshOnResume() = news.checkPresence()

    /** Remembers [tab] as the last one shown; false when it couldn't be saved. */
    fun rememberTab(tab: PanelTab) {
        scope.launch { if (!graph.settings.set(Prefs.PanelLastTab, tab)) Log.w(TAG, "The panel's last tab wasn't saved") }
    }

    /**
     * Reads the panel's cards (the Cards tab is shown), and on the very first time gives a new panel its built-in
     * cards, media and calendar (once per install: one removed later stays removed). Returns the cards, or null when
     * they can't be read now.
     */
    suspend fun loadCards(): List<PanelCard>? = seeding.withLock {
        val cards = graph.layout.panelCards() ?: return@withLock null
        if (graph.settings.flow(Prefs.PanelCardsSeeded).first()) return@withLock cards
        when (val result = graph.layout.editPanel { seedPanelCards(it) { UUID.randomUUID().toString() } }) {
            is PanelEditResult.Saved, is PanelEditResult.Unchanged -> {
                graph.settings.set(Prefs.PanelCardsSeeded, true)
                result.cards
            }
            is PanelEditResult.NotPossible, is PanelEditResult.Refused -> cards
        }
    }

    // People and shortcuts cards (L14). Each change goes through the layout's one writer.

    /**
     * Adds the contact the system's picker returned ([picked], readable for now) to the people card [cardId]: its name,
     * number, lookup URI and photo are copied out while the grant lasts. A photo saved for a person who didn't get on
     * the card is deleted again.
     */
    suspend fun addPerson(cardId: String, picked: Uri): CardAdd {
        val person = withContext(Dispatchers.IO) { people.read(picked, UUID.randomUUID().toString()) } ?: return CardAdd.UNREADABLE
        var outcome: PersonAdded? = null
        val result = graph.layout.editPanel { cards ->
            editPeople(cards, cardId) { list -> addPerson(list, person).also { outcome = it }.let { (it as? PersonAdded.Added)?.people } }
        }
        if (result is PanelEditResult.Saved) return CardAdd.ADDED
        if (person.hasPhoto) people.delete(listOf(peoplePhotoName(person.id)))
        return when (outcome) {
            PersonAdded.Full -> CardAdd.FULL
            PersonAdded.Duplicate -> CardAdd.DUPLICATE
            else -> CardAdd.FAILED
        }
    }

    /** Takes the person [personId] off the people card [cardId], deleting their saved photo; false when it wasn't saved. */
    suspend fun removePerson(cardId: String, personId: String): Boolean {
        val result = graph.layout.editPanel { editPeople(it, cardId) { list -> removePerson(list, personId) } }
        if (result is PanelEditResult.Saved) people.delete(unusedPhotos(result.before, result.cards))
        return result is PanelEditResult.Saved || result is PanelEditResult.Unchanged
    }

    /** Puts the people of card [cardId] in the order [ids] gives; false when it wasn't saved. */
    suspend fun reorderPeople(cardId: String, ids: List<String>): Boolean =
        saved(graph.layout.editPanel { editPeople(it, cardId) { list -> orderPeople(list, ids) } })

    /**
     * Adds [entry] to the shortcuts card [cardId]; for null, to the panel's first shortcuts card, which is made first
     * when the panel has none (home's "Add to panel"). Entries of apps that were uninstalled are let go on the way.
     */
    suspend fun addShortcut(cardId: String?, entry: PanelShortcut): CardAdd {
        var outcome: ShortcutAdded? = null
        val result = graph.layout.editPanel { cards ->
            val withCard = if (shortcutsCardFor(cards, cardId) == null && cardId == null) {
                addContentCard(cards, PanelCardKind.SHORTCUTS) { UUID.randomUUID().toString() } ?: return@editPanel null
            } else {
                cards
            }
            val target = shortcutsCardFor(withCard, cardId) ?: return@editPanel null
            editPanelShortcuts(withCard, target.id) { entries ->
                addPanelShortcut(stillInstalled(entries, ::isInstalled), entry).also { outcome = it }.let { (it as? ShortcutAdded.Added)?.entries }
            }
        }
        if (result is PanelEditResult.Saved) return CardAdd.ADDED
        return when (outcome) {
            ShortcutAdded.Full -> CardAdd.FULL
            ShortcutAdded.Duplicate -> CardAdd.DUPLICATE
            else -> CardAdd.FAILED
        }
    }

    /** Takes the entry [entryId] off the shortcuts card [cardId]; false when it wasn't saved. */
    suspend fun removeShortcut(cardId: String, entryId: String): Boolean =
        saved(graph.layout.editPanel { editPanelShortcuts(it, cardId) { list -> removePanelShortcut(stillInstalled(list, ::isInstalled), entryId) } })

    /** Puts the entries of the shortcuts card [cardId] in the order [ids] gives; false when it wasn't saved. */
    suspend fun reorderShortcuts(cardId: String, ids: List<String>): Boolean =
        saved(graph.layout.editPanel { editPanelShortcuts(it, cardId) { list -> orderPanelShortcuts(stillInstalled(list, ::isInstalled), ids) } })

    /**
     * Deletes the saved photos that only the cards of [before] used, once a removal from [before] is decided (its Undo
     * lapsed, or was used: then the cards stored now still use theirs).
     */
    suspend fun releasePhotos(before: List<PanelCard>) {
        val now = graph.layout.panelCards() ?: return
        people.delete(unusedPhotos(before, now))
    }

    /** True while [packageName] is installed in the profile [userSerial] (everything counts until the catalog has loaded). */
    fun isInstalled(packageName: String, userSerial: Long): Boolean {
        val catalog = graph.catalog.state.value
        return !catalog.loaded || catalog.apps.any { it.key.packageName == packageName && it.key.userSerial == userSerial }
    }

    private fun saved(result: PanelEditResult) = result is PanelEditResult.Saved || result is PanelEditResult.Unchanged

    private companion object {
        const val TAG = "PanelSources"
    }
}
