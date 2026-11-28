package io.github.ninock.pocketlauncher.home

import android.util.Log
import io.github.ninock.pocketlauncher.apps.ShortcutPinner
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.setHidden
import io.github.ninock.pocketlauncher.core.apps.setLabelOverride
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.shortcuts.pinChanges
import io.github.ninock.pocketlauncher.core.shortcuts.settlePinChanges
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.data.LayoutRepository
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Every change the home screen makes: layout edits (drops, menu actions, folders, edit mode, accessibility moves, pin
 * requests, a reset), hiding apps and renaming them in the drawer. Layout edits go through the single writer, written
 * once, and report an [EditResult] the caller shows when it is refused. After each saved edit the launcher's pinned
 * shortcuts are kept in step with the shortcut items it added or removed (spec §6.4).
 */
class HomeEditor(
    private val layout: LayoutRepository,
    private val pinner: ShortcutPinner,
    private val settings: SettingsStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /**
     * One pin sync at a time: each reads the system's pinned list and writes it back, so two at once could each miss
     * the other's change.
     */
    private val pinLock = Mutex()

    /**
     * Applies [transform] to the layout the home screen shows, on its grid. With [syncPins] (the default), shortcut
     * items it added are pinned and those it removed unpinned, each merged into the app's existing pinned list. A pin
     * request passes false: the system pins its shortcut when the request is accepted.
     */
    suspend fun edit(syncPins: Boolean = true, transform: (Layout, HomeGeometry) -> Layout?): EditResult {
        val result = layout.editOnGrid(transform)
        if (syncPins && result is EditResult.Saved) syncPins(result.before, result.layout)
        return result
    }

    /**
     * Replaces the whole layout with [replacement] (Settings › Reset home layout; a snapshot is taken first), and
     * unpins the shortcuts that were on home and aren't any more. False, changing nothing, when it was refused.
     */
    suspend fun reset(replacement: Layout): Boolean {
        val before = layout.resetFrom(replacement) ?: return false
        syncPins(before, replacement)
        return true
    }

    /** Hides [key]'s app from the drawer, its sections and recents, or shows it again. False when it couldn't be saved. */
    suspend fun setHidden(key: AppKey, hidden: Boolean): Boolean = settings.update(Prefs.HiddenApps) { setHidden(it, key, hidden) }

    /**
     * Sets the drawer's label for [key] to [label]; blank, or [original] (the app's own label), removes the override.
     * False when it couldn't be saved.
     */
    suspend fun setAppLabel(key: AppKey, label: String, original: String?): Boolean =
        settings.update(Prefs.AppLabels) { setLabelOverride(it, key, label, original) }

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
