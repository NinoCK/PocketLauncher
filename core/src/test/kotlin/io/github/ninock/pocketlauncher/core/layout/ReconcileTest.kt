package io.github.ninock.pocketlauncher.core.layout

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconcileTest {
    private val shortcut = LayoutItem("s", ItemKind.SHORTCUT, Container.Dock, Cell(1, 0), target = ItemTarget.shortcut("pkg.gone", "compose", 0))

    @Test fun onlyUnlistedPackages_areCandidates_perProfile() {
        val l = layout(app("a"), app("b", x = 1), app("w", x = 2, serial = 10), member("c", "f", 0), folder("f", x = 3), shortcut)
        val listed = setOf(PackageUser("pkg.a", 0), PackageUser("pkg.w", 0))
        assertEquals(
            setOf(PackageUser("pkg.b", 0), PackageUser("pkg.w", 10), PackageUser("pkg.c", 0), PackageUser("pkg.gone", 0)),
            unlistedPackages(l, listed),
        )
    }

    @Test fun widgetsCountByTheirProvidersPackage() {
        val l = layout(widget("clock", w = 2, h = 2))
        assertEquals(setOf(PackageUser("pkg.clock", 0)), unlistedPackages(l, emptySet()))
    }

    @Test fun profilesThatCantBeCheckedAreLeftAlone() {
        val l = layout(app("a"), app("w", x = 1, serial = 10))
        assertEquals(setOf(PackageUser("pkg.a", 0)), unlistedPackages(l, emptySet()) { it == 0L })
    }

    @Test fun anItemWithoutAPackage_orWithoutAProfile_isNeverACandidate() {
        val noPackage = LayoutItem("n", ItemKind.APP, Container.Page("p1"), target = ItemTarget(userSerial = 0))
        val noSerial = LayoutItem("s", ItemKind.APP, Container.Page("p1"), Cell(1, 0), target = ItemTarget(packageName = "pkg.s"))
        assertEquals(emptySet<PackageUser>(), unlistedPackages(layout(noPackage, noSerial), emptySet()))
    }

    @Test fun aPackageListedInAnotherProfileOnly_isStillACandidate() {
        val l = layout(app("a", serial = 10))
        assertEquals(setOf(PackageUser("pkg.a", 10)), unlistedPackages(l, setOf(PackageUser("pkg.a", 0))))
    }

    @Test fun aLayoutWithNothingPlaced_hasNoCandidates() {
        assertEquals(emptySet<PackageUser>(), unlistedPackages(Layout.EMPTY, emptySet()))
    }
}
