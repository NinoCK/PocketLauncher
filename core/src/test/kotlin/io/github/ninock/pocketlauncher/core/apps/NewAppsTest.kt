package io.github.ninock.pocketlauncher.core.apps

import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.PackageUser
import io.github.ninock.pocketlauncher.core.layout.Cell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewAppsTest {
    private val now = 10_000_000_000L
    private val day = 24 * 60 * 60 * 1000L

    private fun key(name: String, serial: Long = 0, activity: String = "Main") = AppKey("pkg.$name", "pkg.$name.$activity", serial)
    private fun installed(name: String, at: Long?, serial: Long = 0, archived: Boolean = false, activity: String = "Main") =
        InstalledApp(key(name, serial, activity), at, archived)
    private fun known(vararg names: String, at: Long = now - day, serial: Long = 0) =
        KnownPackages(names.mapTo(HashSet()) { PackageUser("pkg.$it", serial) }, at)

    // What counts as new.

    @Test fun firstScanKnowsEverythingAndAddsNothing() {
        val scan = scanForNewApps(null, listOf(installed("a", now - 1), installed("b", now - 10 * day)), now)
        assertTrue(scan.arrivals.isEmpty())
        assertEquals(setOf(PackageUser("pkg.a", 0), PackageUser("pkg.b", 0)), scan.known.seen)
        assertEquals(now, scan.known.scannedAtMillis)
    }

    @Test fun anInstallAfterTheLastScanIsNew() {
        val scan = scanForNewApps(known("a"), listOf(installed("a", now - 30 * day), installed("b", now - 1000)), now)
        assertEquals(listOf(key("b")), scan.arrivals.map { it.key })
        assertEquals(2, scan.known.seen.size)
    }

    @Test fun anInstallMadeWhileTheLauncherWasNotRunningIsNew() {
        val scan = scanForNewApps(known("a", at = now - 20 * day), listOf(installed("a", now - 90 * day), installed("b", now - 15 * day)), now)
        assertEquals(listOf(key("b")), scan.arrivals.map { it.key })
    }

    @Test fun anUnseenAppInstalledLongBeforeIsNotNew() {
        val scan = scanForNewApps(known("a"), listOf(installed("a", now - 30 * day), installed("old", now - 5 * day)), now)
        assertTrue(scan.arrivals.isEmpty())
        assertTrue(PackageUser("pkg.old", 0) in scan.known.seen)
    }

    @Test fun anInstallJustBeforeTheLastScanThatItMissedStillCounts() {
        val scan = scanForNewApps(known("a", at = now), listOf(installed("b", now - 30_000)), now + 1000)
        assertEquals(listOf(key("b")), scan.arrivals.map { it.key })
    }

    @Test fun anAppSeenBeforeIsNotNewWhateverItsInstallTime() {
        // An update, a re-enabled app or a restored one: the package is known.
        val scan = scanForNewApps(known("a"), listOf(installed("a", now - 1000)), now)
        assertTrue(scan.arrivals.isEmpty())
    }

    @Test fun anAppNotListedThisTimeStaysSeen() {
        val scan = scanForNewApps(known("a", "b"), listOf(installed("a", now - 30 * day)), now)
        assertEquals(2, scan.known.seen.size)
        val again = scanForNewApps(scan.known, listOf(installed("a", now - 30 * day), installed("b", now - 1000)), now + 1)
        assertTrue(again.arrivals.isEmpty())
    }

    @Test fun anUninstalledPackageInstalledAgainIsNew() {
        val forgotten = known("a", "b").forgetting(PackageUser("pkg.b", 0))
        val scan = scanForNewApps(forgotten, listOf(installed("a", now - 30 * day), installed("b", now - 1000)), now)
        assertEquals(listOf(key("b")), scan.arrivals.map { it.key })
    }

    @Test fun theWorkProfileIsAnotherInstallOfTheSamePackage() {
        val previous = KnownPackages(setOf(PackageUser("pkg.a", 0), PackageUser("pkg.w", 10)), now - day)
        val scan = scanForNewApps(previous, listOf(installed("a", now - 30 * day), installed("a", now - 1000, serial = 10)), now)
        assertEquals(listOf(key("a", 10)), scan.arrivals.map { it.key })
    }

    @Test fun aProfileWithNothingSeenYetIsTakenAsKnown() {
        val scan = scanForNewApps(known("a"), listOf(installed("a", now - 30 * day), installed("w1", now - 1000, serial = 10), installed("w2", now - 900, serial = 10)), now)
        assertTrue(scan.arrivals.isEmpty())
        assertEquals(3, scan.known.seen.size)
    }

    @Test fun oneArrivalPerPackage() {
        val scan = scanForNewApps(known("a"), listOf(installed("b", now - 10), installed("b", now - 10, activity = "Other")), now)
        assertEquals(listOf(key("b")), scan.arrivals.map { it.key })
    }

    // Which of them go on home.

    private fun homeWith(vararg items: LayoutItem) = Layout(listOf(Page("p1", 0)), items.toList())
    private fun appItem(id: String, k: AppKey, container: Container = Container.Page("p1"), cell: Cell = Cell.ORIGIN) =
        LayoutItem(id, ItemKind.APP, container, cell, target = ItemTarget.app(k))

    @Test fun hiddenAndPlacedAppsAreNotAdded() {
        val arrivals = listOf(installed("hidden", 1), installed("there", 1), installed("docked", 1), installed("ok", 1))
        val layout = homeWith(
            appItem("i1", key("there")),
            appItem("i2", key("docked"), Container.Dock),
        )
        assertEquals(listOf(key("ok")), appsToAddToHome(arrivals, setOf(key("hidden").flatten()), layout))
    }

    // Where they go.

    private val grid = Grid(2, 2)
    private class Ids : () -> String {
        private var n = 0
        override fun invoke() = "n${n++}"
    }

    @Test fun anIconGoesOnTheDefaultPageWhenItHasRoom() {
        val layout = Layout(listOf(Page("p1", 0), Page("p2", 1)), listOf(appItem("x", key("x"), Container.Page("p2"))))
        val out = addNewApps(layout, listOf(key("a")), 1, grid, Ids())!!
        val added = out.items.single { it.target.appKey == key("a") }
        assertEquals(Container.Page("p2"), added.container)
        assertEquals(Cell(1, 0), added.cell)
    }

    @Test fun aFullDefaultPageSendsItToTheNextPageWithRoomThenToANewPage() {
        val full = listOf(
            appItem("f1", key("f1"), cell = Cell(0, 0)), appItem("f2", key("f2"), cell = Cell(1, 0)),
            appItem("f3", key("f3"), cell = Cell(0, 1)), appItem("f4", key("f4"), cell = Cell(1, 1)),
        )
        val layout = Layout(listOf(Page("p1", 0), Page("p2", 1)), full + appItem("x", key("x"), Container.Page("p2")))
        val first = addNewApps(layout, listOf(key("a")), 0, grid, Ids())!!
        assertEquals(Container.Page("p2"), first.items.single { it.target.appKey == key("a") }.container)

        val allFull = addNewApps(homeWith(*full.toTypedArray()), listOf(key("a")), 0, grid, Ids())!!
        assertEquals(2, allFull.pages.size)
        assertEquals(Container.Page(allFull.pages.last().id), allFull.items.single { it.target.appKey == key("a") }.container)
    }

    @Test fun severalAppsFillTheFreeCellsInOrder() {
        val out = addNewApps(homeWith(appItem("x", key("x"))), listOf(key("a"), key("b"), key("c"), key("d")), 0, grid, Ids())!!
        assertEquals(2, out.pages.size)
        assertEquals(5, out.items.size)
        assertEquals(listOf(Cell(1, 0), Cell(0, 1), Cell(1, 1)), out.itemsOnPage("p1").filter { it.id != "x" }.map { it.cell })
        assertEquals(listOf(key("d")), out.itemsOnPage(out.pages.last().id).map { it.target.appKey })
    }

    @Test fun nothingIsAddedToAnEmptyHomeOrWithNothingToAdd() {
        assertNull(addNewApps(Layout(listOf(Page("p1", 0)), emptyList()), listOf(key("a")), 0, grid, Ids()))
        assertNull(addNewApps(homeWith(appItem("x", key("x"))), emptyList(), 0, grid, Ids()))
    }

    @Test fun aDefaultPagePastTheEndIsClamped() {
        val out = addNewApps(homeWith(appItem("x", key("x"))), listOf(key("a")), 5, grid, Ids())!!
        assertEquals(1, out.pages.size)
    }

    // The mark.

    @Test fun arrivalsAreMarkedFromTheirInstallTimeOrWhenTheyWereSeen() {
        val scan = scanForNewApps(
            known("a"),
            listOf(installed("a", now - 30 * day), installed("b", now - day), installed("w", null, serial = 0)),
            now,
        )
        assertEquals(mapOf(PackageUser("pkg.b", 0) to now - day, PackageUser("pkg.w", 0) to now), scan.known.fresh)
    }

    @Test fun anUnseenAppWithUnknownInstallTimeInAKnownProfileIsNew() {
        val previous = KnownPackages(setOf(PackageUser("pkg.a", 0), PackageUser("pkg.w1", 10)), now - day)
        val scan = scanForNewApps(previous, listOf(installed("w1", null, serial = 10), installed("w2", null, serial = 10)), now)
        assertEquals(listOf(key("w2", 10)), scan.arrivals.map { it.key })
    }

    @Test fun archivedAppsNeverArriveButAreSeen() {
        val scan = scanForNewApps(known("a"), listOf(installed("b", now - 1, archived = true)), now)
        assertTrue(scan.arrivals.isEmpty())
        assertTrue(PackageUser("pkg.b", 0) in scan.known.seen)
    }

    @Test fun theMarkShowsForThreeDaysFromArrival() {
        val fresh = mapOf(PackageUser("pkg.a", 0) to now - 3 * day, PackageUser("pkg.b", 0) to now - 4 * day)
        assertEquals(setOf(PackageUser("pkg.a", 0)), newMarked(fresh, now))
        assertTrue(newMarked(fresh, now + 1).isEmpty())
    }

    @Test fun anEntryFromTheFutureIsNotMarked() {
        assertTrue(newMarked(mapOf(PackageUser("pkg.a", 0) to now + day), now).isEmpty())
    }

    @Test fun openingAnAppClearsItsMarkAndReinstallingBringsItBack() {
        val a = PackageUser("pkg.a", 0)
        val opened = KnownPackages(setOf(a, PackageUser("pkg.other", 0)), now, mapOf(a to now - 1000)).opened(a)
        assertTrue(opened.fresh.isEmpty())
        val again = scanForNewApps(opened.forgetting(a), listOf(installed("a", now + 1000)), now + 2000)
        assertEquals(setOf(a), again.known.fresh.keys)
    }

    @Test fun openingTheWorkCopyLeavesThePersonalMark() {
        val personal = PackageUser("pkg.a", 0)
        val work = PackageUser("pkg.a", 10)
        val known = KnownPackages(setOf(personal, work), now, mapOf(personal to now - 1, work to now - 1)).opened(work)
        assertEquals(setOf(personal), known.fresh.keys)
    }

    @Test fun oldMarksDropAtTheNextScan() {
        val a = PackageUser("pkg.a", 0)
        val previous = KnownPackages(setOf(a), now - day, mapOf(a to now - 5 * day))
        assertTrue(scanForNewApps(previous, listOf(installed("a", now - 30 * day)), now).known.fresh.isEmpty())
    }
}
