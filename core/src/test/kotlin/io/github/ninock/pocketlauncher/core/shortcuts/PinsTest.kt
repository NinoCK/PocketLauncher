package io.github.ninock.pocketlauncher.core.shortcuts

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import org.junit.Assert.assertEquals
import org.junit.Test

class PinsTest {
    private fun shortcut(id: String, shortcutId: String, pkg: String = "pkg.mail", serial: Long = 0, container: Container = Container.Page("p1")) =
        LayoutItem(id, ItemKind.SHORTCUT, container, Cell(0, 0), target = ItemTarget.shortcut(pkg, shortcutId, serial))

    private fun layout(vararg items: LayoutItem) = Layout(listOf(Page("p1", 0)), items.toList())

    @Test fun placingAShortcut_addsItsIdForThatApp() {
        val before = layout(shortcut("a", "compose"))
        val after = layout(shortcut("a", "compose"), shortcut("b", "inbox"))
        assertEquals(listOf(PinChange("pkg.mail", 0, setOf("inbox"), emptySet())), pinChanges(before, after))
    }

    @Test fun removingTheLastCopy_removesIt_butNotWhileAnotherCopyStays() {
        val two = layout(shortcut("a", "compose"), shortcut("b", "compose", container = Container.Dock))
        assertEquals(emptyList<PinChange>(), pinChanges(two, layout(shortcut("a", "compose"))))
        assertEquals(listOf(PinChange("pkg.mail", 0, emptySet(), setOf("compose"))), pinChanges(layout(shortcut("a", "compose")), layout()))
    }

    @Test fun profilesAndApps_areSeparate_andFolderMembersCount() {
        val before = layout(shortcut("a", "x", serial = 0))
        val after = layout(shortcut("a", "x", serial = 0), shortcut("w", "x", serial = 10, container = Container.Folder("f")))
        assertEquals(listOf(PinChange("pkg.mail", 10, setOf("x"), emptySet())), pinChanges(before, after))
    }

    @Test fun settling_againstTheLatestLayout_makesOutOfOrderSyncsEndRight() {
        val none = layout()
        val placed = layout(shortcut("a", "x"))
        val add = pinChanges(none, placed)
        val remove = pinChanges(placed, none)
        // The removal's sync runs first, then the (older) placement's: home has no "x" now, so both unpin it.
        assertEquals(listOf(PinChange("pkg.mail", 0, emptySet(), setOf("x"))), settlePinChanges(remove, none))
        assertEquals(listOf(PinChange("pkg.mail", 0, emptySet(), setOf("x"))), settlePinChanges(add, none))
        // In order, the placement's sync against a layout that still shows it pins it.
        assertEquals(listOf(PinChange("pkg.mail", 0, setOf("x"), emptySet())), settlePinChanges(add, placed))
    }

    @Test fun mergingKeepsWhatTheSystemHas_neverPinsTheNewIdAlone() {
        val existing = listOf("compose", "drafts")
        assertEquals(listOf("compose", "drafts", "inbox"), mergePinned(existing, PinChange("p", 0, setOf("inbox"), emptySet())))
        assertEquals(listOf("drafts"), mergePinned(existing, PinChange("p", 0, emptySet(), setOf("compose"))))
        assertEquals("no duplicates", listOf("compose", "drafts"), mergePinned(existing, PinChange("p", 0, setOf("compose"), emptySet())))
    }
}
