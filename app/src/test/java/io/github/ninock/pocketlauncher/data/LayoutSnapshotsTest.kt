package io.github.ninock.pocketlauncher.data

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LayoutSnapshotsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun layoutWith(n: Int) = Layout(
        listOf(Page("p1", 0)),
        (0 until n).map {
            LayoutItem("i$it", ItemKind.APP, Container.Page("p1"), Cell(it, 0), target = ItemTarget.app(AppKey("p$it", "p$it.A", 0)))
        },
    )

    @Test fun roundTripsEveryField() {
        val rich = Layout(
            listOf(Page("p1", 0), Page("p2", 1)),
            listOf(
                LayoutItem("f", ItemKind.FOLDER, Container.Dock, Cell(2, 0), label = "Ünïcode ✓"),
                LayoutItem("g", ItemKind.FOLDER, Container.Page("p2"), Cell(2, 2), Span(2, 2), folderStyle = FolderStyle.LARGE_9),
                LayoutItem("m", ItemKind.APP, Container.Folder("f"), rank = 3, target = ItemTarget.app(AppKey("a", "a.B", 10))),
                LayoutItem("s", ItemKind.SHORTCUT, Container.Page("p2"), Cell(1, 1), target = ItemTarget.shortcut("a", "chat@x", 0)),
                LayoutItem("w", ItemKind.WIDGET, Container.Page("p1"), Cell(0, 2), Span(4, 2), z = 2, target = ItemTarget.widget(42, "a/a.W", 0, Span(2, 1))),
            ),
        )
        val snapshots = LayoutSnapshots(tmp.newFolder())
        snapshots.write(rich)
        assertEquals(rich, snapshots.newest())
    }

    @Test fun largeFolders_roundTrip_andOlderSnapshotsReadAsSmall() {
        val dir = tmp.newFolder()
        var now = 1_000L
        val snapshots = LayoutSnapshots(dir, clock = { now })
        val withLarge = Layout(
            listOf(Page("p1", 0)),
            listOf(
                LayoutItem("big", ItemKind.FOLDER, Container.Page("p1"), Cell(1, 1), Span(2, 2), label = "Productivity", folderStyle = FolderStyle.LARGE_9),
                LayoutItem("four", ItemKind.FOLDER, Container.Page("p1"), Cell(3, 0), Span(2, 2), folderStyle = FolderStyle.LARGE_4),
                LayoutItem("small", ItemKind.FOLDER, Container.Page("p1"), Cell(0, 0)),
                LayoutItem("m", ItemKind.APP, Container.Folder("big"), rank = 0, target = ItemTarget.app(AppKey("a", "a.B", 0))),
            ),
        )
        snapshots.write(withLarge)
        assertEquals(withLarge, snapshots.newest())
        // A small folder writes no style at all, so a snapshot reads the same in a version without large folders.
        val written = snapshots.files().first().readText()
        assertTrue(written.contains("\"folder_style\":\"LARGE_9\""))
        assertTrue(written.contains("\"folder_style\":\"LARGE_4\""))

        // A snapshot from before large folders (no folder_style at all), and one naming a style this version doesn't
        // know: both folders read as small, and the snapshot still decodes.
        now += 1_000
        val old = """{"version":1,"takenAt":3000,"pages":[{"id":"p1","position":0}],"items":[""" +
            """{"id":"f","kind":"FOLDER","container_type":"PAGE","container_id":"p1","cell_x":2,"cell_y":0},""" +
            """{"id":"g","kind":"FOLDER","container_type":"PAGE","container_id":"p1","cell_x":3,"cell_y":0,"folder_style":"LARGE_16"}]}"""
        File(dir, "layout-3000.json").writeText(old)
        val read = snapshots.newest()!!
        assertEquals(FolderStyle.SMALL, read.item("f")!!.folderStyle)
        assertEquals(Span.ONE, read.item("f")!!.span)
        assertEquals(FolderStyle.SMALL, read.item("g")!!.folderStyle)
    }

    @Test fun widgetPadding_roundTrips_onHomeAndInThePanel_andOlderSnapshotsReadAsOn() {
        val dir = tmp.newFolder()
        var now = 1_000L
        val snapshots = LayoutSnapshots(dir, clock = { now })
        val layout = Layout(
            listOf(Page("p1", 0)),
            listOf(
                LayoutItem("on", ItemKind.WIDGET, Container.Page("p1"), Cell(0, 0), Span(2, 2), target = ItemTarget.widget(41, "a/a.W", 0)),
                LayoutItem("off", ItemKind.WIDGET, Container.Page("p1"), Cell(2, 0), Span(2, 2), target = ItemTarget.widget(42, "a/a.W", 0), widgetPadding = false),
                LayoutItem("app", ItemKind.APP, Container.Page("p1"), Cell(4, 0), target = ItemTarget.app(AppKey("a", "a.B", 0))),
            ),
        )
        val cards = listOf(
            PanelCard("c1", PanelCardKind.WIDGET, widgetId = 9, widgetProvider = "a/a.W", position = 0),
            PanelCard("c2", PanelCardKind.WIDGET, widgetId = 10, widgetProvider = "a/a.W", position = 1, padding = false),
            PanelCard("c3", PanelCardKind.MEDIA, position = 2),
        )
        snapshots.write(layout, cards)
        assertEquals(LayoutSnapshot(layout, cards), snapshots.newestSnapshot())
        // Only an Off is written, so Padding on reads the same in a version without it.
        val written = snapshots.files().first().readText()
        assertEquals(2, Regex("\"widget_padding\":false").findAll(written).count())
        assertEquals(0, Regex("\"widget_padding\":true").findAll(written).count())

        // A snapshot from before Padding (no widget_padding at all): every widget, on home and in the panel, is on.
        now += 1_000
        val old = """{"version":1,"takenAt":3000,"pages":[{"id":"p1","position":0}],"items":[""" +
            """{"id":"w","kind":"WIDGET","container_type":"PAGE","container_id":"p1","span_w":2,"span_h":2,"widget_id":5,"widget_provider":"a/a.W"}],""" +
            """"panel_cards":[{"id":"c","type":"WIDGET","widget_id":6,"widget_provider":"a/a.W","position":0}]}"""
        File(dir, "layout-3000.json").writeText(old)
        val read = snapshots.newestSnapshot()!!
        assertTrue(read.layout.item("w")!!.widgetPadding)
        assertTrue(read.panelCards!!.single().padding)
    }

    @Test fun panelCards_roundTrip_andOlderSnapshotsHaveNone() {
        val dir = tmp.newFolder()
        val snapshots = LayoutSnapshots(dir, clock = { 1_000 })
        val cards = listOf(PanelCard("c", PanelCardKind.WIDGET, widgetId = 9, widgetProvider = "a/a.W", heightDp = 180, position = 0))
        snapshots.write(layoutWith(1), cards)
        assertEquals(LayoutSnapshot(layoutWith(1), cards), snapshots.newestSnapshot())
        // A snapshot written before cards were kept: they are unknown, not empty.
        val old = """{"version":1,"takenAt":5000,"pages":[{"id":"p1","position":0}],"items":[]}"""
        File(dir, "layout-5000.json").writeText(old)
        assertNull(snapshots.newestSnapshot()!!.panelCards)
    }

    @Test fun widgetIds_coverEveryRetainedSnapshot_andAreUnknownWhenOneIsDamaged() {
        var now = 1_000L
        val dir = tmp.newFolder()
        val snapshots = LayoutSnapshots(dir, clock = { now })
        fun widgetLayout(id: Int) = Layout(
            listOf(Page("p1", 0)),
            listOf(LayoutItem("w$id", ItemKind.WIDGET, Container.Page("p1"), Cell(0, 0), Span(2, 2), target = ItemTarget.widget(id, "a/a.W", 0))),
        )
        snapshots.write(widgetLayout(41))
        now += 1_000
        snapshots.write(widgetLayout(42), listOf(PanelCard("c", PanelCardKind.WIDGET, widgetId = 43)))
        assertEquals(setOf(41, 42, 43), snapshots.widgetIds())
        File(dir, "layout-9999.json").writeText("{ damaged")
        assertNull(snapshots.widgetIds())
    }

    @Test fun widgetIds_ofNoSnapshots_isEmpty() {
        assertEquals(emptySet<Int>(), LayoutSnapshots(tmp.newFolder()).widgetIds())
    }

    @Test fun keepsTheNewestFive() {
        var now = 1_000L
        val snapshots = LayoutSnapshots(tmp.newFolder(), keep = 5, clock = { now })
        repeat(8) {
            snapshots.write(layoutWith(it))
            now += 1_000
        }
        assertEquals(5, snapshots.files().size)
        assertEquals(7, snapshots.newest()!!.items.size)
    }

    @Test fun clockGoingBack_neverPrunesTheJustWrittenOne() {
        var now = 10_000L
        val snapshots = LayoutSnapshots(tmp.newFolder(), keep = 2, clock = { now })
        snapshots.write(layoutWith(1))
        snapshots.write(layoutWith(2))
        now = 5 // the clock jumped back
        snapshots.write(layoutWith(3))
        assertEquals(3, snapshots.newest()!!.items.size)
        assertEquals(2, snapshots.files().size)
    }

    @Test fun damagedNewestFile_fallsBackToTheNextOlder() {
        var now = 1_000L
        val dir = tmp.newFolder()
        val snapshots = LayoutSnapshots(dir, clock = { now })
        snapshots.write(layoutWith(2))
        now += 1_000
        snapshots.write(layoutWith(3)).writeText("{ not json")
        assertEquals(2, snapshots.newest()!!.items.size)
    }

    @Test fun noSnapshots_isNull_andStrayFilesAreIgnored() {
        val dir = tmp.newFolder()
        java.io.File(dir, "notes.txt").writeText("hi")
        java.io.File(dir, "layout-123.json.part").writeText("{")
        val snapshots = LayoutSnapshots(dir)
        assertNull(snapshots.newest())
        assertTrue(snapshots.files().isEmpty())
    }

    @Test fun widgetStacks_roundTrip_andEveryMembersWidgetIdStaysReferenced() {
        val dir = tmp.newFolder()
        val snapshots = LayoutSnapshots(dir, clock = { 1_000 })
        val stack = Layout(
            listOf(Page("p1", 0)),
            listOf(
                LayoutItem(
                    "s",
                    ItemKind.STACK,
                    Container.Page("p1"),
                    Cell(1, 2),
                    Span(2, 2),
                    z = 1,
                    target = ItemTarget(minSpan = Span(2, 1)),
                    widgetPadding = false,
                    extras = mapOf("stack.shown" to "b", "other.key" to "kept"),
                ),
                LayoutItem("a", ItemKind.WIDGET, Container.Stack("s"), span = Span(2, 2), target = ItemTarget.widget(51, "a/a.W", 0, Span(2, 1))),
                LayoutItem("b", ItemKind.WIDGET, Container.Stack("s"), span = Span(2, 2), rank = 1, target = ItemTarget.widget(52, "b/b.W", 10, Span(1, 1))),
            ),
        )
        assertEquals(stack, decodeLayout(stack.pages.map { it.toEntity() }, stack.items.map { it.toEntity() }))
        assertEquals("STACK", stack.item("a")!!.toEntity().containerType)
        assertEquals("s", stack.item("a")!!.toEntity().containerId)
        snapshots.write(stack)
        assertEquals(stack, snapshots.newest())
        // A hidden member is as referenced as the shown one, so the orphan sweep never deletes it.
        assertEquals(setOf(51, 52), snapshots.widgetIds())
    }

    @Test fun anUnknownContainerType_isADamagedRow() {
        val bad = ItemEntity(id = "x", kind = "WIDGET", containerType = "CAROUSEL", containerId = "s")
        try {
            decodeLayout(emptyList(), listOf(bad))
            error("expected a decode failure")
        } catch (_: LayoutDecodeException) {
            // expected
        }
        val orphan = ItemEntity(id = "x", kind = "WIDGET", containerType = "STACK", containerId = null)
        try {
            decodeLayout(emptyList(), listOf(orphan))
            error("expected a decode failure")
        } catch (_: LayoutDecodeException) {
            // expected
        }
    }

    @Test fun decodeRejectsUnknownKinds() {
        val bad = ItemEntity(id = "x", kind = "HOLOGRAM", containerType = "PAGE", containerId = "p1")
        try {
            decodeLayout(emptyList(), listOf(bad))
            error("expected a decode failure")
        } catch (_: LayoutDecodeException) {
            // expected
        }
    }
}
