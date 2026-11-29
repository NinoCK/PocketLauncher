package io.github.ninock.pocketlauncher.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import io.github.ninock.pocketlauncher.core.layout.diff
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class LayoutDatabaseTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "layout-test-${System.nanoTime()}.db"

    private val layout = Layout(
        listOf(Page("p1", 0), Page("p2", 1)),
        listOf(
            LayoutItem("a", ItemKind.APP, Container.Page("p1"), Cell(1, 2), target = ItemTarget.app(AppKey("com.a", "com.a.Main", 0))),
            LayoutItem("f", ItemKind.FOLDER, Container.Dock, Cell(3, 0), label = "Tools"),
            LayoutItem("m", ItemKind.APP, Container.Folder("f"), rank = 1, target = ItemTarget.app(AppKey("com.b", "com.b.Main", 10))),
            LayoutItem("s", ItemKind.SHORTCUT, Container.Page("p2"), Cell(0, 0), target = ItemTarget.shortcut("com.a", "compose@new", 0)),
            LayoutItem("w", ItemKind.WIDGET, Container.Page("p2"), Cell(0, 1), Span(4, 2), z = 1, target = ItemTarget.widget(12, "com.c/com.c.Clock", 0, Span(2, 1))),
            LayoutItem("g", ItemKind.FOLDER, Container.Page("p1"), Cell(2, 0), Span(2, 2), label = "Big", folderStyle = FolderStyle.LARGE_9),
            LayoutItem("n", ItemKind.APP, Container.Folder("g"), rank = 0, target = ItemTarget.app(AppKey("com.n", "com.n.Main", 0))),
            // I4: a widget with Padding off.
            LayoutItem("v", ItemKind.WIDGET, Container.Page("p1"), Cell(0, 3), Span(2, 1), target = ItemTarget.widget(13, "com.c/com.c.Clock", 0), widgetPadding = false),
        ),
    )

    @After fun cleanUp() {
        val main = context.getDatabasePath(name)
        main.parentFile?.listFiles()?.filter { it.name.startsWith(name) }?.forEach { it.delete() }
    }

    @Test fun dao_roundTripsEveryColumn() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LayoutDatabase::class.java).build()
        try {
            val dao = db.layoutDao()
            dao.upsertPages(layout.pages.map { it.toEntity() })
            dao.upsertItems(layout.items.map { it.toEntity() })
            assertEquals(layout.pages, dao.pages().map { Page(it.id, it.position) })
            assertEquals(layout.items.toSet(), dao.items().map { it.toModel() }.toSet())
            dao.deleteItems(listOf("a", "w"))
            dao.deletePages(listOf("p2"))
            assertEquals(setOf("f", "m", "s", "g", "n", "v"), dao.items().map { it.id }.toSet())
            assertEquals(listOf("p1"), dao.pages().map { it.id })

            val cards = db.panelCardDao()
            cards.upsert(listOf(PanelCardEntity("c1", "WIDGET", 7, "com.c/com.c.W", 180, 1), PanelCardEntity("c0", "MEDIA", position = 0)))
            assertEquals(listOf("c0", "c1"), cards.cards().map { it.id })
            cards.delete(listOf("c0"))
            assertEquals(listOf("c1"), cards.cards().map { it.id })
            // A widget card's Padding (schema 3) round trips; one written without it reads as on.
            val off = io.github.ninock.pocketlauncher.core.panel.PanelCard(
                "c2",
                io.github.ninock.pocketlauncher.core.panel.PanelCardKind.WIDGET,
                widgetId = 8,
                widgetProvider = "com.c/com.c.W",
                position = 2,
                padding = false,
            )
            cards.upsert(listOf(off.toEntity()))
            assertEquals(listOf(true, false), cards.cards().map { it.toModel().padding })
        } finally {
            db.close()
        }
    }

    @Test fun store_replaceWriteDiffAndRead() = runBlocking {
        val store = RoomLayoutStore(context, name)
        store.replaceAll(layout)
        assertEquals(layout.pages, store.read().pages)
        assertEquals(layout.items.toSet(), store.read().items.toSet())
        val next = layout.copy(items = layout.items.filter { it.id != "s" }.map { if (it.id == "a") it.copy(cell = Cell(4, 4)) else it })
        store.write(diff(store.read(), next))
        assertEquals(next.items.toSet(), store.read().items.toSet())
        store.quarantine()
    }

    @Test fun garbageDatabase_isKeptAside_andTheNewestSnapshotRestored() = runBlocking {
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val garbage = ByteArray(8192) { (it * 31 + 7).toByte() }
        file.writeBytes(garbage)
        val snapshotDir = File(context.cacheDir, "snapshots-${System.nanoTime()}")
        val snapshots = LayoutSnapshots(snapshotDir).apply { write(layout) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val repository = LayoutRepository(RoomLayoutStore(context, name), snapshots, scope)
            val loaded = withTimeout(10_000) { repository.awaitLoaded() }
            assertEquals(layout.items.toSet(), loaded.items.toSet())
            // The unreadable file was moved aside byte for byte, never overwritten.
            val movedTo = File(requireNotNull(repository.quarantinedTo))
            assertArrayEquals(garbage, movedTo.readBytes())
            assertTrue(repository.writable)
            // A fresh database at the old path now holds the restored layout.
            assertEquals(layout.items.toSet(), RoomLayoutStore(context, name).read().items.toSet())
        } finally {
            scope.cancel()
            snapshotDir.deleteRecursively()
        }
    }

    @Test fun store_quarantineMovesTheFilesAsideAndStartsEmpty() = runBlocking {
        val store = RoomLayoutStore(context, name)
        store.replaceAll(layout)
        val movedTo = store.quarantine()
        assertTrue(File(movedTo).exists())
        assertFalse(context.getDatabasePath(name).exists())
        assertEquals(Layout.EMPTY, store.read())
        store.quarantine()
    }
}
