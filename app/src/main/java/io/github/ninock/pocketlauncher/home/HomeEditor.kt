package io.github.ninock.pocketlauncher.home

import android.util.Log
import io.github.ninock.pocketlauncher.apps.ShortcutPinner
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.setHidden
import io.github.ninock.pocketlauncher.core.apps.setLabelOverride
import io.github.ninock.pocketlauncher.core.icons.IconRef
import io.github.ninock.pocketlauncher.core.icons.setCustomIcon
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.showInStack as showingInStack
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.panelWidgetIds
import io.github.ninock.pocketlauncher.core.panel.panelWidgetIdsRemoved
import io.github.ninock.pocketlauncher.core.shortcuts.pinChanges
import io.github.ninock.pocketlauncher.core.shortcuts.settlePinChanges
import io.github.ninock.pocketlauncher.core.widgets.widgetIds
import io.github.ninock.pocketlauncher.core.widgets.widgetIdsRemoved
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.data.LayoutRepository
import io.github.ninock.pocketlauncher.data.PanelEditResult
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import io.github.ninock.pocketlauncher.widgets.WidgetIdReleaser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Every change the home screen makes: layout edits (drops, menu actions, folders, edit mode, accessibility moves, pin
 * requests, a reset), the left panel's cards ([editPanel]), hiding apps and renaming them in the drawer. Layout and
 * panel edits go through the single writer, written once, and report a result the caller shows when it is refused.
 * After each saved edit the launcher's pinned shortcuts are kept in step with the shortcut items it added or removed
 * (spec §6.4), and the widget ids of widgets it removed (from home or from a panel card) are freed once nothing shows
 * them ([widgets]; spec §6.6), or, for a removal offered with Undo, once the offer is decided.
 */
class HomeEditor(
    private val layout: LayoutRepository,
    private val pinner: ShortcutPinner,
    private val settings: SettingsStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val widgets: WidgetIdReleaser = WidgetIdReleaser.NONE,
) {
    /**
     * One pin sync at a time: each reads the system's pinned list and writes it back, so two at once could each miss
     * the other's change.
     */
    private val pinLock = Mutex()

    /** Widget ids removed by edits still offered with Undo: kept bound until [releaseWidgets] decides them. */
    private val heldForUndo: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** The widget ids removals still offered with Undo hold; the orphan sweep spares them. */
    val widgetsHeldForUndo: Set<Int> get() = heldForUndo.toSet()

    /**
     * Applies [transform] to the layout the home screen shows, on its grid. With [syncPins] (the default), shortcut
     * items it added are pinned and those it removed unpinned, each merged into the app's existing pinned list. A pin
     * request passes false: the system pins its shortcut when the request is accepted.
     *
     * Widgets the edit removed have their ids freed at once, unless [undoable]: an edit offered with Undo keeps them
     * bound until the offer lapses, when the caller calls [releaseWidgets] (Undo then brings the very widget back).
     */
    suspend fun edit(syncPins: Boolean = true, undoable: Boolean = false, transform: (Layout, HomeGeometry) -> Layout?): EditResult {
        val result = layout.editOnGrid(transform)
        if (result is EditResult.Saved) {
            if (syncPins) syncPins(result.before, result.layout)
            if (undoable) heldForUndo += widgetIdsRemoved(result.before, result.layout) else releaseWidgets(result.before, result.layout)
        }
        return result
    }

    /**
     * Frees the ids of the widgets an edit from [before] to [after] removed, those that nothing shows now: neither an
     * item of the stored layout (an Undo may have put one back) nor a panel card. When the panel's cards can't be
     * read, nothing is freed here; the next start's orphan sweep frees them.
     */
    suspend fun releaseWidgets(before: Layout, after: Layout) = releaseIds(widgetIdsRemoved(before, after), fallback = after)

    /**
     * Applies [transform] to the left panel's cards through the single writer. A widget card it removed has its id
     * freed at once, unless [undoable]: then the id stays bound (and the orphan sweep spares it) until the caller
     * calls [releasePanelWidgets] when the Undo offer lapses, exactly as [edit] does for home.
     */
    suspend fun editPanel(undoable: Boolean = false, transform: (List<PanelCard>) -> List<PanelCard>?): PanelEditResult {
        val result = layout.editPanel(transform)
        if (result is PanelEditResult.Saved) {
            val gone = panelWidgetIdsRemoved(result.before, result.cards)
            if (undoable) heldForUndo += gone else releaseIds(gone, fallback = null)
        }
        return result
    }

    /** Like [releaseWidgets], for a panel edit from [before] to [after]: frees the removed cards' ids nothing shows now. */
    suspend fun releasePanelWidgets(before: List<PanelCard>, after: List<PanelCard>) =
        releaseIds(panelWidgetIdsRemoved(before, after), fallback = null)

    /**
     * Frees [gone] (ids an edit removed, decided now: no longer held for Undo) less those a home item or a panel card
     * still shows. Nothing is freed while the panel's cards can't be read. [fallback] is the layout to check when the
     * stored one isn't known yet.
     */
    private suspend fun releaseIds(gone: Set<Int>, fallback: Layout?) {
        if (gone.isEmpty()) return
        heldForUndo -= gone
        val panel = layout.panelCards() ?: return
        val stored = layout.layout.value ?: fallback ?: layout.awaitLoaded()
        widgets.release(gone - widgetIds(stored) - panelWidgetIds(panel))
    }

    /**
     * Replaces the whole layout with [replacement] (Settings › Reset home layout; a snapshot is taken first), and
     * unpins the shortcuts that were on home and aren't any more, and frees the ids of widgets that went. False, changing nothing, when it was refused.
     */
    suspend fun reset(replacement: Layout): Boolean {
        val before = layout.resetFrom(replacement) ?: return false
        syncPins(before, replacement)
        releaseWidgets(before, replacement)
        return true
    }

    /**
     * Replaces home's layout with [replacement] and the left panel's cards with [cards], together, after a snapshot
     * ([LayoutRepository.replaceHome]; L2's restore). Then the shortcuts that left home are unpinned and those that came
     * pinned, and the ids of the widgets that left home or the panel freed. False, changing nothing, when it was refused.
     */
    suspend fun replaceHome(replacement: Layout, cards: List<PanelCard>): Boolean {
        val before = layout.replaceHome(replacement, cards) ?: return false
        syncPins(before.layout, replacement)
        releaseIds(widgetIdsRemoved(before.layout, replacement) + panelWidgetIdsRemoved(before.panelCards, cards), fallback = replacement)
        return true
    }

    /**
     * Widget stack [stackId] showing its widget [memberId] (L7, a swipe on it): written to the stored layout like a
     * system edit, since it moves nothing (no fitted positions are kept, and the home lock doesn't apply).
     */
    suspend fun showInStack(stackId: String, memberId: String): EditResult = layout.editStored { showingInStack(it, stackId, memberId) }

    /** Hides [key]'s app from the drawer, its sections and recents, or shows it again. False when it couldn't be saved. */
    suspend fun setHidden(key: AppKey, hidden: Boolean): Boolean = settings.update(Prefs.HiddenApps) { setHidden(it, key, hidden) }

    /**
     * Sets the drawer's label for [key] to [label]; blank, or [original] (the app's own label), removes the override.
     * False when it couldn't be saved.
     */
    suspend fun setAppLabel(key: AppKey, label: String, original: String?): Boolean =
        settings.update(Prefs.AppLabels) { setLabelOverride(it, key, label, original) }

    /** L4: sets [key]'s custom icon to [icon], or back to its own with null. False when it couldn't be saved. */
    suspend fun setAppIcon(key: AppKey, icon: IconRef?): Boolean = settings.update(Prefs.AppIcons) { setCustomIcon(it, key, icon) }

    /**
     * Brings the pins in step with an edit from [before] to [after]. Serialized, and settled against the layout stored
     * when it runs, so syncs for edits made close together end with the pins matching home whatever order they run in.
     */
    private suspend fun syncPins(before: Layout, after: Layout) {
        val changes = pinChanges(before, after)
        if (changes.isEmpty()) return
        try {
            pinLock.withLock {
                val settled = settlePinChanges(changes, layout.layout.value ?: after)
                withContext(io) { pinner.apply(settled) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Pinned shortcuts not updated", e)
        }
    }

    private companion object {
        const val TAG = "HomeEditor"
    }
}
