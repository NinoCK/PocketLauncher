package io.github.ninock.pocketlauncher.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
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

/** The home layout database. Version 1's schema is exported to `app/schemas`; every later version needs a migration. */
@Database(entities = [PageEntity::class, ItemEntity::class, PanelCardEntity::class], version = 1, exportSchema = true)
abstract class LayoutDatabase : RoomDatabase() {
    abstract fun layoutDao(): LayoutDao

    abstract fun panelCardDao(): PanelCardDao

    companion object {
        const val NAME = "layout.db"

        /**
         * Opens [name]. There is deliberately no destructive fallback: a database from a newer version, or a corrupt
         * one, makes the first query throw instead of being wiped, so the caller can keep it aside (spec §6.3).
         */
        fun open(context: Context, name: String = NAME): LayoutDatabase =
            Room.databaseBuilder(context.applicationContext, LayoutDatabase::class.java, name)
                .openHelperFactory(KeepCorruptFilesFactory())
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
