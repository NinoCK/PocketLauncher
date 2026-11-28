package io.github.ninock.pocketlauncher.home

import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * Keeps the phone owner's home safe from tests that replace it (the tests run on a daily-driver phone):
 * - before the test, the owner's layout and hidden apps are written to a backup in the app's files;
 * - after it, whatever happened, they are put back and the backup is deleted;
 * - if a backup is still there when a test starts, an earlier run died before restoring (a crash, a timeout, a
 *   killed process), so it is restored first. If that fails, the test setup fails and the backup is kept untouched:
 *   it is never replaced by a fresh one (which would hold the dead run's test layout) or pruned;
 * - if putting the owner's home back fails at the end (refused, or timed out), the test fails loudly, even when its
 *   own body passed, and the backup and the widget-sweep hold stay for the next run.
 *
 * The logic is [OwnerHomeBackup]'s (JVM-tested). Put this rule outside the activity rule (`RuleChain` or a lower
 * `order`), so it wraps the whole test.
 */
class OwnerHomeGuard : TestRule {
    private val app = ApplicationProvider.getApplicationContext<PocketLauncherApp>()
    private val backup = OwnerHomeBackup(app.filesDir, GraphOwnerHome(app.graph))

    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() = backup.guard(description.displayName, Timed) { base.evaluate() }
    }

    private object Timed : Blocking {
        override fun <T> run(block: suspend () -> T): T = runBlocking { withTimeout(TIMEOUT_MS) { block() } }
    }

    private class GraphOwnerHome(private val graph: AppGraph) : OwnerHome {
        override suspend fun layout(): Layout = graph.layout.awaitLoaded()

        override suspend fun hidden(): Set<String> = graph.settings.flow(Prefs.HiddenApps).first()

        override suspend fun putLayout(layout: Layout): Boolean = graph.layout.reset(layout)

        override suspend fun putHidden(hidden: Set<String>): Boolean = graph.settings.set(Prefs.HiddenApps, hidden)
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
