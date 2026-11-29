package io.github.ninock.pocketlauncher.home

import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.onboarding.OnboardingStep
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.data.PanelEditResult
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * Keeps the phone owner's home safe from tests that replace it or change settings (the tests run on a daily-driver
 * phone):
 * - before the test, the owner's layout, the left panel's cards and the whole settings store (hidden apps, labels,
 *   "Search with", gestures, the panel's mode and the rest) are written to a backup in the app's files;
 * - after it, whatever happened, they are put back and the backup is deleted;
 * - if a backup is still there when a test starts, an earlier run died before restoring (a crash, a timeout, a
 *   killed process), so it is restored first. If that fails, the test setup fails and the backup is kept untouched:
 *   it is never replaced by a fresh one (which would hold the dead run's test layout) or pruned;
 * - if putting the owner's home back fails at the end (refused, or timed out), the test fails loudly, even when its
 *   own body passed, and the backup and the widget-sweep hold stay for the next run.
 *
 * The first-run flow (spec §5.1) would cover home in every test that launches it, so once the owner's home is backed
 * up the guard marks the flow as finished ([onboarded], the default) before the test starts; the onboarding test asks
 * for it unfinished instead, at [onboardingStep] (the welcome unless a test resumes it elsewhere). Either way the
 * owner's own flag and step come back with the rest of the settings. The home screen lock (I4) is turned off for the
 * test the same way, since it refuses every layout change; the owner's own setting comes back after.
 *
 * The logic is [OwnerHomeBackup]'s (JVM-tested). Put this rule outside the activity rule (`RuleChain` or a lower
 * `order`), so it wraps the whole test, the activity's launch included.
 */
class OwnerHomeGuard(
    private val onboarded: Boolean = true,
    private val onboardingStep: OnboardingStep = OnboardingStep.WELCOME,
) : TestRule {
    private val app = ApplicationProvider.getApplicationContext<PocketLauncherApp>()
    private val backup = OwnerHomeBackup(app.filesDir, GraphOwnerHome(app.graph))

    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() = backup.guard(description.displayName, Timed) {
            check(Timed.run { app.graph.settings.set(Prefs.OnboardingDone, onboarded) }) { "the first-run flag couldn't be set" }
            check(Timed.run { app.graph.settings.set(Prefs.OnboardingStep, onboardingStep) }) { "the first-run step couldn't be set" }
            // I4: an owner who locked their home screen would refuse every edit a test makes; it comes back after.
            check(Timed.run { app.graph.settings.set(Prefs.LockHome, false) }) { "the home screen lock couldn't be turned off" }
            // The process's one copy of the step follows the store; wait until it has, so the test opens there.
            Timed.run { app.graph.onboarding.step.first { it == onboardingStep } }
            base.evaluate()
        }
    }

    private object Timed : Blocking {
        override fun <T> run(block: suspend () -> T): T = runBlocking { withTimeout(TIMEOUT_MS) { block() } }
    }

    private class GraphOwnerHome(private val graph: AppGraph) : OwnerHome {
        override suspend fun layout(): Layout = graph.layout.awaitLoaded()

        override suspend fun settings(): Map<String, Any> = graph.settings.readAll()

        override suspend fun putLayout(layout: Layout): Boolean = graph.layout.reset(layout)

        override suspend fun panelCards(): List<PanelCard>? = graph.layout.panelCards()

        // Through the one writer, straight to the stored cards: widget ids a test's cards held are left to the sweep.
        override suspend fun putPanelCards(cards: List<PanelCard>): Boolean = when (graph.layout.editPanel { cards }) {
            is PanelEditResult.Saved, is PanelEditResult.Unchanged -> true
            is PanelEditResult.NotPossible, is PanelEditResult.Refused -> false
        }

        override suspend fun putSettings(settings: Map<String, Any>): Boolean = graph.settings.replaceAll(settings)
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
