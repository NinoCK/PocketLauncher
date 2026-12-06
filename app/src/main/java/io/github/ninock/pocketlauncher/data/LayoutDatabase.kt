package io.github.ninock.pocketlauncher.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

@Dao
interface LayoutDao {
    @Query("SELECT * FROM pages ORDER BY position")
    suspend fun pages(): List<PageEntity>

    @Query("SELECT * FROM items")
    suspend fun items(): List<ItemEntity>

    @Upsert
    suspend fun upsertPages(pages: List<PageEntity>)

    @Upsert
    suspend fun upsertItems(items: List<ItemEntity>)

    @Query("DELETE FROM pages WHERE id IN (:ids)")
    suspend fun deletePages(ids: List<String>)

    @Query("DELETE FROM items WHERE id IN (:ids)")
    suspend fun deleteItems(ids: List<String>)

    @Query("DELETE FROM pages")
    suspend fun clearPages()

    @Query("DELETE FROM items")
    suspend fun clearItems()
}

/** The left panel's cards (milestone F builds on this). */
@Dao
interface PanelCardDao {
    @Query("SELECT * FROM panel_cards ORDER BY position")
    suspend fun cards(): List<PanelCardEntity>

    @Upsert
    suspend fun upsert(cards: List<PanelCardEntity>)

    @Query("DELETE FROM panel_cards WHERE id IN (:ids)")
    suspend fun delete(ids: List<String>)

    @Query("DELETE FROM panel_cards")
    suspend fun clear()
}

/**
 * The home layout database. Every version's schema is exported to `app/schemas`, and every later version needs a
 * migration ([MIGRATIONS]):
 * - 1: pages, items and panel cards;
 * - 2: `items.folder_style`, a large folder's style (null for everything else);
 * - 3: `items.widget_padding` and `panel_cards.widget_padding`, a widget's Padding (false when off, null when on);
 * - 4: `items.extras` and `panel_cards.extras`, small per-item and per-card values as JSON text (null for none).
 */
@Database(entities = [PageEntity::class, ItemEntity::class, PanelCardEntity::class], version = 4, exportSchema = true)
@TypeConverters(ExtrasConverters::class)
abstract class LayoutDatabase : RoomDatabase() {
    abstract fun layoutDao(): LayoutDao

    abstract fun panelCardDao(): PanelCardDao

    companion object {
        const val NAME = "layout.db"

        /** Version 2 adds large folders: one nullable column, so every existing row reads as before (small folders). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `items` ADD COLUMN `folder_style` TEXT")
            }
        }

        /**
         * Version 3 adds a widget's Padding, on home and on panel cards: one nullable column in each table, so every
         * existing widget reads as Padding on, as it was drawn before.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `items` ADD COLUMN `widget_padding` INTEGER")
                db.execSQL("ALTER TABLE `panel_cards` ADD COLUMN `widget_padding` INTEGER")
            }
        }

        /**
         * Version 4 adds extras, the small per-item and per-card values some features keep: one nullable column in each
         * table, so every existing row reads as having none.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `items` ADD COLUMN `extras` TEXT")
                db.execSQL("ALTER TABLE `panel_cards` ADD COLUMN `extras` TEXT")
            }
        }

        /** Every migration, oldest first. */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)

        /**
         * Opens [name]. There is deliberately no destructive fallback: a database from a newer version, or a corrupt
         * one, makes the first query throw instead of being wiped, so the caller can keep it aside (spec §6.3).
         */
        fun open(context: Context, name: String = NAME): LayoutDatabase =
            Room.databaseBuilder(context.applicationContext, LayoutDatabase::class.java, name)
                .openHelperFactory(KeepCorruptFilesFactory())
                .addMigrations(*MIGRATIONS)
                .build()
    }
}

/**
 * SQLite's default corruption handler deletes the database file. This one leaves it in place, so the failing query
 * throws and the layout store can move the file aside and restore a snapshot.
 */
private class KeepCorruptFilesFactory(
    private val delegate: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory(),
) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val inner = configuration.callback
        val keeping = object : SupportSQLiteOpenHelper.Callback(inner.version) {
            override fun onConfigure(db: SupportSQLiteDatabase) = inner.onConfigure(db)
            override fun onCreate(db: SupportSQLiteDatabase) = inner.onCreate(db)
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = inner.onUpgrade(db, oldVersion, newVersion)
            override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = inner.onDowngrade(db, oldVersion, newVersion)
            override fun onOpen(db: SupportSQLiteDatabase) = inner.onOpen(db)
            override fun onCorruption(db: SupportSQLiteDatabase) {
                // Keep the file untouched; RoomLayoutStore.quarantine moves it aside.
            }
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
            .name(configuration.name)
            .callback(keeping)
            .noBackupDirectory(configuration.useNoBackupDirectory)
            .allowDataLossOnRecovery(configuration.allowDataLossOnRecovery)
            .build()
        return delegate.create(config)
    }
}
