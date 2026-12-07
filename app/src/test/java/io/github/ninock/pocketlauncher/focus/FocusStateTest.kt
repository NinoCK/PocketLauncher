package io.github.ninock.pocketlauncher.focus

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.focus.FOCUS_ALLOWANCE_MILLIS
import io.github.ninock.pocketlauncher.core.focus.FocusNow
import io.github.ninock.pocketlauncher.core.focus.FocusSchedule
import io.github.ninock.pocketlauncher.core.focus.encodeSchedules
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

class FocusStateTest {
    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.of("Europe/Athens")
    private val job = Job()
    private val scope = CoroutineScope(Dispatchers.Unconfined + job)
    private val store by lazy { SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("focus.preferences_pb") }) }
    private val mail = AppKey("com.mail", "com.mail.Main", 0)
    private val maps = AppKey("com.maps", "com.maps.Main", 0)
    private var now = at("2026-12-07T10:00")

    @After fun stop() = job.cancel()

    private fun at(text: String): Long = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun focus(): FocusState = FocusState(store, scope, { now }, { zone })

    /** Work-hours focus on weekdays, 09:00 to 17:00, pausing Mail. */
    private fun configure() = runBlocking {
        val weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        store.set(Prefs.FocusSchedules, encodeSchedules(listOf(FocusSchedule("w", "Work", weekdays, 9 * 60, 17 * 60))))
        store.set(Prefs.FocusApps, setOf(mail.flatten()))
    }

    /** Waits for the state to catch up with what was stored (DataStore answers on its own thread). */
    private fun <T> FocusState.settled(read: FocusState.() -> T, wanted: T) = runBlocking {
        withTimeout(5_000) { while (read() != wanted) kotlinx.coroutines.yield() }
    }

    @Test fun anAppIsPaused_onlyWhileAScheduleIsActive() {
        configure()
        val focus = focus()
        focus.settled({ isPaused(mail) }, true)
        assertFalse("another app is not chosen", focus.isPaused(maps))
        assertTrue(focus.isPaused(mail))
        now = at("2026-12-07T17:30")
        assertFalse(focus.isPaused(mail))
        // The state read by home and the drawer follows the next tick.
        focus.evaluate()
        focus.settled({ paused.value }, emptySet())
        now = at("2026-12-07T10:00")
        focus.evaluate()
        focus.settled({ paused.value }, setOf(mail.flatten()))
        assertEquals(at("2026-12-07T17:00"), focus.status.value.untilMillis)
    }

    @Test fun focusNow_pausesWithoutAnySchedule() {
        runBlocking {
            store.set(Prefs.FocusApps, setOf(mail.flatten()))
            store.set(Prefs.FocusNow, FocusNow.encode(FocusNow.Until(now + 60 * 60_000L)))
        }
        val focus = focus()
        focus.settled({ isPaused(mail) }, true)
        now += 61 * 60_000L
        assertFalse(focus.isPaused(mail))
    }

    @Test fun openFor5Minutes_letsTheAppThrough_thenPausesItAgain() {
        configure()
        val focus = focus()
        focus.settled({ isPaused(mail) }, true)
        focus.ask(mail, "Mail", Action.LaunchApp(mail))
        assertEquals(at("2026-12-07T17:00"), focus.prompt.value?.untilMillis)
        assertEquals(Action.LaunchApp(mail), focus.prompt.value?.then)
        focus.allow(mail)
        assertNull(focus.prompt.value)
        assertFalse(focus.isPaused(mail))
        now += FOCUS_ALLOWANCE_MILLIS - 1
        assertFalse(focus.isPaused(mail))
        now += 1
        assertTrue(focus.isPaused(mail))
    }

    @Test fun notNow_dropsThePrompt_andChangesNothing() {
        configure()
        val focus = focus()
        focus.settled({ isPaused(mail) }, true)
        focus.ask(mail, "Mail", Action.LaunchApp(mail))
        focus.dismissPrompt()
        assertNull(focus.prompt.value)
        assertTrue(focus.isPaused(mail))
    }

    @Test fun anAllowance_survivesANewFocusState() {
        configure()
        focus().apply {
            settled({ isPaused(mail) }, true)
            allow(mail)
        }
        // Written behind the allow; wait for it, then a fresh state (a restarted launcher) still lets Mail through.
        runBlocking { withTimeout(5_000) { store.flow(Prefs.FocusAllowances).first { it.isNotEmpty() } } }
        val again = focus()
        again.settled({ isPaused(mail) }, false)
        again.settled({ pausedAppOf("com.mail", 0) }, null)
    }

    @Test fun aShortcutsAppIsFoundByPackageAndProfile() {
        configure()
        val focus = focus()
        focus.settled({ isPaused(mail) }, true)
        assertEquals(mail, focus.pausedAppOf("com.mail", 0))
        assertNull(focus.pausedAppOf("com.mail", 10))
        assertNull(focus.pausedAppOf("com.maps", 0))
    }

    @Test fun aStoredAppThatIsNotAKey_isSkipped_andNeverFoundAsAShortcutsApp() {
        configure()
        runBlocking { store.set(Prefs.FocusApps, setOf("not a key", mail.flatten(), "")) }
        val focus = focus()
        focus.settled({ pausedAppOf("com.mail", 0) }, mail)
        assertNull(focus.pausedAppOf("not a key", 0))
        assertTrue(focus.isPaused(mail))
    }

    @Test fun withNoFocusOn_nothingIsPaused_evenForChosenApps() {
        runBlocking { store.set(Prefs.FocusApps, setOf(mail.flatten())) }
        val focus = focus()
        focus.settled({ pausedAppOf("com.mail", 0) }, null)
        assertFalse(focus.isPaused(mail))
        assertNull("a prompt asked now has no end to name", focus.also { it.ask(mail, "Mail", Action.LaunchApp(mail)) }.prompt.value?.untilMillis)
    }
}
