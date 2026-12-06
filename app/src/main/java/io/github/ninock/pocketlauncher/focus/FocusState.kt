package io.github.ninock.pocketlauncher.focus

import androidx.compose.runtime.Immutable
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.focus.FocusConfig
import io.github.ninock.pocketlauncher.core.focus.FocusNow
import io.github.ninock.pocketlauncher.core.focus.FocusStatus
import io.github.ninock.pocketlauncher.core.focus.decodeAllowances
import io.github.ninock.pocketlauncher.core.focus.decodeSchedules
import io.github.ninock.pocketlauncher.core.focus.encodeAllowances
import io.github.ninock.pocketlauncher.core.focus.focusStatus
import io.github.ninock.pocketlauncher.core.focus.grantAllowance
import io.github.ninock.pocketlauncher.core.focus.millisToNextMinute
import io.github.ninock.pocketlauncher.core.focus.pausedApps
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * An app Focus paused that was just opened, asked about in a dialog: [key] and [label] name the app, [untilMillis] is
 * when this stretch of focus ends (null: when it is turned off), and [then] is the launch to carry out if it is allowed.
 */
@Immutable
data class FocusPrompt(val key: AppKey, val label: String, val untilMillis: Long?, val then: Action)

/**
 * Focus as home sees it (L16): the schedules and Focus now from the settings, the 5-minute allowances, and the clock,
 * worked out by `:core` into [status] and the apps [paused] now. Nothing runs by itself: the clock is read when home
 * resumes and at minute ticks while it is shown ([evaluate], driven by the home screen), so a schedule starting or
 * ending takes effect within a minute of the screen showing it and never wakes the phone. [clock] and [zone] are
 * injectable for tests.
 */
class FocusState(
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val config: StateFlow<FocusConfig> = combine(settings.flow(Prefs.FocusSchedules), settings.flow(Prefs.FocusNow)) { schedules, now ->
        FocusConfig(decodeSchedules(schedules), FocusNow.decode(now))
    }.stateIn(scope, SharingStarted.Eagerly, FocusConfig())

    private val chosen: StateFlow<Set<String>> = settings.flow(Prefs.FocusApps).stateIn(scope, SharingStarted.Eagerly, emptySet())

    private val allowances = MutableStateFlow<Map<String, Long>>(emptyMap())

    private val now = MutableStateFlow(clock())

    /** Whether focus is on and until when, as of the last [evaluate]. */
    val status: StateFlow<FocusStatus> = combine(config, now) { config, at -> focusStatus(config, at, zone()) }
        .stateIn(scope, SharingStarted.Eagerly, FocusStatus.OFF)

    /** The paused apps as flattened keys, as of the last [evaluate]: what home and the drawer draw greyed. */
    val paused: StateFlow<Set<String>> = combine(status, chosen, allowances, now) { status, chosen, allowances, at ->
        pausedApps(chosen, status, allowances, at)
    }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    private val _prompt = MutableStateFlow<FocusPrompt?>(null)

    /** The paused app just opened, while its dialog is up; null otherwise. */
    val prompt: StateFlow<FocusPrompt?> = _prompt

    init {
        scope.launch {
            val stored = decodeAllowances(settings.flow(Prefs.FocusAllowances).first())
            allowances.update { stored + it }
        }
    }

    /** Reads the clock again (home resumed, or a minute passed). */
    fun evaluate() {
        now.value = clock()
    }

    /** Runs [evaluate] now and at every minute tick until cancelled: for as long as home is shown. */
    suspend fun tickWhileShown() {
        while (true) {
            evaluate()
            delay(millisToNextMinute(clock()))
        }
    }

    /** The paused apps right now, worked out from the clock at this moment rather than as of the last tick. */
    private fun pausedNow(): Set<String> {
        val at = clock()
        return pausedApps(chosen.value, focusStatus(config.value, at, zone()), allowances.value, at)
    }

    /** Whether [key]'s app is paused right now. */
    fun isPaused(key: AppKey): Boolean = key.flatten() in pausedNow()

    /**
     * The paused app of [packageName] in [userSerial]'s profile, if there is one: a pinned shortcut of it is paused with
     * it. Null when none of its apps is paused.
     */
    fun pausedAppOf(packageName: String, userSerial: Long): AppKey? =
        pausedNow().firstNotNullOfOrNull { flat -> AppKey.parse(flat)?.takeIf { it.packageName == packageName && it.userSerial == userSerial } }

    /** Asks about the paused app [key] (labelled [label]), whose open [then] was just refused. */
    fun ask(key: AppKey, label: String, then: Action) {
        val at = clock()
        _prompt.value = FocusPrompt(key, label, focusStatus(config.value, at, zone()).untilMillis, then)
    }

    /** The dialog was answered with "Not now", or dismissed. */
    fun dismissPrompt() {
        _prompt.value = null
    }

    /**
     * "Open for 5 minutes": [key]'s app is allowed for five minutes from now, and the dialog goes. The allowance is held
     * at once, so the open that follows is let through, and stored behind it.
     */
    fun allow(key: AppKey) {
        _prompt.value = null
        val granted = grantAllowance(allowances.value, key.flatten(), clock())
        allowances.value = granted
        evaluate()
        scope.launch { settings.set(Prefs.FocusAllowances, encodeAllowances(granted)) }
    }
}
