package io.github.ninock.pocketlauncher.home

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import io.github.ninock.pocketlauncher.widgets.WidgetHost
import org.junit.rules.TemporaryFolder
import org.junit.runners.model.MultipleFailureException
import java.io.File

/** OwnerHomeGuard's backup logic: above all, a leftover backup that can't be put back is never replaced or pruned. */
class OwnerHomeBackupTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeHome(var layout: Layout, var hidden: Set<String>) : OwnerHome {
        var layoutStores = true
        var hiddenStores = true
        var putThrows: Throwable? = null
        val putLayouts = ArrayList<Layout>()
        val putHiddens = ArrayList<Set<String>>()

        override suspend fun layout() = layout

        override suspend fun hidden() = hidden

        override suspend fun putLayout(layout: Layout): Boolean {
            putThrows?.let { throw it }
            putLayouts += layout
            if (layoutStores) this.layout = layout
            return layoutStores
        }

        override suspend fun putHidden(hidden: Set<String>): Boolean {
            putHiddens += hidden
            if (hiddenStores) this.hidden = hidden
            return hiddenStores
        }
    }

    private fun layoutOf(vararg ids: String) = Layout(
        listOf(Page("p", 0)),
        ids.mapIndexed { i, id -> LayoutItem(id, ItemKind.APP, Container.Page("p"), Cell(i, 0), target = ItemTarget.app(AppKey("pkg.$id", "Main", 0))) },
    )

    private val owners = layoutOf("owner1", "owner2")
    private val testLayout = layoutOf("test")

    private fun backupFiles(dir: File): List<File> = File(dir, "test-owner-layout").listFiles()?.sortedBy { it.name }.orEmpty()

    /** A run that backed up [owners] and then died before restoring: its backup is left in [dir], home shows its test layout. */
    private fun deadRun(dir: File) = runBlocking {
        val home = FakeHome(owners, setOf("hidden.owner"))
        OwnerHomeBackup(dir, home).backUp()
    }

    @Test fun normalRun_backsUp_thenPutsBack_andDeletesTheBackup() = runBlocking {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, setOf("hidden.owner"))
        val backup = OwnerHomeBackup(dir, home)
        val owner = backup.backUp()
        assertEquals(owners, owner.layout)
        assertEquals(1, backupFiles(dir).size)
        // The test replaces the home.
        home.layout = testLayout
        home.hidden = setOf("hidden.test")
        assertTrue(backup.restore(owner))
        assertEquals(owners, home.layout)
        assertEquals(setOf("hidden.owner"), home.hidden)
        assertTrue(backupFiles(dir).isEmpty())
        assertFalse(File(dir, "test-owner-hidden.txt").exists())
    }

    @Test fun aLeftOverThatCantBePutBack_failsLoudly_andIsKeptUntouched() {
        val dir = tmp.newFolder()
        deadRun(dir)
        val before = backupFiles(dir)
        val bytes = before.map { it.readBytes() }
        val hiddenBytes = File(dir, "test-owner-hidden.txt").readBytes()
        // Home shows the dead run's test layout, and the layout store refuses the restore (read-only, say).
        val home = FakeHome(testLayout, setOf("hidden.test")).apply { layoutStores = false }
        try {
            runBlocking { OwnerHomeBackup(dir, home).backUp() }
            fail("the setup must fail when the leftover can't be put back")
        } catch (_: LeftOverBackupException) {
        }
        // The owner's backup is exactly as it was: not replaced by the test layout, not pruned.
        val after = backupFiles(dir)
        assertEquals(before.map { it.name }, after.map { it.name })
        after.forEachIndexed { i, file -> assertArrayEquals(bytes[i], file.readBytes()) }
        assertArrayEquals(hiddenBytes, File(dir, "test-owner-hidden.txt").readBytes())
        assertEquals("only the leftover was tried", listOf(owners), home.putLayouts)
        assertTrue("hidden apps aren't touched once the layout failed", home.putHiddens.isEmpty())
    }

    @Test fun leftOverHiddenAppsThatCantBePutBack_failLoudly_andKeepBothBackups() {
        val dir = tmp.newFolder()
        deadRun(dir)
        val before = backupFiles(dir).map { it.name to it.readBytes() }
        val home = FakeHome(testLayout, setOf("hidden.test")).apply { hiddenStores = false }
        try {
            runBlocking { OwnerHomeBackup(dir, home).backUp() }
            fail("the setup must fail when the leftover hidden apps can't be put back")
        } catch (_: LeftOverBackupException) {
        }
        val after = backupFiles(dir).map { it.name to it.readBytes() }
        assertEquals(before.map { it.first }, after.map { it.first })
        assertArrayEquals(before.single().second, after.single().second)
        assertEquals(setOf("hidden.owner"), File(dir, "test-owner-hidden.txt").readLines().toSet())
    }

    @Test fun aLeftOverPutBack_isTheOwner_andStaysTheBackup() = runBlocking {
        val dir = tmp.newFolder()
        deadRun(dir)
        val original = backupFiles(dir).single()
        val originalBytes = original.readBytes()
        val home = FakeHome(testLayout, setOf("hidden.test"))
        val backup = OwnerHomeBackup(dir, home)
        val owner = backup.backUp()
        assertEquals("the leftover, not the test layout home showed, is the owner's", owners, owner.layout)
        assertEquals(setOf("hidden.owner"), owner.hidden)
        assertEquals(owners, home.layout)
        // No fresh backup was taken over it.
        val now = backupFiles(dir).single()
        assertEquals(original.name, now.name)
        assertArrayEquals(originalBytes, now.readBytes())
        // And the run then ends normally.
        home.layout = testLayout
        assertTrue(backup.restore(owner))
        assertEquals(owners, home.layout)
        assertTrue(backupFiles(dir).isEmpty())
    }

    @Test fun aDamagedLeftOver_failsLoudly_andIsKept() {
        val dir = tmp.newFolder()
        val folder = File(dir, "test-owner-layout").apply { mkdirs() }
        val damaged = File(folder, "layout-1000.json").apply { writeText("{ not json") }
        val home = FakeHome(testLayout, emptySet())
        try {
            runBlocking { OwnerHomeBackup(dir, home).backUp() }
            fail("a damaged leftover must fail the setup")
        } catch (_: LeftOverBackupException) {
        }
        assertEquals(listOf(damaged.name), backupFiles(dir).map { it.name })
        assertEquals("{ not json", damaged.readText())
        assertTrue(home.putLayouts.isEmpty())
    }

    @Test fun aLeftOverWithoutHiddenApps_backsUpTheCurrentOnes() = runBlocking {
        val dir = tmp.newFolder()
        deadRun(dir)
        // The dead run died between the two backups: its test never started, so today's hidden apps are the owner's.
        File(dir, "test-owner-hidden.txt").delete()
        val home = FakeHome(owners, setOf("hidden.today"))
        val owner = OwnerHomeBackup(dir, home).backUp()
        assertEquals(setOf("hidden.today"), owner.hidden)
        assertEquals(setOf("hidden.today"), File(dir, "test-owner-hidden.txt").readLines().toSet())
        assertTrue(home.putHiddens.isEmpty())
    }

    private fun hold(dir: File) = File(dir, WidgetHost.SWEEP_HOLD_FILE)

    @Test fun theWidgetSweepIsHeld_fromTheBackupUntilTheOwnersHomeIsBack() = runBlocking {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, setOf("hidden.owner"))
        val backup = OwnerHomeBackup(dir, home)
        val owner = backup.backUp()
        assertTrue("held while a test layout may be stored", hold(dir).exists())
        home.layoutStores = false
        assertFalse(backup.restore(owner))
        assertTrue("still held: the owner's home isn't back", hold(dir).exists())
        home.layoutStores = true
        assertTrue(backup.restore(owner))
        assertFalse(hold(dir).exists())
    }

    @Test fun aDeadRun_leavesTheSweepHeld_untilALaterRunPutsTheOwnersHomeBack() {
        val dir = tmp.newFolder()
        deadRun(dir)
        assertTrue(hold(dir).exists())
        // The next run can't put the leftover back: the hold stays.
        val stuck = FakeHome(testLayout, emptySet()).apply { layoutStores = false }
        try {
            runBlocking { OwnerHomeBackup(dir, stuck).backUp() }
            fail("the setup must fail")
        } catch (_: LeftOverBackupException) {
        }
        assertTrue(hold(dir).exists())
        // A run that can: held through its test, released at its end.
        val home = FakeHome(testLayout, emptySet())
        val backup = OwnerHomeBackup(dir, home)
        val owner = runBlocking { backup.backUp() }
        assertTrue(hold(dir).exists())
        assertTrue(runBlocking { backup.restore(owner) })
        assertFalse(hold(dir).exists())
    }

    @Test fun aRestoreThatFails_keepsTheBackupForTheNextRun() = runBlocking {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, setOf("hidden.owner"))
        val backup = OwnerHomeBackup(dir, home)
        val owner = backup.backUp()
        home.layout = testLayout
        home.layoutStores = false
        assertFalse(backup.restore(owner))
        assertEquals(1, backupFiles(dir).size)
        assertTrue(File(dir, "test-owner-hidden.txt").exists())
    }
    /** Runs the guard's steps without a timeout. */
    private object Direct : Blocking {
        override fun <T> run(block: suspend () -> T): T = runBlocking { block() }
    }

    private fun backupKept(dir: File) {
        assertEquals("the backup is kept", 1, backupFiles(dir).size)
        assertTrue("the hidden apps' backup is kept", File(dir, "test-owner-hidden.txt").exists())
        assertTrue("the sweep stays held", hold(dir).exists())
    }

    @Test fun guard_aPassingTest_putsTheHomeBack_andLeavesNothingBehind() {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, setOf("hidden.owner"))
        OwnerHomeBackup(dir, home).guard("test", Direct) { home.layout = testLayout }
        assertEquals(owners, home.layout)
        assertTrue(backupFiles(dir).isEmpty())
        assertFalse(hold(dir).exists())
    }

    @Test fun guard_aPassingTestWhoseRestoreIsRefused_failsTheRun_andKeepsTheBackupAndTheHold() {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, setOf("hidden.owner"))
        try {
            OwnerHomeBackup(dir, home).guard("test", Direct) {
                home.layout = testLayout
                home.layoutStores = false
            }
            fail("a run whose restore failed must not pass")
        } catch (_: OwnerHomeNotRestoredException) {
        }
        backupKept(dir)
    }

    @Test fun guard_aRestoreThatThrows_failsTheRun_andKeepsTheBackup() {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, setOf("hidden.owner"))
        val timeout = IllegalStateException("timed out")
        try {
            OwnerHomeBackup(dir, home).guard("test", Direct) { home.putThrows = timeout }
            fail("a run whose restore threw must not pass")
        } catch (e: OwnerHomeNotRestoredException) {
            assertTrue(e.cause === timeout)
        }
        backupKept(dir)
    }

    @Test fun guard_aFailingTestWhoseRestoreFails_reportsBoth_theTestFirst() {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, setOf("hidden.owner"))
        val testFailure = AssertionError("the test's own failure")
        try {
            OwnerHomeBackup(dir, home).guard("test", Direct) {
                home.hiddenStores = false
                throw testFailure
            }
            fail("both failures must be reported")
        } catch (e: MultipleFailureException) {
            assertTrue(e.failures[0] === testFailure)
            assertTrue(e.failures[1] is OwnerHomeNotRestoredException)
        }
        backupKept(dir)
    }

    @Test fun guard_aFailingTest_stillPutsTheHomeBack_andReportsOnlyItsFailure() {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, setOf("hidden.owner"))
        val testFailure = AssertionError("the test's own failure")
        try {
            OwnerHomeBackup(dir, home).guard("test", Direct) {
                home.layout = testLayout
                throw testFailure
            }
            fail()
        } catch (e: AssertionError) {
            assertTrue(e === testFailure)
        }
        assertEquals(owners, home.layout)
        assertTrue(backupFiles(dir).isEmpty())
        assertFalse(hold(dir).exists())
    }
}
