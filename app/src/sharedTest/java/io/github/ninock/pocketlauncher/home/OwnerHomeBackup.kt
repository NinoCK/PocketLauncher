package io.github.ninock.pocketlauncher.home

import android.util.Log
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.data.LayoutSnapshots
import io.github.ninock.pocketlauncher.widgets.WidgetHost
import org.junit.runners.model.MultipleFailureException
import java.io.File

/** The phone owner's home as [OwnerHomeBackup] sees it: read it, and put it back. */
interface OwnerHome {
    suspend fun layout(): Layout

    suspend fun hidden(): Set<String>

    /** Stores [layout] as home's layout; false when it could not be stored. */
    suspend fun putLayout(layout: Layout): Boolean

    /** Stores [hidden] as the hidden apps; false when they could not be stored. */
    suspend fun putHidden(hidden: Set<String>): Boolean
}

/** Runs a suspending block to its end from a test thread: the guard's `runBlocking`, with a timeout. */
interface Blocking {
    fun <T> run(block: suspend () -> T): T
}

/** What the owner's home was before a test: put back afterwards. */
class OwnerHomeState(val layout: Layout, val hidden: Set<String>)

/** A backup left by an earlier run could not be put back. It is kept, untouched, for the next run to retry. */
class LeftOverBackupException(message: String) : IllegalStateException(message)

/**
 * The owner's home could not be put back after a test (a store refused it, or the restore threw or timed out). The run
 * must fail: the backup and the widget-sweep hold stay in place, and the next guarded run retries.
 */
class OwnerHomeNotRestoredException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/**
 * The backup logic of `OwnerHomeGuard` (androidTest), kept apart so the JVM tests cover it too: the owner's layout and
 * hidden apps are written to [dir] before a test that replaces them, and put back after it.
 *
 * A backup still in [dir] when a test starts was left by a run that died midway (a crash, a timeout, a killed
 * process). It, not what home shows now (the dead run's test layout), is the owner's. So it is put back first, and
 * it is never replaced or pruned while it may be the only copy of the owner's home:
 * - put back fine: it stays as the backup, and the test runs;
 * - can't be read or put back: the test setup fails loudly, and the backup stays exactly as it was.
 *
 * While a test layout may be stored, the launcher's widget sweep is held ([hold], a file named
 * [WidgetHost.SWEEP_HOLD_FILE] in [dir], the app's files folder): a process started meanwhile (the run died, and
 * Android restarted the launcher as home) must not delete the owner's widget ids because the test layout doesn't
 * reference them. The hold is written before anything else and removed only once the owner's home is back, so a dead
 * run leaves it until a later run puts the owner's home back.
 */
class OwnerHomeBackup(dir: File, private val home: OwnerHome, private val hold: File = File(dir, WidgetHost.SWEEP_HOLD_FILE)) {
    private val layoutBackup = LayoutSnapshots(File(dir, "test-owner-layout"), keep = 1)
    private val hiddenBackup = File(dir, "test-owner-hidden.txt")

    /** Before a test: the owner's home, backed up (or restored from a leftover backup, which then stays the backup). */
    suspend fun backUp(): OwnerHomeState {
        hold.writeText("Held by OwnerHomeGuard until the owner's home is put back\n")
        if (layoutBackup.files().isNotEmpty()) return restoreLeftOver()
        val owner = OwnerHomeState(home.layout(), home.hidden())
        layoutBackup.write(owner.layout)
        writeHidden(owner.hidden)
        return owner
    }

    /**
     * After a test: puts [owner] back. The backup is deleted only once both the layout and the hidden apps are back;
     * otherwise it is kept for the next run, and this returns false.
     */
    suspend fun restore(owner: OwnerHomeState): Boolean {
        val layoutBack = home.putLayout(owner.layout)
        val hiddenBack = home.putHidden(owner.hidden)
        if (!layoutBack || !hiddenBack) {
            Log.e(TAG, "The owner's home could not be put back; the next test run will retry")
            return false
        }
        layoutBackup.files().forEach { it.delete() }
        hiddenBackup.delete()
        hold.delete()
        return true
    }

    /**
     * Runs [test] between [backUp] and [restore], each run through [blocking] (the guard's `runBlocking` with a
     * timeout), and puts the owner's home back whatever the test did. A restore that fails, by returning false or by
     * throwing (a timeout, say), fails the run with [OwnerHomeNotRestoredException]: a green run must mean the owner's
     * home is back. The backup and the hold then stay for the next run. When the test failed too, both failures are
     * reported, the test's first.
     */
    fun guard(test: String, blocking: Blocking, body: () -> Unit) {
        val owner = blocking.run { backUp() }
        val failures = ArrayList<Throwable>()
        try {
            body()
        } catch (t: Throwable) {
            failures += t
        }
        val notBack = try {
            if (blocking.run { restore(owner) }) null else OwnerHomeNotRestoredException(notRestored(test))
        } catch (t: Throwable) {
            OwnerHomeNotRestoredException(notRestored(test), t)
        }
        if (notBack != null) {
            Log.e(TAG, notBack.message, notBack.cause)
            failures += notBack
        }
        MultipleFailureException.assertEmpty(failures)
    }

    private fun notRestored(test: String) =
        "$test: the owner's home could not be put back. Its backup (${layoutBackup.files().firstOrNull()?.parent}) and the " +
            "widget-sweep hold are kept; the next guarded run puts it back"

    private suspend fun restoreLeftOver(): OwnerHomeState {
        Log.w(TAG, "Restoring the owner's home left behind by an interrupted test run")
        val layout = layoutBackup.newest()
            ?: throw LeftOverBackupException("The owner's home backup in ${layoutBackup.files().first().parent} can't be read; it was kept")
        // Without a hidden-apps backup the earlier run died before its test started, so the hidden apps are the
        // owner's as they are: they are backed up now, beside the leftover layout.
        val savedHidden = if (hiddenBackup.exists()) readHidden() else null
        if (!home.putLayout(layout)) {
            throw LeftOverBackupException("The owner's home left by an interrupted run could not be put back; the backup was kept")
        }
        if (savedHidden != null && !home.putHidden(savedHidden)) {
            throw LeftOverBackupException("The owner's hidden apps left by an interrupted run could not be put back; the backup was kept")
        }
        val hidden = savedHidden ?: home.hidden().also(::writeHidden)
        return OwnerHomeState(layout, hidden)
    }

    private fun writeHidden(hidden: Set<String>) = hiddenBackup.writeText(hidden.joinToString("\n"))

    private fun readHidden(): Set<String> = hiddenBackup.readLines().filter { it.isNotBlank() }.toSet()

    private companion object {
        const val TAG = "OwnerHomeGuard"
    }
}
