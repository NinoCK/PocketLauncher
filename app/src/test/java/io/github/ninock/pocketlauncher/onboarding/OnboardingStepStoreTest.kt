package io.github.ninock.pocketlauncher.onboarding

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.github.ninock.pocketlauncher.core.onboarding.OnboardingStep
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.Collections

/** The first-run flow's one stored step, shared by home's layer and the setup screen (H2). */
class OnboardingStepStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings by lazy { SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("s.preferences_pb") }) }

    @After fun tearDown() = scope.cancel()

    private suspend fun stored(): OnboardingStep = settings.flow(Prefs.OnboardingStep).first()

    private suspend fun OnboardingStepStore.loaded(): OnboardingStep = withTimeout(5_000) { step.first { it != null }!! }

    @Test fun aFreshInstall_startsAtTheWelcome() = runBlocking {
        assertEquals(OnboardingStep.WELCOME, OnboardingStepStore(settings, scope).loaded())
    }

    @Test fun opens_atTheStoredStep() = runBlocking {
        assertTrue(settings.set(Prefs.OnboardingStep, OnboardingStep.HOME_APP))
        assertEquals(OnboardingStep.HOME_APP, OnboardingStepStore(settings, scope).loaded())
    }

    @Test fun aMove_isSeenAtOnce_andStored_soANewProcessResumesThere() = runBlocking {
        val store = OnboardingStepStore(settings, scope)
        store.loaded()
        store.moveTo(OnboardingStep.HOME_APP)
        // Both surfaces read this one flow: no disk round trip before the other sees the move.
        assertEquals(OnboardingStep.HOME_APP, store.step.value)
        withTimeout(5_000) { settings.flow(Prefs.OnboardingStep).first { it == OnboardingStep.HOME_APP } }
        // A new process (the role grant can bring one) reads it back.
        assertEquals(OnboardingStep.HOME_APP, OnboardingStepStore(settings, scope).loaded())
    }

    @Test fun quickMoves_areStoredInOrder_andTheFlowNeverGoesBack() = runBlocking {
        val store = OnboardingStepStore(settings, scope)
        store.loaded()
        val seen = Collections.synchronizedList(mutableListOf<OnboardingStep>())
        val watcher = scope.launch { store.step.collect { if (it != null) seen += it } }
        repeat(20) {
            store.moveTo(OnboardingStep.WELCOME)
            store.moveTo(OnboardingStep.HOME_APP)
        }
        store.moveTo(OnboardingStep.USAGE_ACCESS)
        store.moveTo(OnboardingStep.DONE)
        withTimeout(5_000) { settings.flow(Prefs.OnboardingStep).first { it == OnboardingStep.DONE } }
        // Every write has landed; the stored step and the shown one agree.
        assertEquals(OnboardingStep.DONE, store.step.value)
        assertEquals(OnboardingStep.DONE, stored())
        watcher.cancel()
        // Once at the last step, nothing older showed again.
        val last = seen.lastIndexOf(OnboardingStep.DONE)
        assertTrue(seen.drop(seen.indexOf(OnboardingStep.DONE)).all { it == OnboardingStep.DONE })
        assertEquals(seen.size - 1, last)
    }

    @Test fun aStoredStepChangedFromOutside_isFollowed() = runBlocking {
        val store = OnboardingStepStore(settings, scope)
        store.loaded()
        // A settings restore, or the test guard.
        assertTrue(settings.set(Prefs.OnboardingStep, OnboardingStep.USAGE_ACCESS))
        assertEquals(OnboardingStep.USAGE_ACCESS, withTimeout(5_000) { store.step.first { it == OnboardingStep.USAGE_ACCESS } })
    }

    @Test fun movingToTheStepShowing_writesNothing() = runBlocking {
        val written = Collections.synchronizedList(mutableListOf<Int>())
        val second = CompletableDeferred<Unit>()
        val counting = object : DataStore<Preferences> {
            override val data = flowOf(emptyPreferences())
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                written += written.size
                second.complete(Unit)
                return transform(emptyPreferences())
            }
        }
        val store = OnboardingStepStore(SettingsStore(counting), scope)
        store.loaded()
        // The step showing is a no-op; the next, real move is the first write. Writes are in order, so once it has
        // been attempted, any write for the first move would already be counted.
        store.moveTo(OnboardingStep.WELCOME)
        store.moveTo(OnboardingStep.HOME_APP)
        withTimeout(5_000) { second.await() }
        assertEquals(1, written.size)
    }

    @Test fun anUnreadableStore_startsAtTheWelcome_andAFailedWriteKeepsTheMove() = runBlocking {
        val attempted = CompletableDeferred<Unit>()
        val broken = object : DataStore<Preferences> {
            override val data = flow<Preferences> { throw IOException("unreadable") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                attempted.complete(Unit)
                throw IOException("No space left on device")
            }
        }
        val store = OnboardingStepStore(SettingsStore(broken), scope)
        assertEquals(OnboardingStep.WELCOME, store.loaded())
        store.moveTo(OnboardingStep.HOME_APP)
        withTimeout(5_000) { attempted.await() }
        // Not stored, but the flow goes on in this process; nothing threw.
        assertEquals(OnboardingStep.HOME_APP, store.step.value)
        assertFalse(scope.coroutineContext[kotlinx.coroutines.Job]!!.isCancelled)
    }
}
