package io.github.ninock.pocketlauncher.home

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.widgets.WidgetHost
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runners.model.MultipleFailureException
import java.io.File

/**
 * OwnerHomeGuard's backup logic: above all, a leftover backup that can't be put back is never replaced or pruned; and
 * the owner's settings come back as well as the layout.
 */
class OwnerHomeBackupTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeHome(var layout: Layout, var settings: Map<String, Any>, var panel: List<PanelCard>? = emptyList()) : OwnerHome {
        var layoutStores = true
        var settingsStore = true
        var panelStores = true
        var putThrows: Throwable? = null
        val putLayouts = ArrayList<Layout>()
        val putSettings = ArrayList<Map<String, Any>>()
        val putPanels = ArrayList<List<PanelCard>>()

        override suspend fun layout() = layout

        override suspend fun panelCards() = panel

        override suspend fun putPanelCards(cards: List<PanelCard>): Boolean {
            putPanels += cards
            if (panelStores) panel = cards
            return panelStores
        }

        override suspend fun settings() = settings

        override suspend fun putLayout(layout: Layout): Boolean {
            putThrows?.let { throw it }
            putLayouts += layout
            if (layoutStores) this.layout = layout
            return layoutStores
        }

        override suspend fun putSettings(settings: Map<String, Any>): Boolean {
            putSettings += settings
            if (settingsStore) this.settings = settings
            return settingsStore
        }
    }

    private fun layoutOf(vararg ids: String) = Layout(
        listOf(Page("p", 0)),
        ids.mapIndexed { i, id -> LayoutItem(id, ItemKind.APP, Container.Page("p"), Cell(i, 0), target = ItemTarget.app(AppKey("pkg.$id", "Main", 0))) },
    )

    private val owners = layoutOf("owner1", "owner2")
    private val testLayout = layoutOf("test")

    /** The owner's settings: hidden apps, "Search with" and the rest, of several types. */
    private val ownerSettings = mapOf<String, Any>(
        "hidden_apps" to setOf("hidden.owner"),
        "search_provider" to "POCKET_SEARCH",
        "icon_size_percent" to 100,
        "show_labels" to false,
    )

    /** What a test leaves: other values, and a setting the owner never had. */
    private val testSettings = mapOf<String, Any>(
        "hidden_apps" to setOf("hidden.test"),
        "search_provider" to "BUILT_IN",
        "double_tap" to "LOCK_SCREEN",
    )

    private fun backupFiles(dir: File): List<File> = File(dir, "test-owner-layout").listFiles()?.sortedBy { it.name }.orEmpty()

    private fun settingsFile(dir: File) = File(dir, OwnerHomeBackup.SETTINGS_FILE)

    private fun hold(dir: File) = File(dir, WidgetHost.SWEEP_HOLD_FILE)

    /** A run that backed up the owner's home and then died before restoring: its backup is left in [dir]. */
    private fun deadRun(dir: File) = runBlocking {
        OwnerHomeBackup(dir, FakeHome(owners, ownerSettings)).backUp()
    }

    @Test fun normalRun_backsUp_thenPutsTheLayoutAndTheSettingsBack_andDeletesTheBackup() = runBlocking {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, ownerSettings)
        val backup = OwnerHomeBackup(dir, home)
        val owner = backup.backUp()
        assertEquals(owners, owner.layout)
        assertEquals(ownerSettings, owner.settings)
        assertEquals(1, backupFiles(dir).size)
        assertTrue(settingsFile(dir).exists())
        // The test replaces the home and changes settings.
        home.layout = testLayout
        home.settings = testSettings
        assertTrue(backup.restore(owner))
        assertEquals(owners, home.layout)
        assertEquals("every setting back, and the test's extra one gone", ownerSettings, home.settings)
        assertTrue(backupFiles(dir).isEmpty())
        assertFalse(settingsFile(dir).exists())
    }

    @Test fun aLeftOverThatCantBePutBack_failsLoudly_andIsKeptUntouched() {
        val dir = tmp.newFolder()
        deadRun(dir)
        val before = backupFiles(dir)
        val bytes = before.map { it.readBytes() }
        val settingsBytes = settingsFile(dir).readBytes()
        // Home shows the dead run's test home, and the layout store refuses the restore (read-only, say).
        val home = FakeHome(testLayout, testSettings).apply { layoutStores = false }
        try {
            runBlocking { OwnerHomeBackup(dir, home).backUp() }
            fail("the setup must fail when the leftover can't be put back")
        } catch (_: LeftOverBackupException) {
        }
        // The owner's backup is exactly as it was: not replaced by the test home, not pruned.
        val after = backupFiles(dir)
        assertEquals(before.map { it.name }, after.map { it.name })
        after.forEachIndexed { i, file -> assertArrayEquals(bytes[i], file.readBytes()) }
        assertArrayEquals(settingsBytes, settingsFile(dir).readBytes())
        assertEquals("only the leftover was tried", listOf(owners), home.putLayouts)
        assertTrue("settings aren't touched once the layout failed", home.putSettings.isEmpty())
    }

    @Test fun leftOverSettingsThatCantBePutBack_failLoudly_andKeepBothBackups() {
        val dir = tmp.newFolder()
        deadRun(dir)
        val before = backupFiles(dir).map { it.name to it.readBytes() }
        val settingsBytes = settingsFile(dir).readBytes()
        val home = FakeHome(testLayout, testSettings).apply { settingsStore = false }
        try {
            runBlocking { OwnerHomeBackup(dir, home).backUp() }
            fail("the setup must fail when the leftover settings can't be put back")
        } catch (_: LeftOverBackupException) {
        }
        val after = backupFiles(dir).map { it.name to it.readBytes() }
        assertEquals(before.map { it.first }, after.map { it.first })
        assertArrayEquals(before.single().second, after.single().second)
        assertArrayEquals(settingsBytes, settingsFile(dir).readBytes())
        assertEquals(listOf(ownerSettings), home.putSettings)
    }

    @Test fun aLeftOverPutBack_isTheOwner_settingsIncluded_andStaysTheBackup() = runBlocking {
        val dir = tmp.newFolder()
        deadRun(dir)
        val original = backupFiles(dir).single()
        val originalBytes = original.readBytes()
        val settingsBytes = settingsFile(dir).readBytes()
        val home = FakeHome(testLayout, testSettings)
        val backup = OwnerHomeBackup(dir, home)
        val owner = backup.backUp()
        assertEquals("the leftover, not the test layout home showed, is the owner's", owners, owner.layout)
        assertEquals("and the leftover settings, not the dead run's", ownerSettings, owner.settings)
        assertEquals(owners, home.layout)
        assertEquals(ownerSettings, home.settings)
        // No fresh backup was taken over it.
        val now = backupFiles(dir).single()
        assertEquals(original.name, now.name)
        assertArrayEquals(originalBytes, now.readBytes())
        assertArrayEquals(settingsBytes, settingsFile(dir).readBytes())
        // And the run then ends normally.
        home.layout = testLayout
        home.settings = testSettings
        assertTrue(backup.restore(owner))
        assertEquals(owners, home.layout)
        assertEquals(ownerSettings, home.settings)
        assertTrue(backupFiles(dir).isEmpty())
        assertFalse(settingsFile(dir).exists())
    }

    @Test fun aDamagedLeftOver_failsLoudly_andIsKept() {
        val dir = tmp.newFolder()
        val folder = File(dir, "test-owner-layout").apply { mkdirs() }
        val damaged = File(folder, "layout-1000.json").apply { writeText("{ not json") }
        val home = FakeHome(testLayout, emptyMap())
        try {
            runBlocking { OwnerHomeBackup(dir, home).backUp() }
            fail("a damaged leftover must fail the setup")
        } catch (_: LeftOverBackupException) {
        }
        assertEquals(listOf(damaged.name), backupFiles(dir).map { it.name })
        assertEquals("{ not json", damaged.readText())
        assertTrue(home.putLayouts.isEmpty())
    }

    @Test fun aDamagedLeftOverSettingsBackup_failsLoudly_beforeAnythingIsPutBack_andIsKept() {
        val dir = tmp.newFolder()
        deadRun(dir)
        settingsFile(dir).writeText("{\"hidden_apps\": {\"type\": \"strings\"")
        val home = FakeHome(testLayout, testSettings)
        try {
            runBlocking { OwnerHomeBackup(dir, home).backUp() }
            fail("a damaged settings backup must fail the setup")
        } catch (_: LeftOverBackupException) {
        }
        assertEquals("{\"hidden_apps\": {\"type\": \"strings\"", settingsFile(dir).readText())
        assertTrue(home.putLayouts.isEmpty())
        assertTrue(home.putSettings.isEmpty())
        assertEquals(1, backupFiles(dir).size)
    }

    @Test fun aLeftOverWithoutSettings_backsUpTheCurrentOnes() = runBlocking {
        val dir = tmp.newFolder()
        deadRun(dir)
        // The dead run died between the two backups: its test never began, so today's settings are the owner's.
        settingsFile(dir).delete()
        val today = ownerSettings + ("theme_mode" to "DARK")
        val home = FakeHome(owners, today)
        val owner = OwnerHomeBackup(dir, home).backUp()
        assertEquals(today, owner.settings)
        assertEquals(today, OwnerHomeBackup.decodeSettings(settingsFile(dir).readText()))
        assertTrue(home.putSettings.isEmpty())
    }

    @Test fun settings_roundTripThroughTheBackup_withEveryType() {
        val all = mapOf<String, Any>(
            "b" to true,
            "i" to 7,
            "l" to 9_000_000_000L,
            "f" to 0.25f,
            "d" to 1e-3,
            "s" to "text with \"quotes\" and ünïcödé",
            "set" to setOf("a", "b"),
            "empty" to emptySet<String>(),
        )
        val back = OwnerHomeBackup.decodeSettings(OwnerHomeBackup.encodeSettings(all + ("bytes" to byteArrayOf(0, 1, -1))))
        assertEquals(all, back - "bytes")
        assertTrue((back["bytes"] as ByteArray).contentEquals(byteArrayOf(0, 1, -1)))
        // Types are kept: an Int doesn't come back as a Long, nor a Float as a Double.
        assertTrue(back["i"] is Int)
        assertTrue(back["l"] is Long)
        assertTrue(back["f"] is Float)
    }

    @Test fun theWidgetSweepIsHeld_fromTheBackupUntilTheOwnersHomeIsBack() = runBlocking {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, ownerSettings)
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
        val stuck = FakeHome(testLayout, emptyMap()).apply { layoutStores = false }
        try {
            runBlocking { OwnerHomeBackup(dir, stuck).backUp() }
            fail("the setup must fail")
        } catch (_: LeftOverBackupException) {
        }
        assertTrue(hold(dir).exists())
        // A run that can: held through its test, released at its end.
        val home = FakeHome(testLayout, emptyMap())
        val backup = OwnerHomeBackup(dir, home)
        val owner = runBlocking { backup.backUp() }
        assertTrue(hold(dir).exists())
        assertTrue(runBlocking { backup.restore(owner) })
        assertFalse(hold(dir).exists())
    }

    // The left panel's cards (Milestone F's PanelTest seeds them on a first open).

    private val ownerCards = listOf(
        PanelCard("cal", PanelCardKind.CALENDAR, position = 0),
        PanelCard("w", PanelCardKind.WIDGET, widgetId = 7, widgetProvider = "pkg.w/pkg.w.W", heightDp = 200, position = 1),
    )
    private val testCards = listOf(PanelCard("m", PanelCardKind.MEDIA, position = 0), PanelCard("c", PanelCardKind.CALENDAR, position = 1))

    @Test fun panelCards_areBackedUpWithTheLayout_andPutBack() = runBlocking {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, ownerSettings, ownerCards)
        val backup = OwnerHomeBackup(dir, home)
        val owner = backup.backUp()
        assertEquals(ownerCards, owner.panelCards)
        assertEquals("one file holds the layout and the cards", 1, backupFiles(dir).size)
        home.panel = testCards
        assertTrue(backup.restore(owner))
        assertEquals(ownerCards, home.panel)
        assertTrue(backupFiles(dir).isEmpty())
    }

    @Test fun cardsThatCantBePutBack_failTheRestore_andKeepTheBackup() = runBlocking {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, ownerSettings, ownerCards)
        val backup = OwnerHomeBackup(dir, home)
        val owner = backup.backUp()
        home.panel = testCards
        home.panelStores = false
        assertFalse(backup.restore(owner))
        assertEquals(1, backupFiles(dir).size)
        assertTrue(settingsFile(dir).exists())
        assertTrue("the sweep stays held", hold(dir).exists())
    }

    @Test fun unknownCards_areLeftAsTheyAre() = runBlocking {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, ownerSettings, panel = null)
        val backup = OwnerHomeBackup(dir, home)
        val owner = backup.backUp()
        home.panel = testCards
        assertTrue(backup.restore(owner))
        assertTrue("nothing put over them", home.putPanels.isEmpty())
        assertEquals(testCards, home.panel)
    }

    @Test fun aLeftOversCards_comeBackBeforeTheTest() = runBlocking {
        val dir = tmp.newFolder()
        OwnerHomeBackup(dir, FakeHome(owners, ownerSettings, ownerCards)).backUp()
        // The dead run left its test cards; the next run puts the owner's back first, and again at its end.
        val home = FakeHome(testLayout, testSettings, testCards)
        val backup = OwnerHomeBackup(dir, home)
        val owner = backup.backUp()
        assertEquals(ownerCards, home.panel)
        assertEquals(ownerCards, owner.panelCards)
        home.panel = testCards
        assertTrue(backup.restore(owner))
        assertEquals(ownerCards, home.panel)
    }

    @Test fun aLeftOversCardsThatCantBePutBack_failLoudly_andKeepTheBackup() {
        val dir = tmp.newFolder()
        runBlocking { OwnerHomeBackup(dir, FakeHome(owners, ownerSettings, ownerCards)).backUp() }
        val before = backupFiles(dir).map { it.name to it.readBytes() }
        val home = FakeHome(testLayout, testSettings, testCards).apply { panelStores = false }
        try {
            runBlocking { OwnerHomeBackup(dir, home).backUp() }
            fail("the setup must fail when the leftover cards can't be put back")
        } catch (_: LeftOverBackupException) {
        }
        val after = backupFiles(dir).map { it.name to it.readBytes() }
        assertEquals(before.map { it.first }, after.map { it.first })
        assertArrayEquals(before.single().second, after.single().second)
    }

    @Test fun aRestoreThatFails_keepsTheBackupForTheNextRun() = runBlocking {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, ownerSettings)
        val backup = OwnerHomeBackup(dir, home)
        val owner = backup.backUp()
        home.layout = testLayout
        home.settingsStore = false
        assertFalse(backup.restore(owner))
        assertEquals(1, backupFiles(dir).size)
        assertTrue(settingsFile(dir).exists())
    }

    /** Runs the guard's steps without a timeout. */
    private object Direct : Blocking {
        override fun <T> run(block: suspend () -> T): T = runBlocking { block() }
    }

    private fun backupKept(dir: File) {
        assertEquals("the layout backup is kept", 1, backupFiles(dir).size)
        assertTrue("the settings backup is kept", settingsFile(dir).exists())
        assertTrue("the sweep stays held", hold(dir).exists())
    }

    @Test fun guard_aPassingTest_putsTheHomeBack_andLeavesNothingBehind() {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, ownerSettings)
        OwnerHomeBackup(dir, home).guard("test", Direct) {
            home.layout = testLayout
            home.settings = testSettings
        }
        assertEquals(owners, home.layout)
        assertEquals(ownerSettings, home.settings)
        assertTrue(backupFiles(dir).isEmpty())
        assertFalse(settingsFile(dir).exists())
        assertFalse(hold(dir).exists())
    }

    @Test fun guard_aPassingTestWhoseRestoreIsRefused_failsTheRun_andKeepsTheBackupAndTheHold() {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, ownerSettings)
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
        val home = FakeHome(owners, ownerSettings)
        val timeout = IllegalStateException("timed out")
        try {
            OwnerHomeBackup(dir, home).guard("test", Direct) { home.putThrows = timeout }
            fail("a run whose restore threw must not pass")
        } catch (e: OwnerHomeNotRestoredException) {
            assertTrue(e.cause === timeout)
        }
        backupKept(dir)
    }

    @Test fun guard_aFailingTestWhoseSettingsRestoreFails_reportsBoth_theTestFirst() {
        val dir = tmp.newFolder()
        val home = FakeHome(owners, ownerSettings)
        val testFailure = AssertionError("the test's own failure")
        try {
            OwnerHomeBackup(dir, home).guard("test", Direct) {
                home.settingsStore = false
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
        val home = FakeHome(owners, ownerSettings)
        val testFailure = AssertionError("the test's own failure")
        try {
            OwnerHomeBackup(dir, home).guard("test", Direct) {
                home.layout = testLayout
                home.settings = testSettings
                throw testFailure
            }
            fail()
        } catch (e: AssertionError) {
            assertTrue(e === testFailure)
        }
        assertEquals(owners, home.layout)
        assertEquals(ownerSettings, home.settings)
        assertTrue(backupFiles(dir).isEmpty())
        assertFalse(hold(dir).exists())
    }
}
