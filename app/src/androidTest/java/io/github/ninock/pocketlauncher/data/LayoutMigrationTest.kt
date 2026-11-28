package io.github.ninock.pocketlauncher.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Migration scaffold. Each future schema version adds a `migrate_N_to_N+1` test here that creates the old schema
 * from `app/schemas`, inserts rows, and runs the migration with validation.
 */
@RunWith(AndroidJUnit4::class)
class LayoutMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LayoutDatabase::class.java)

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

    private companion object {
        const val DB = "migration-test.db"
    }
}
