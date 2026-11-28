package io.github.ninock.pocketlauncher.onboarding

import io.github.ninock.pocketlauncher.core.onboarding.OnboardingStep
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The first-run flow's step (spec §5.1), kept in ONE stored place, [Prefs.OnboardingStep], that both surfaces read and
 * write: home's in-tree layer and the setup screen. So the flow survives the new task, window or process that granting
 * the home role can bring (the owner's phone went back to the welcome), and the two surfaces never show different
 * steps.
 *
 * In memory it is one [StateFlow] for the whole process, so a step taken on one surface is seen by the other at once,
 * not after a disk round trip. Every change is stored in order, the latest last, off the main thread. A stored value
 * changed from outside (a settings restore, the test guard) is followed too, but only while none of this store's own
 * moves is on its way to the disk, so a late read never takes the flow back a step.
 */
class OnboardingStepStore(private val settings: SettingsStore, private val scope: CoroutineScope) {
    private val lock = Any()
    private val writes = Mutex()

    /** This store's moves still being written; guarded by [lock]. */
    private var pending = 0

    /** Bumped by every move; guarded by [lock]. A read taken before a move is stale once it lands. */
    private var moves = 0L

    private val _step = MutableStateFlow<OnboardingStep?>(null)

    /** The step the flow has reached; null until the stored one has been read. */
    val step: StateFlow<OnboardingStep?> = _step.asStateFlow()

    private val stored: Flow<OnboardingStep> = settings.flow(Prefs.OnboardingStep)
        // An unreadable store starts the flow at its first step rather than taking the process down.
        .catch { emit(Prefs.OnboardingStep.default) }

    init {
        scope.launch {
            stored.collect {
                // The emission may be older than a write that has landed since: read what is stored now.
                // Only when none of this store's moves is being written at the start either: a write that lands during
                // the read would otherwise let the older value through.
                val (seen, idle) = synchronized(lock) { moves to (pending == 0) }
                if (!idle) return@collect
                val latest = stored.first()
                synchronized(lock) { if (pending == 0 && moves == seen) _step.value = latest }
            }
        }
    }

    /** The flow moved to [step]: every surface shows it at once, and it is stored. */
    fun moveTo(step: OnboardingStep) {
        synchronized(lock) {
            if (_step.value == step) return
            pending++
            moves++
            _step.value = step
        }
        scope.launch {
            try {
                // Whatever is latest when this write's turn comes; SettingsStore.set never throws.
                writes.withLock { _step.value?.let { settings.set(Prefs.OnboardingStep, it) } }
            } finally {
                synchronized(lock) { pending-- }
            }
        }
    }
}
