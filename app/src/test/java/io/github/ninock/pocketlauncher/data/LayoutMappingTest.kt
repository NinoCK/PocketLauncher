package io.github.ninock.pocketlauncher.data

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LayoutMappingTest {
    private fun row(containerType: String, containerId: String? = "c", kind: String = "APP") =
        ItemEntity(id = "x", kind = kind, containerType = containerType, containerId = containerId)

    private fun decodeFailure(row: ItemEntity): LayoutDecodeException =
        try {
            row.toModel()
            fail("expected a decode failure for $row")
            error("unreachable")
        } catch (e: LayoutDecodeException) {
            e
        }

    @Test fun everyContainerType_decodesToItsContainer() {
        assertEquals(Container.Page("c"), row("PAGE").toModel().container)
        assertEquals(Container.Folder("c"), row("FOLDER").toModel().container)
        assertEquals(Container.Stack("c"), row("STACK").toModel().container)
        // The dock has no id, and is never given one.
        assertEquals(Container.Dock, row("DOCK", containerId = null).toModel().container)
        assertEquals(Container.Dock, row("DOCK", containerId = "ignored").toModel().container)
    }

    @Test fun aPageFolderOrStackMemberWithoutItsContainersId_isADamagedRow() {
        listOf("PAGE" to "page item", "FOLDER" to "folder member", "STACK" to "stack member").forEach { (type, what) ->
            val failure = decodeFailure(row(type, containerId = null))
            assertTrue("$type: ${failure.message}", failure.message!!.contains(what))
            assertTrue("the row is named", failure.message!!.contains("item x"))
            assertTrue(failure.cause is IllegalArgumentException)
        }
    }

    @Test fun anUnknownContainerTypeOrKind_saysWhichOne() {
        assertTrue(decodeFailure(row("CAROUSEL")).message!!.contains("unknown container type CAROUSEL"))
        assertTrue(decodeFailure(row("PAGE", kind = "HOLOGRAM")).message!!.contains("item x"))
        // Names are matched exactly: the stored kind is never guessed from a different case.
        decodeFailure(row("PAGE", kind = "app"))
        decodeFailure(row("page"))
    }

    @Test fun aSpanBelowOneCell_isADamagedRow() {
        decodeFailure(row("PAGE").copy(spanW = 0))
        decodeFailure(row("PAGE").copy(spanH = -1))
    }

    @Test fun aMinimumSpan_isKeptOnlyWhenBothSidesAreStored() {
        assertEquals(Span(2, 3), row("PAGE").copy(minSpanW = 2, minSpanH = 3).toModel().target.minSpan)
        assertNull(row("PAGE").copy(minSpanW = 2).toModel().target.minSpan)
        assertNull(row("PAGE").copy(minSpanH = 3).toModel().target.minSpan)
        assertNull(row("PAGE").toModel().target.minSpan)
    }

    @Test fun aFolderStyle_readsAsSmall_unlessItNamesALargeOne() {
        assertEquals(FolderStyle.SMALL, folderStyleOf(null))
        assertEquals(FolderStyle.SMALL, folderStyleOf("SMALL"))
        assertEquals(FolderStyle.LARGE_4, folderStyleOf("LARGE_4"))
        assertEquals(FolderStyle.LARGE_9, folderStyleOf("LARGE_9"))
        assertEquals("a style from a newer version", FolderStyle.SMALL, folderStyleOf("LARGE_16"))
        assertEquals(FolderStyle.SMALL, folderStyleOf(""))
        assertEquals(FolderStyle.SMALL, folderStyleOf("large_4"))
    }

    @Test fun aWidgetsPadding_isStoredOnlyWhenOff() {
        assertEquals(false, storedPadding(isWidget = true, padding = false))
        assertNull("on is the default, so it isn't stored", storedPadding(isWidget = true, padding = true))
        assertNull("only a widget or stack has one", storedPadding(isWidget = false, padding = false))
        assertNull(storedPadding(isWidget = false, padding = true))
        assertTrue("a row from before padding was kept reads as on", row("PAGE").toModel().widgetPadding)
        assertTrue(row("PAGE").copy(widgetPadding = true).toModel().widgetPadding)
        assertFalse(row("PAGE").copy(widgetPadding = false).toModel().widgetPadding)
    }

    private fun item(kind: ItemKind, container: Container = Container.Page("p1"), style: FolderStyle = FolderStyle.SMALL, padding: Boolean = true) =
        LayoutItem("i", kind, container, Cell(1, 2), Span(2, 3), rank = 4, z = 5, label = "L", folderStyle = style, widgetPadding = padding)

    @Test fun anItemsRow_flattensEveryField_andTheDockHasNoContainerId() {
        val entity = LayoutItem(
            "i",
            ItemKind.WIDGET,
            Container.Page("p1"),
            Cell(1, 2),
            Span(2, 3),
            rank = 4,
            z = 5,
            target = ItemTarget(widgetId = 9, widgetProvider = "a/a.W", userSerial = 10, minSpan = Span(1, 2)),
            label = "L",
            widgetPadding = false,
            extras = mapOf("k" to "v"),
        ).toEntity()
        assertEquals(ItemEntity("i", "WIDGET", "PAGE", "p1", 1, 2, 2, 3, 4, 5, null, null, 10, null, 9, "a/a.W", 1, 2, "L", null, false, mapOf("k" to "v")), entity)
        assertEquals("DOCK" to null, item(ItemKind.APP, Container.Dock).toEntity().let { it.containerType to it.containerId })
        assertEquals("FOLDER" to "f", item(ItemKind.APP, Container.Folder("f")).toEntity().let { it.containerType to it.containerId })
        assertNull("no extras is stored as none", item(ItemKind.APP).toEntity().extras)
    }

    @Test fun aFolderStyle_isStoredOnlyForALargeFolder() {
        assertEquals("LARGE_4", item(ItemKind.FOLDER, style = FolderStyle.LARGE_4).toEntity().folderStyle)
        assertEquals("LARGE_9", item(ItemKind.FOLDER, style = FolderStyle.LARGE_9).toEntity().folderStyle)
        assertNull(item(ItemKind.FOLDER, style = FolderStyle.SMALL).toEntity().folderStyle)
        assertNull("a style left on something that isn't a folder", item(ItemKind.APP, style = FolderStyle.LARGE_4).toEntity().folderStyle)
    }

    @Test fun padding_isStoredForWidgetsAndStacks_butNotForIcons() {
        assertEquals(false, item(ItemKind.WIDGET, padding = false).toEntity().widgetPadding)
        assertEquals(false, item(ItemKind.STACK, padding = false).toEntity().widgetPadding)
        assertNull(item(ItemKind.WIDGET, padding = true).toEntity().widgetPadding)
        assertNull(item(ItemKind.APP, padding = false).toEntity().widgetPadding)
    }

    @Test fun pages_comeBackInPositionOrder_renumberedWithoutGaps() {
        val layout = decodeLayout(listOf(PageEntity("c", 9), PageEntity("a", 2), PageEntity("b", 5)), emptyList())
        assertEquals(listOf("a" to 0, "b" to 1, "c" to 2), layout.pages.map { it.id to it.position })
        assertTrue(decodeLayout(emptyList(), emptyList()).items.isEmpty())
    }

    @Test fun aSingleBadRow_failsTheWholeLayout() {
        try {
            decodeLayout(listOf(PageEntity("p1", 0)), listOf(row("PAGE", "p1"), row("CAROUSEL")))
            fail("expected a decode failure")
        } catch (_: LayoutDecodeException) {
            // expected: a half-read layout is never shown
        }
    }

    // The left panel's cards.

    @Test fun aPanelCardsRow_keepsItsWidgetItsHeightAndItsExtras() {
        val entity = PanelCard("c", PanelCardKind.WIDGET, widgetId = 3, widgetProvider = "a/a.W", heightDp = 180, position = 2, padding = false, extras = mapOf("k" to "v")).toEntity()
        assertEquals(PanelCardEntity("c", "WIDGET", 3, "a/a.W", 180, 2, false, mapOf("k" to "v")), entity)
        assertEquals(PanelCard("c", PanelCardKind.WIDGET, 3, "a/a.W", 180, 2, false, mapOf("k" to "v")), entity.toModel())
    }

    @Test fun aPanelCardsPadding_isStoredOnlyForWidgetCardsWithItOff() {
        assertEquals(false, PanelCard("c", PanelCardKind.WIDGET, padding = false).toEntity().widgetPadding)
        assertNull(PanelCard("c", PanelCardKind.WIDGET, padding = true).toEntity().widgetPadding)
        assertNull(PanelCard("c", PanelCardKind.MEDIA, padding = false).toEntity().widgetPadding)
        assertNull("no extras is stored as none", PanelCard("c", PanelCardKind.MEDIA).toEntity().extras)
        assertTrue("a card stored before padding was kept reads as on", PanelCardEntity("c", "WIDGET", position = 0).toModel().padding)
        assertTrue(PanelCardEntity("c", "WIDGET", position = 0).toModel().extras.isEmpty())
    }

    @Test fun everyPanelCardKind_roundTrips() {
        PanelCardKind.entries.forEach { kind ->
            assertEquals(kind, PanelCard("c", kind).toEntity().toModel().kind)
        }
    }

    @Test fun aPanelCardOfAnUnknownType_staysAWidgetCardWhenItHoldsAWidget_elseBecomesMedia() {
        // So the widget id stays referenced and the orphan sweep keeps the widget.
        val widget = PanelCardEntity("c", "HOLOGRAM", widgetId = 7, widgetProvider = "a/a.W", position = 1).toModel()
        assertEquals(PanelCardKind.WIDGET, widget.kind)
        assertEquals(7, widget.widgetId)
        assertEquals(PanelCardKind.MEDIA, PanelCardEntity("c", "HOLOGRAM", position = 1).toModel().kind)
        assertEquals("names are matched exactly", PanelCardKind.MEDIA, PanelCardEntity("c", "widget", position = 1).toModel().kind)
    }

    // Extras in a TEXT column.

    private val converters = ExtrasConverters()

    @Test fun extras_roundTripThroughTheirTextColumn() {
        val extras = mapOf("stack.shown" to "b", "gesture.swipe_up" to "app:com.x/y#0", "quote" to "\"q\"\n")
        assertEquals(extras, converters.toExtras(converters.fromExtras(extras)))
    }

    @Test fun noExtras_isNull_inBothDirections() {
        assertNull(converters.fromExtras(null))
        assertNull(converters.fromExtras(emptyMap()))
        assertNull(converters.toExtras(null))
        assertNull("an empty object is no extras", converters.toExtras("{}"))
    }

    @Test fun extrasThatDontDecode_readAsNone_ratherThanADamagedRow() {
        assertNull(converters.toExtras(""))
        assertNull(converters.toExtras("not json"))
        assertNull(converters.toExtras("[\"a\"]"))
        assertNull("a value that isn't a string", converters.toExtras("{\"k\": 1}"))
        assertNull(converters.toExtras("{\"k\": {\"nested\": \"x\"}}"))
        assertTrue("no extras stored reads as an empty map", row("PAGE").copy(extras = null).toModel().extras.isEmpty())
    }
}
