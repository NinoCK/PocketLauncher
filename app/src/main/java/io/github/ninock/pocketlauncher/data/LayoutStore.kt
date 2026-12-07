package io.github.ninock.pocketlauncher.data

import android.content.Context
import android.database.sqlite.SQLiteAccessPermException
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.database.sqlite.SQLiteOutOfMemoryException
import android.database.sqlite.SQLiteReadOnlyDatabaseException
import android.database.sqlite.SQLiteTableLockedException
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutDiff
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import java.io.File

/**
 * Durable storage for the layout. [LayoutRepository] is its only caller and serializes every call, so
 * implementations need no locking of their own. All calls block on disk: call them off the main thread.
 */
interface LayoutStore {
    /**
     * Reads the whole layout. Throws [LayoutUnreadableException] when the stored data can never be read as it is
     * (corrupt, a newer schema, an undecodable row); any other exception means a passing problem.
     */
    suspend fun read(): Layout

    /** Applies [diff] in one transaction: all of it or nothing. */
    suspend fun write(diff: LayoutDiff)

    /** Replaces everything with [layout] in one transaction. */
    suspend fun replaceAll(layout: Layout)

    /**
     * Closes the database and moves its files aside untouched; the next call starts a fresh, empty database.
     * Returns where the files went. Throws when they could not be moved, in which case nothing may be written.
     */
    suspend fun quarantine(): String

    /** Reads the left panel's cards (Milestone F), in position order. Throws when they can't be read. */
    suspend fun readPanelCards(): List<PanelCard>

    /** Replaces the left panel's cards with [cards] in one transaction. */
    suspend fun writePanelCards(cards: List<PanelCard>)

    /**
     * Replaces everything, the layout with [layout] and the left panel's cards with [cards], together (L2: a restore,
     * through [LayoutRepository.replaceHome]). This default writes one and then the other; a store that can do both in
     * one transaction does.
     */
    suspend fun replaceAll(layout: Layout, cards: List<PanelCard>) {
        replaceAll(layout)
        writePanelCards(cards)
    }
}

/** [LayoutStore] on Room. The database opens lazily, on the first call. */
class RoomLayoutStore(
    context: Context,
    private val name: String = LayoutDatabase.NAME,
    private val clock: () -> Long = System::currentTimeMillis,
) : LayoutStore {
    private val appContext = context.applicationContext
    private var db: LayoutDatabase? = null

    private fun database(): LayoutDatabase = db ?: LayoutDatabase.open(appContext, name).also { db = it }

    override suspend fun read(): Layout = try {
        val database = database()
        val (pages, items) = database.withTransaction {
            val dao = database.layoutDao()
            dao.pages() to dao.items()
        }
        decodeLayout(pages, items)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw classifyReadFailure(e)
    }

    override suspend fun write(diff: LayoutDiff) {
        if (diff.isEmpty) return
        val database = database()
        database.withTransaction {
            val dao = database.layoutDao()
            diff.deleteItemIds.chunked(CHUNK).forEach { dao.deleteItems(it) }
            diff.deletePageIds.chunked(CHUNK).forEach { dao.deletePages(it) }
            if (diff.upsertPages.isNotEmpty()) dao.upsertPages(diff.upsertPages.map { it.toEntity() })
            if (diff.upsertItems.isNotEmpty()) dao.upsertItems(diff.upsertItems.map { it.toEntity() })
        }
    }

    override suspend fun replaceAll(layout: Layout) {
        val database = database()
        database.withTransaction {
            val dao = database.layoutDao()
            dao.clearItems()
            dao.clearPages()
            if (layout.pages.isNotEmpty()) dao.upsertPages(layout.pages.map { it.toEntity() })
            if (layout.items.isNotEmpty()) dao.upsertItems(layout.items.map { it.toEntity() })
        }
    }

    /** Both in one transaction (Room nests [replaceAll] and [writePanelCards]'s own transactions in it). */
    override suspend fun replaceAll(layout: Layout, cards: List<PanelCard>) {
        database().withTransaction {
            replaceAll(layout)
            writePanelCards(cards)
        }
    }

    override suspend fun quarantine(): String {
        db?.close()
        db = null
        val main = appContext.getDatabasePath(name)
        val stamp = clock()
        val target = File(main.parentFile, "$name.broken-$stamp")
        for (suffix in listOf("", "-wal", "-shm", "-journal")) {
            val file = File(main.path + suffix)
            if (file.exists() && !file.renameTo(File(target.path + suffix))) {
                error("Could not move ${file.name} aside")
            }
        }
        return target.path
    }

    override suspend fun readPanelCards(): List<PanelCard> = database().panelCardDao().cards().map { it.toModel() }

    override suspend fun writePanelCards(cards: List<PanelCard>) {
        val database = database()
        database.withTransaction {
            val dao = database.panelCardDao()
            dao.clear()
            if (cards.isNotEmpty()) dao.upsert(cards.map { it.toEntity() })
        }
    }

    private companion object {
        /** Stays under SQLite's 999 bound-variable limit on Android 10. */
        const val CHUNK = 500
    }
}

/**
 * Sorts a failed read into "unreadable" ([LayoutUnreadableException]: corruption, a schema Room can't open, a bad
 * row) and "passing" (returned unchanged: disk full, a locked database or table, a read-only file, can't open, I/O,
 * out of memory, anything unknown).
 * Only the first kind may quarantine the database, so a healthy file is never moved aside by a passing problem.
 */
internal fun classifyReadFailure(e: Exception): Exception {
    if (e is LayoutUnreadableException) return e
    val chain = generateSequence<Throwable>(e) { it.cause }.take(MAX_CAUSES).toList()
    val passing = chain.any {
        it is SQLiteFullException || it is SQLiteDatabaseLockedException || it is SQLiteCantOpenDatabaseException ||
            it is SQLiteDiskIOException || it is SQLiteAccessPermException || it is SQLiteOutOfMemoryException ||
            it is SQLiteTableLockedException || it is SQLiteReadOnlyDatabaseException ||
            it is java.io.IOException
    }
    if (passing) return e
    val unreadable = chain.any {
        it is SQLiteDatabaseCorruptException || it is LayoutUnreadableException || it is SQLiteException ||
            // Room: a missing migration (for example after a downgrade) or a schema that fails its integrity check.
            it is IllegalStateException
    }
    return if (unreadable) LayoutUnreadableException("The layout database can't be read: ${e.message}", e) else e
}

private const val MAX_CAUSES = 8
