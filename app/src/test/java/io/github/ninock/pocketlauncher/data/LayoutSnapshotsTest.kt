package io.github.ninock.pocketlauncher.data

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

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
                LayoutItem("m", ItemKind.APP, Container.Folder("f"), rank = 3, target = ItemTarget.app(AppKey("a", "a.B", 10))),
                LayoutItem("s", ItemKind.SHORTCUT, Container.Page("p2"), Cell(1, 1), target = ItemTarget.shortcut("a", "chat@x", 0)),
                LayoutItem("w", ItemKind.WIDGET, Container.Page("p1"), Cell(0, 2), Span(4, 2), z = 2, target = ItemTarget.widget(42, "a/a.W", 0, Span(2, 1))),
            ),
        )
        val snapshots = LayoutSnapshots(tmp.newFolder())
        snapshots.write(rich)
        assertEquals(rich, snapshots.newest())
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
