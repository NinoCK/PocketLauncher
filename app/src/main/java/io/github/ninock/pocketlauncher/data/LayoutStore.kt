package io.github.ninock.pocketlauncher.data

import android.content.Context
import androidx.room.withTransaction
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutDiff
import java.io.File

/**
 * Durable storage for the layout. [LayoutRepository] is its only caller and serializes every call, so
 * implementations need no locking of their own. All calls block on disk: call them off the main thread.
 */
interface LayoutStore {
    /** Reads the whole layout. Throws when the database can't be opened or a row can't be decoded. */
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

    override suspend fun read(): Layout {
        val database = database()
        val (pages, items) = database.withTransaction {
            val dao = database.layoutDao()
            dao.pages() to dao.items()
        }
        return decodeLayout(pages, items)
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

    private companion object {
        /** Stays under SQLite's 999 bound-variable limit on Android 10. */
        const val CHUNK = 500
    }
}
