package io.github.ninock.pocketlauncher.core.layout

import io.github.ninock.pocketlauncher.core.apps.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ModelTest {
    @Test fun aSpan_needsBothSidesAtLeastOne() {
        assertThrows(IllegalArgumentException::class.java) { Span(0, 1) }
        assertThrows(IllegalArgumentException::class.java) { Span(1, 0) }
        assertThrows(IllegalArgumentException::class.java) { Span(-1, -1) }
        assertEquals(Span.ONE, Span(1, 1))
    }

    @Test fun aGrid_needsAtLeastOneColumnAndOneRow() {
        assertThrows(IllegalArgumentException::class.java) { Grid(0, 4) }
        assertThrows(IllegalArgumentException::class.java) { Grid(4, 0) }
        assertEquals(1, Grid(1, 1).columns)
    }

    @Test fun aDock_needsAtLeastOneSlot() {
        assertThrows(IllegalArgumentException::class.java) { DockSpec(0) }
        assertEquals(1, DockSpec(1).slots)
    }

    @Test fun appKey_needsThePackage_theClass_andTheProfile() {
        assertEquals(AppKey("p", "c", 3), ItemTarget(packageName = "p", className = "c", userSerial = 3).appKey)
        assertNull(ItemTarget(className = "c", userSerial = 3).appKey)
        assertNull(ItemTarget(packageName = "p", userSerial = 3).appKey)
        assertNull(ItemTarget(packageName = "p", className = "c").appKey)
        assertNull("a shortcut is no launchable activity", ItemTarget.shortcut("p", "id", 0).appKey)
    }

    @Test fun ownerPackage_isThePackage_elseTheWidgetProvidersPackage_elseNone() {
        assertEquals("p", ItemTarget(packageName = "p", widgetProvider = "q/q.W").ownerPackage)
        assertEquals("q", ItemTarget.widget(1, "q/q.W", 0).ownerPackage)
        assertEquals("a provider without a slash is all package", "q", ItemTarget(widgetProvider = "q").ownerPackage)
        assertNull("an empty package before the slash", ItemTarget(widgetProvider = "/q.W").ownerPackage)
        assertNull(ItemTarget.NONE.ownerPackage)
    }

    @Test fun layoutLookups_findOrAnswerNothing() {
        val l = layout(app("a"), docked("d", 1), folder("f", x = 1), member("m", "f", 0), pageIds = listOf("p1", "p2"))
        assertEquals("a", l.item("a")!!.id)
        assertNull(l.item("nope"))
        assertEquals(1, l.pageIndex("p2"))
        assertEquals(-1, l.pageIndex("nope"))
        assertNull(l.page("nope"))
        assertEquals(listOf("a", "f"), l.itemsOnPage("p1").map { it.id })
        assertEquals(emptyList<LayoutItem>(), l.itemsOnPage("p2"))
        assertEquals(emptyList<LayoutItem>(), l.folderMembers("nope"))
        assertEquals(emptyList<LayoutItem>(), l.stackMembers("f"))
    }

    @Test fun theKindsOfItem_saySoByTheirFlags() {
        assertEquals(listOf(true, true, false, false, false), ItemKind.values().map { LayoutItem("i", it, Container.Dock).isIcon })
        assertEquals(listOf(false, false, false, true, true), ItemKind.values().map { LayoutItem("i", it, Container.Dock).showsWidget })
    }
}
