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

    private companion object {
        const val DB = "migration-test.db"
    }
}
