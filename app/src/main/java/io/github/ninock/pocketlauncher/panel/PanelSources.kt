package io.github.ninock.pocketlauncher.panel

import android.util.Log
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelMode
import io.github.ninock.pocketlauncher.core.panel.PanelTab
import io.github.ninock.pocketlauncher.core.panel.seedPanelCards
import io.github.ninock.pocketlauncher.data.PanelEditResult
import io.github.ninock.pocketlauncher.news.NewsSource
import io.github.ninock.pocketlauncher.pocketcards.PocketCardsSource
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * What the left panel shows and where it comes from (spec §5.4, §6.7), owned by home's view model: the mode and last
 * tab settings, the panel's cards (stored with the layout, through the one writer), and the sources, each dormant
 * until a shown card or tab connects it: [media], [calendar], [news] and [pocket]. [scope] is the view model's (main
 * thread).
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

    private companion object {
        const val TAG = "PanelSources"
    }
}
