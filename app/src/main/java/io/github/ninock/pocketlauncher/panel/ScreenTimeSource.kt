package io.github.ninock.pocketlauncher.panel

import android.util.Log
import androidx.annotation.MainThread
import androidx.compose.runtime.Immutable
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.apps.drawerApps
import io.github.ninock.pocketlauncher.core.usage.SCREEN_TIME_LOOKBACK_MILLIS
import io.github.ninock.pocketlauncher.core.usage.foregroundTime
import io.github.ninock.pocketlauncher.core.usage.startOfDayMillis
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** One app in the screen-time card's list: [key] for its icon, its [label], and today's foreground [millis]. */
@Immutable
data class ScreenTimeApp(val key: AppKey, val label: String, val millis: Long)

/** What the screen-time card can show. */
sealed interface ScreenTimeState {
    /** Not looked at yet. */
    data object Unknown : ScreenTimeState

    /** Usage access isn't granted: the card explains and links to grant it. */
    data object NoAccess : ScreenTimeState

    /** The usage service failed to answer; the next minute's read tries again. */
    data object Unreadable : ScreenTimeState

    /** Today's [totalMillis] of screen time, and the [top] apps (at most five, longest first, hidden apps left out). */
    @Immutable
    data class Today(val totalMillis: Long, val top: List<ScreenTimeApp>) : ScreenTimeState
}

/**
 * The screen-time card's source (L16): today's foreground time from the system's usage events, worked out by `:core`'s
 * `foregroundTime`, read on IO when the card connects and then once a minute while it stays connected. Dormant while
 * hidden: nothing is read until [connect], and the reads stop at the last [disconnect]. Apps are named and iconed
 * through the catalog, as the drawer shows them (label overrides in, hidden apps out of the list).
 */
class ScreenTimeSource(private val graph: AppGraph, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<ScreenTimeState>(ScreenTimeState.Unknown)
    val state: StateFlow<ScreenTimeState> = _state.asStateFlow()

    private var users = 0
    private var reading: Job? = null

    @MainThread
    fun connect() {
        if (users++ == 0) reading = scope.launch { while (true) { read(); delay(REFRESH_MS) } }
    }

    @MainThread
    fun disconnect() {
        if (users == 0) return
        if (--users == 0) {
            reading?.cancel()
            reading = null
        }
    }

    private suspend fun read() {
        _state.value = withContext(Dispatchers.IO) { load() }
    }

    private suspend fun load(): ScreenTimeState {
        val usage = graph.systemUsage
        return try {
            if (!usage.hasAccess()) return ScreenTimeState.NoAccess
            val now = System.currentTimeMillis()
            val start = startOfDayMillis(now, ZoneId.systemDefault())
            val events = usage.foregroundEvents(start - SCREEN_TIME_LOOKBACK_MILLIS, now)
            val time = foregroundTime(events, start, now, excluded = setOf(graph.app.packageName))
            val hidden = graph.settings.flow(Prefs.HiddenApps).first()
            val labels = graph.settings.flow(Prefs.AppLabels).first()
            // Time is by package; the personal profile's entry of a package names it. Packages without one (system
            // services, work-only apps) count in the total but not in the list.
            val entries = drawerApps(graph.catalog.state.value.apps, hidden, labels)
                .filter { it.profile == ProfileKind.PERSONAL }
                .groupBy { it.key.packageName }
            val top = time.apps.mapNotNull { app -> entries[app.packageName]?.first()?.let { ScreenTimeApp(it.key, it.label, app.millis) } }.take(TOP_APPS)
            ScreenTimeState.Today(time.totalMillis, top)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            ScreenTimeState.NoAccess
        } catch (e: Exception) {
            Log.w(TAG, "Usage events unreadable", e)
            ScreenTimeState.Unreadable
        }
    }

    private companion object {
        const val TAG = "ScreenTimeSource"
        const val REFRESH_MS = 60_000L

        /** The apps the card lists. */
        const val TOP_APPS = 5
    }
}
