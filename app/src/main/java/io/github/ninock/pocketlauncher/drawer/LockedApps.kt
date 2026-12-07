package io.github.ninock.pocketlauncher.drawer

import android.content.IntentSender
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.apps.PrivateToggleResult
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.HiddenPlace
import io.github.ninock.pocketlauncher.core.apps.PrivatePlace
import io.github.ninock.pocketlauncher.core.apps.hiddenPlace
import io.github.ninock.pocketlauncher.core.apps.privatePlace
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/**
 * L15: the two locked places that end the drawer's All tab, owned by home's view model. [hidden] is the Hidden apps
 * container (Settings › Hidden apps › "Require fingerprint or screen lock"), [privateSpace] Android 15's private space;
 * both follow the catalog, and are sorted like the drawer, with a collator for the language at each change. [scope] is
 * the view model's; [say] shows a message in home's snackbar.
 */
class LockedApps(private val graph: AppGraph, private val scope: CoroutineScope, private val say: (Int) -> Unit) {
    /** Settings › Hidden apps › "Require fingerprint or screen lock". */
    val lockOn: StateFlow<Boolean> =
        graph.settings.flow(Prefs.HiddenAppsLocked).stateIn(scope, SharingStarted.Eagerly, Prefs.HiddenAppsLocked.default)

    /** The Hidden apps container: none while the lock is off, closed until unlocked, then the hidden apps. */
    val hidden: StateFlow<HiddenPlace> = combine(
        lockOn,
        graph.hiddenAppsSession.open,
        graph.catalog.state,
        graph.settings.flow(Prefs.HiddenApps),
        graph.settings.flow(Prefs.AppLabels),
    ) { lockOn, open, state, hidden, labels ->
        hiddenPlace(lockOn, open, state.apps, hidden, labels, labelOrder())
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HiddenPlace.Absent)

    /** The Private container: none without a private space this launcher may see, closed while locked, else its apps. */
    val privateSpace: StateFlow<PrivatePlace> = graph.catalog.state
        .map { privatePlace(it.privateSpace, labelOrder()) }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), PrivatePlace.Absent)

    /** Whether the work profile is paused now: its hidden apps draw greyed, as in the Work tab. */
    val workPaused: Boolean get() = graph.catalog.state.value.work?.paused == true

    /** The person has just authenticated: hidden apps open, here and in Settings. */
    fun unlockHidden() = graph.hiddenAppsSession.unlock()

    /** Locks hidden apps again (the container's Lock button). */
    fun lockHidden() = graph.hiddenAppsSession.lock()

    /** Shows [key]'s app in the drawer again (its menu in the Hidden apps container), saying so if that fails. */
    fun unhide(key: AppKey) {
        scope.launch { if (!graph.editor.setHidden(key, false)) say(R.string.home_save_failed) }
    }

    /**
     * Locks or unlocks the private space through the system, which asks for its credential itself when unlocking; says
     * why when it can't (not the home app, or no private space any more).
     */
    fun setPrivateLocked(locked: Boolean) {
        scope.launch {
            when (withContext(Dispatchers.IO) { graph.catalog.setPrivateLocked(locked) }) {
                PrivateToggleResult.NOT_ALLOWED -> say(R.string.private_space_needs_home)
                PrivateToggleResult.GONE -> say(R.string.private_space_gone)
                // The system shows its own credential screen; the container follows once the profile changes.
                PrivateToggleResult.OK, PrivateToggleResult.CREDENTIALS_PENDING -> Unit
            }
        }
    }

    /** The private space's app store, or null. */
    suspend fun privateInstall(): IntentSender? = withContext(Dispatchers.IO) { graph.catalog.privateInstallIntent() }

    /** The system's private space settings (Android 16 on), or null. */
    suspend fun privateSettings(): IntentSender? = withContext(Dispatchers.IO) { graph.catalog.privateSettingsIntent() }

    private fun labelOrder(): Collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
