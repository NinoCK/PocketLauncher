package io.github.ninock.pocketlauncher.home

import android.util.Log
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.data.LayoutSnapshots
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.File

/**
 * Keeps the phone owner's home safe from tests that replace it (the tests run on a daily-driver phone):
 * - before the test, the owner's layout and hidden apps are written to a backup in the app's files;
 * - after it, in a `finally`, whatever happened, they are put back and the backup is deleted;
 * - if a backup is still there when a test starts, an earlier run died before restoring (a crash, a timeout, a
 *   killed process), so it is restored first.
 *
 * Put it outside the activity rule (`RuleChain` or a lower `order`), so it wraps the whole test.
 */
class OwnerHomeGuard : TestRule {
    private val app = ApplicationProvider.getApplicationContext<PocketLauncherApp>()
    private val graph get() = app.graph
    private val layoutBackup = LayoutSnapshots(File(app.filesDir, "test-owner-layout"), keep = 1)
    private val hiddenBackup = File(app.filesDir, "test-owner-hidden.txt")

    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val owner = runBlocking { withTimeout(TIMEOUT_MS) { backUp() } }
            try {
                base.evaluate()
            } finally {
                runBlocking { withTimeout(TIMEOUT_MS) { restore(owner) } }
            }
        }
    }

    private suspend fun backUp(): Owner {
        // An earlier run that died mid-test left its backup: that, not what home shows now, is the owner's.
        val leftOver = layoutBackup.newest()
        if (leftOver != null) {
            Log.w(TAG, "Restoring the owner's home left behind by an interrupted test run")
            graph.layout.reset(leftOver)
            if (hiddenBackup.exists()) graph.settings.set(Prefs.HiddenApps, readHidden())
        }
        val owner = Owner(graph.layout.awaitLoaded(), graph.settings.flow(Prefs.HiddenApps).first())
        layoutBackup.write(owner.layout)
        hiddenBackup.writeText(owner.hidden.joinToString("\n"))
        return owner
    }

    private suspend fun restore(owner: Owner) {
        val layoutBack = graph.layout.reset(owner.layout)
        val hiddenBack = graph.settings.set(Prefs.HiddenApps, owner.hidden)
        // Kept for the next run to retry when putting them back failed.
        if (layoutBack && hiddenBack) {
            layoutBackup.files().forEach { it.delete() }
            hiddenBackup.delete()
        } else {
            Log.e(TAG, "The owner's home could not be put back; the next test run will retry")
        }
    }

    private fun readHidden(): Set<String> = hiddenBackup.readLines().filter { it.isNotBlank() }.toSet()

    private class Owner(val layout: Layout, val hidden: Set<String>)

    private companion object {
        const val TAG = "OwnerHomeGuard"
        const val TIMEOUT_MS = 20_000L
    }
}
