package io.github.ninock.pocketlauncher.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Span
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The layout database's migrations. Each schema version adds a `migrate_N_to_N+1` test here that creates the old
 * schema from `app/schemas`, inserts rows, and runs the migration with validation against the new exported schema.
 */
@RunWith(AndroidJUnit4::class)
class LayoutMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, LayoutDatabase::class.java)

    @Test fun version1_matchesTheExportedSchema() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL("INSERT INTO pages (id, position) VALUES ('p1', 0)")
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, " +
                    "package_name, class_name, user_serial) VALUES ('a', 'APP', 'PAGE', 'p1', 1, 2, 1, 1, 0, 0, 'com.a', 'com.a.Main', 0)",
            )
        }
        // Re-opens version 1 and checks every table, column and index against app/schemas/.../1.json.
        helper.runMigrationsAndValidate(DB, 1, true).use { db ->
            db.query("SELECT cell_x, cell_y FROM items WHERE id = 'a'").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
                assertEquals(2, c.getInt(1))
            }
        }
    }

    /** Version 2 adds `items.folder_style` (large folders): every row is kept as it was, and folders read as small. */
    @Test fun migrate_1_to_2_keepsEveryRow_andFoldersReadAsSmall() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL("INSERT INTO pages (id, position) VALUES ('p1', 0)")
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, label) " +
                    "VALUES ('f', 'FOLDER', 'PAGE', 'p1', 2, 3, 1, 1, 0, 0, 'Tools')",
            )
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, " +
                    "package_name, class_name, user_serial) VALUES ('m', 'APP', 'FOLDER', 'f', 0, 0, 1, 1, 1, 0, 'com.a', 'com.a.Main', 0)",
            )
            db.execSQL("INSERT INTO panel_cards (id, type, position) VALUES ('c', 'MEDIA', 0)")
        }
        // Runs the real migration and checks the result against app/schemas/.../2.json.
        helper.runMigrationsAndValidate(DB, 2, true, *LayoutDatabase.MIGRATIONS).use { db ->
            db.query("SELECT folder_style, label, cell_x, cell_y FROM items WHERE id = 'f'").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue("no style before large folders", c.isNull(0))
                assertEquals("Tools", c.getString(1))
                assertEquals(2, c.getInt(2))
                assertEquals(3, c.getInt(3))
            }
            db.query("SELECT COUNT(*) FROM panel_cards").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
            // A large folder written after the migration.
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, folder_style) " +
                    "VALUES ('g', 'FOLDER', 'PAGE', 'p1', 0, 0, 2, 2, 0, 0, 'LARGE_9')",
            )
        }
        // The app's own database class opens the migrated file, and the rows decode into the layout model.
        val db = Room.databaseBuilder(instrumentation.targetContext, LayoutDatabase::class.java, DB)
            .addMigrations(*LayoutDatabase.MIGRATIONS)
            .build()
        try {
            val items = runBlocking { db.layoutDao().items() }.associate { it.id to it.toModel() }
            val small = items.getValue("f")
            assertEquals(ItemKind.FOLDER, small.kind)
            assertEquals(FolderStyle.SMALL, small.folderStyle)
            assertEquals(Cell(2, 3), small.cell)
            val large = items.getValue("g")
            assertEquals(FolderStyle.LARGE_9, large.folderStyle)
            assertEquals(Span(2, 2), large.span)
            assertEquals("f", (items.getValue("m").container as Container.Folder).folderId)
        } finally {
            db.close()
        }
    }

    /**
     * Version 3 adds a widget's Padding: `items.widget_padding` and `panel_cards.widget_padding`. Every row is kept, and
     * every widget, on home and in the panel, reads as Padding on, as it was drawn before.
     */
    @Test fun migrate_2_to_3_keepsEveryRow_andWidgetsReadAsPaddingOn() {
        helper.createDatabase(DB, 2).use { db ->
            db.execSQL("INSERT INTO pages (id, position) VALUES ('p1', 0)")
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, " +
                    "widget_id, widget_provider, user_serial, min_span_w, min_span_h) " +
                    "VALUES ('w', 'WIDGET', 'PAGE', 'p1', 1, 2, 3, 2, 0, 1, 42, 'com.c/com.c.Clock', 0, 2, 1)",
            )
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, folder_style) " +
                    "VALUES ('g', 'FOLDER', 'PAGE', 'p1', 0, 0, 2, 2, 0, 0, 'LARGE_4')",
            )
            db.execSQL("INSERT INTO panel_cards (id, type, widget_id, widget_provider, height, position) VALUES ('c', 'WIDGET', 7, 'com.c/com.c.W', 180, 0)")
        }
        // Runs the real migrations and checks the result against app/schemas/.../3.json.
        helper.runMigrationsAndValidate(DB, 3, true, *LayoutDatabase.MIGRATIONS).use { db ->
            db.query("SELECT widget_padding, cell_x, cell_y, span_w, span_h, widget_id FROM items WHERE id = 'w'").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue("no Padding before it was kept", c.isNull(0))
                assertEquals(1, c.getInt(1))
                assertEquals(2, c.getInt(2))
                assertEquals(3, c.getInt(3))
                assertEquals(2, c.getInt(4))
                assertEquals(42, c.getInt(5))
            }
            db.query("SELECT widget_padding, height FROM panel_cards WHERE id = 'c'").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue(c.isNull(0))
                assertEquals(180, c.getInt(1))
            }
            // A widget and a card with Padding off, written after the migration.
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, widget_id, widget_provider, user_serial, widget_padding) " +
                    "VALUES ('v', 'WIDGET', 'PAGE', 'p1', 0, 4, 2, 1, 0, 0, 43, 'com.c/com.c.Clock', 0, 0)",
            )
            db.execSQL("INSERT INTO panel_cards (id, type, widget_id, widget_provider, position, widget_padding) VALUES ('d', 'WIDGET', 8, 'com.c/com.c.W', 1, 0)")
        }
        // The app's own database class opens the migrated file, and the rows decode into the models.
        val db = Room.databaseBuilder(instrumentation.targetContext, LayoutDatabase::class.java, DB)
            .addMigrations(*LayoutDatabase.MIGRATIONS)
            .build()
        try {
            val items = runBlocking { db.layoutDao().items() }.associate { it.id to it.toModel() }
            val migrated = items.getValue("w")
            assertTrue("an existing widget keeps its padding", migrated.widgetPadding)
            assertEquals(Span(3, 2), migrated.span)
            assertEquals(Span(2, 1), migrated.target.minSpan)
            assertEquals(FolderStyle.LARGE_4, items.getValue("g").folderStyle)
            assertEquals(false, items.getValue("v").widgetPadding)
            val cards = runBlocking { db.panelCardDao().cards() }.associate { it.id to it.toModel() }
            assertTrue(cards.getValue("c").padding)
            assertEquals(180, cards.getValue("c").heightDp)
            assertEquals(false, cards.getValue("d").padding)
        } finally {
            db.close()
        }
    }

    /**
     * Version 4 adds extras: `items.extras` and `panel_cards.extras`. Every row is kept and reads as having none, and
     * extras written after the migration decode into the models.
     */
    @Test fun migrate_3_to_4_keepsEveryRow_andReadsNoExtras() {
        helper.createDatabase(DB, 3).use { db ->
            db.execSQL("INSERT INTO pages (id, position) VALUES ('p1', 0)")
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, " +
                    "package_name, class_name, user_serial) VALUES ('a', 'APP', 'PAGE', 'p1', 2, 3, 1, 1, 0, 0, 'com.a', 'com.a.Main', 0)",
            )
            db.execSQL("INSERT INTO panel_cards (id, type, position) VALUES ('c', 'CALENDAR', 0)")
        }
        // Runs the real migrations and checks the result against app/schemas/.../4.json.
        helper.runMigrationsAndValidate(DB, 4, true, *LayoutDatabase.MIGRATIONS).use { db ->
            db.query("SELECT extras, cell_x, cell_y FROM items WHERE id = 'a'").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue("no extras before they were kept", c.isNull(0))
                assertEquals(2, c.getInt(1))
                assertEquals(3, c.getInt(2))
            }
            db.query("SELECT extras FROM panel_cards WHERE id = 'c'").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue(c.isNull(0))
            }
            // An item and a card with extras, written after the migration.
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, " +
                    "package_name, class_name, user_serial, extras) " +
                    "VALUES ('b', 'APP', 'DOCK', NULL, 1, 0, 1, 1, 0, 0, 'com.b', 'com.b.Main', 0, '{\"test.key\":\"v\"}')",
            )
            db.execSQL("INSERT INTO panel_cards (id, type, position, extras) VALUES ('d', 'MEDIA', 1, '{\"test.key\":\"w\"}')")
        }
        // The app's own database class opens the migrated file, and the rows decode into the models.
        val db = Room.databaseBuilder(instrumentation.targetContext, LayoutDatabase::class.java, DB)
            .addMigrations(*LayoutDatabase.MIGRATIONS)
            .build()
        try {
            val items = runBlocking { db.layoutDao().items() }.associate { it.id to it.toModel() }
            assertEquals(emptyMap<String, String>(), items.getValue("a").extras)
            assertEquals(Cell(2, 3), items.getValue("a").cell)
            assertEquals(mapOf("test.key" to "v"), items.getValue("b").extras)
            val cards = runBlocking { db.panelCardDao().cards() }.associate { it.id to it.toModel() }
            assertEquals(emptyMap<String, String>(), cards.getValue("c").extras)
            assertEquals(mapOf("test.key" to "w"), cards.getValue("d").extras)
        } finally {
            db.close()
        }
    }

    /**
     * I fix wave (review M11): a 1.0 database (version 1) brought to version 3 in one go, as a phone that skipped a
     * release meets it: both migrations run in turn, the result matches app/schemas/.../3.json, every row is kept, and
     * the app's own database class reads the folders as small and the widgets and cards as Padding on.
     */
    @Test fun migrate_1_to_3_inOneGo_keepsEveryRow() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL("INSERT INTO pages (id, position) VALUES ('p1', 0)")
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, label) " +
                    "VALUES ('f', 'FOLDER', 'PAGE', 'p1', 4, 0, 1, 1, 0, 0, 'Tools')",
            )
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, " +
                    "package_name, class_name, user_serial) VALUES ('m', 'APP', 'FOLDER', 'f', 0, 0, 1, 1, 1, 0, 'com.a', 'com.a.Main', 0)",
            )
            db.execSQL(
                "INSERT INTO items (id, kind, container_type, container_id, cell_x, cell_y, span_w, span_h, rank, z, " +
                    "widget_id, widget_provider, user_serial, min_span_w, min_span_h) " +
                    "VALUES ('w', 'WIDGET', 'PAGE', 'p1', 0, 1, 4, 2, 0, 0, 42, 'com.c/com.c.Clock', 0, 2, 1)",
            )
            db.execSQL("INSERT INTO panel_cards (id, type, position) VALUES ('m1', 'MEDIA', 0)")
            db.execSQL("INSERT INTO panel_cards (id, type, widget_id, widget_provider, height, position) VALUES ('c', 'WIDGET', 7, 'com.c/com.c.W', 160, 1)")
        }
        helper.runMigrationsAndValidate(DB, 3, true, *LayoutDatabase.MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM items").use { c ->
                c.moveToFirst()
                assertEquals(3, c.getInt(0))
            }
            db.query("SELECT folder_style, widget_padding FROM items WHERE id = 'f'").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue(c.isNull(0))
                assertTrue(c.isNull(1))
            }
            db.query("SELECT widget_padding, min_span_w, min_span_h FROM items WHERE id = 'w'").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue(c.isNull(0))
                assertEquals(2, c.getInt(1))
                assertEquals(1, c.getInt(2))
            }
            db.query("SELECT COUNT(*) FROM panel_cards").use { c ->
                c.moveToFirst()
                assertEquals(2, c.getInt(0))
            }
        }
        val db = Room.databaseBuilder(instrumentation.targetContext, LayoutDatabase::class.java, DB)
            .addMigrations(*LayoutDatabase.MIGRATIONS)
            .build()
        try {
            val items = runBlocking { db.layoutDao().items() }.associate { it.id to it.toModel() }
            assertEquals(FolderStyle.SMALL, items.getValue("f").folderStyle)
            assertEquals("Tools", items.getValue("f").label)
            assertEquals("f", (items.getValue("m").container as Container.Folder).folderId)
            val widget = items.getValue("w")
            assertTrue(widget.widgetPadding)
            assertEquals(Span(4, 2), widget.span)
            assertEquals(Cell(0, 1), widget.cell)
            assertEquals(Span(2, 1), widget.target.minSpan)
            val cards = runBlocking { db.panelCardDao().cards() }.associate { it.id to it.toModel() }
            assertEquals(setOf("m1", "c"), cards.keys)
            assertTrue(cards.getValue("c").padding)
            assertEquals(160, cards.getValue("c").heightDp)
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB = "migration-test.db"
    }
}
