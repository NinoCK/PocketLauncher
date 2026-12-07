package io.github.ninock.pocketlauncher.importing

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.WorkerThread
import io.github.ninock.pocketlauncher.core.importing.BackupEntry
import io.github.ninock.pocketlauncher.core.importing.BackupException
import io.github.ninock.pocketlauncher.core.importing.BackupLimits
import io.github.ninock.pocketlauncher.core.importing.BackupMetadata
import io.github.ninock.pocketlauncher.core.importing.BackupProblem
import io.github.ninock.pocketlauncher.core.importing.FavoriteRow
import io.github.ninock.pocketlauncher.core.importing.Favorites
import io.github.ninock.pocketlauncher.core.importing.LauncherBackup
import io.github.ninock.pocketlauncher.core.importing.SQLITE_HEADER_BYTES
import io.github.ninock.pocketlauncher.core.importing.SourceLauncher
import io.github.ninock.pocketlauncher.core.importing.backupEntryKind
import io.github.ninock.pocketlauncher.core.importing.chooseDatabase
import io.github.ninock.pocketlauncher.core.importing.identifyBackup
import io.github.ninock.pocketlauncher.core.importing.lawnchairMetadata
import io.github.ninock.pocketlauncher.core.importing.novaMetadata
import io.github.ninock.pocketlauncher.core.importing.sqliteHeaderForReading
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * L3: reads a Nova Launcher or Lawnchair backup the user picked (a document [Uri]) into a [LauncherBackup]. The file
 * is never trusted:
 * - the zip is streamed once, every entry read to its end through one byte budget, so a zip bomb stops at
 *   [BackupLimits.MAX_TOTAL_BYTES]; entries, databases and metadata files have limits of their own;
 * - database entries are copied to the app's cache under names of the reader's own (never the entry's name), only
 *   when they start as an SQLite database, and opened read-only; the cache folder is emptied before and after;
 * - only the `favorites` columns the importer knows are selected, and only those the table has; long text reads as
 *   null, and a table past [BackupLimits.MAX_ROWS] rows is refused.
 *
 * Every failure is a [BackupException] saying which [BackupProblem] it was.
 */
class BackupReader(context: Context) {
    private val appContext = context.applicationContext

    /** Reads the backup at [uri]. Streams a file and opens a database: call it off the main thread. */
    @WorkerThread
    fun read(uri: Uri): LauncherBackup = synchronized(LOCK) {
        val dir = File(appContext.cacheDir, CACHE_DIR)
        dir.deleteRecursively()
        try {
            if (!dir.mkdirs()) throw BackupException(BackupProblem.UNREADABLE, "No room in the cache")
            val resolver = appContext.contentResolver
            val unpacked = unpack(resolver, uri, dir)
            val source = identifyBackup(unpacked.names, displayName(resolver, uri)) ?: throw notABackup("Neither Nova's nor Lawnchair's")
            val metadata = when (source) {
                SourceLauncher.NOVA -> unpacked.novaSettings?.let { novaMetadata(it.toString(Charsets.UTF_8)) }
                SourceLauncher.LAWNCHAIR -> unpacked.lawnchairInfo?.let(::lawnchairMetadata)
            } ?: BackupMetadata()
            val chosen = chooseDatabase(source, unpacked.databases.keys.toList(), metadata) ?: throw notABackup("No SQLite database")
            val (rows, ranks) = readDatabase(unpacked.databases.getValue(chosen))
            LauncherBackup(source, metadata, rows, ranks)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** What streaming the zip found: every entry's name, the databases copied out (entry name to file), the metadata. */
    private class Unpacked {
        val names = ArrayList<String>()
        val databases = LinkedHashMap<String, File>()
        var novaSettings: ByteArray? = null
        var lawnchairInfo: ByteArray? = null
    }

    /** Bytes still allowed: decompressed bytes of every entry ([total]) and of the databases copied out ([databases]). */
    private class Budget {
        var total = BackupLimits.MAX_TOTAL_BYTES
        var databases = BackupLimits.MAX_DATABASES_BYTES
    }

    private fun unpack(resolver: ContentResolver, uri: Uri, dir: File): Unpacked {
        val input = try {
            resolver.openInputStream(uri)
        } catch (e: IOException) {
            throw BackupException(BackupProblem.UNREADABLE, "Couldn't open the file", e)
        } catch (e: SecurityException) {
            throw BackupException(BackupProblem.UNREADABLE, "No access to the file", e)
        } ?: throw BackupException(BackupProblem.UNREADABLE, "The provider gave no stream")
        val out = Unpacked()
        val budget = Budget()
        try {
            ZipInputStream(input.buffered()).use { zip ->
                var entries = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (++entries > BackupLimits.MAX_ENTRIES) throw tooLarge("More than ${BackupLimits.MAX_ENTRIES} entries")
                    if (entry.isDirectory) continue
                    val name = entry.name
                    out.names += name
                    when (backupEntryKind(name)) {
                        BackupEntry.DATABASE -> if (name !in out.databases) {
                            val file = File(dir, "database-${out.databases.size}.sqlite")
                            if (copyDatabase(zip, file, budget)) out.databases[name] = file
                        }
                        BackupEntry.NOVA_SETTINGS -> if (out.novaSettings == null) out.novaSettings = readSmall(zip, budget)
                        BackupEntry.LAWNCHAIR_INFO -> if (out.lawnchairInfo == null) out.lawnchairInfo = readSmall(zip, budget)
                        BackupEntry.LAWNCHAIR_LEGACY_INFO, BackupEntry.OTHER -> Unit
                    }
                    // Whatever is left of the entry is read here, not skipped by the zip stream, so it counts.
                    drain(zip, budget)
                }
            }
        } catch (e: ZipException) {
            throw notABackup("Not a readable zip", e)
        } catch (e: EOFException) {
            throw notABackup("The zip ends early", e)
        } catch (e: IllegalArgumentException) {
            // A malformed entry name.
            throw notABackup("Not a readable zip", e)
        } catch (e: IOException) {
            throw BackupException(BackupProblem.UNREADABLE, "Reading the file failed", e)
        }
        return out
    }

    /**
     * Copies the database entry being read from [zip] to [file], its header made fit for reading. False, copying
     * nothing, when the entry isn't an SQLite database.
     */
    private fun copyDatabase(zip: InputStream, file: File, budget: Budget): Boolean {
        val header = ByteArray(SQLITE_HEADER_BYTES)
        if (readFully(zip, header, budget) < SQLITE_HEADER_BYTES) return false
        val start = sqliteHeaderForReading(header) ?: return false
        file.outputStream().use { out ->
            out.write(start)
            var size = SQLITE_HEADER_BYTES.toLong()
            budget.databases -= SQLITE_HEADER_BYTES
            copyBounded(zip, out, budget) { read ->
                size += read
                budget.databases -= read
                if (size > BackupLimits.MAX_DATABASE_BYTES || budget.databases < 0) throw tooLarge("A database is too large")
            }
        }
        return true
    }

    /** The rest of the entry being read from [zip], at most [BackupLimits.MAX_METADATA_BYTES]. */
    private fun readSmall(zip: InputStream, budget: Budget): ByteArray {
        val out = ByteArrayOutputStream()
        copyBounded(zip, out, budget) { if (out.size() > BackupLimits.MAX_METADATA_BYTES) throw tooLarge("A metadata file is too large") }
        return out.toByteArray()
    }

    /** Reads the rest of the entry being read from [zip], charging [budget], and keeps none of it. */
    private fun drain(zip: InputStream, budget: Budget) = copyBounded(zip, null, budget) {}

    /**
     * Copies [input] to its end into [out] (nowhere when null), charging [budget]; [onRead] sees each chunk's size
     * after it is written.
     */
    private inline fun copyBounded(input: InputStream, out: OutputStream?, budget: Budget, onRead: (Int) -> Unit) {
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return
            charge(budget, read)
            out?.write(buffer, 0, read)
            onRead(read)
        }
    }

    /** Fills [target] from [input] as far as it goes; the number of bytes read. */
    private fun readFully(input: InputStream, target: ByteArray, budget: Budget): Int {
        var filled = 0
        while (filled < target.size) {
            val read = input.read(target, filled, target.size - filled)
            if (read < 0) break
            charge(budget, read)
            filled += read
        }
        return filled
    }

    private fun charge(budget: Budget, bytes: Int) {
        budget.total -= bytes
        if (budget.total < 0) throw tooLarge("More than ${BackupLimits.MAX_TOTAL_BYTES} bytes")
    }

    /**
     * The rows of [file]'s `favorites` table, and its `workspaceScreens` ranks when it has that table. Refused as not
     * a backup when it isn't a database SQLite can read, or has no `favorites` table with `_id`, `container` and
     * `itemType`.
     */
    private fun readDatabase(file: File): Pair<List<FavoriteRow>, Map<Long, Int>> {
        val db = try {
            // A handler that does nothing: the default one deletes a database it finds corrupt.
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS, IGNORE_CORRUPTION)
        } catch (e: SQLiteException) {
            throw notABackup("Not a database SQLite opens", e)
        }
        return try {
            db.use { readTables(it) }
        } catch (e: SQLiteException) {
            throw notABackup("The database can't be read", e)
        }
    }

    private fun readTables(db: SQLiteDatabase): Pair<List<FavoriteRow>, Map<Long, Int>> {
        val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { cursor ->
            buildSet { while (cursor.moveToNext()) cursor.getString(0)?.let { add(it.lowercase()) } }
        }
        if (Favorites.TABLE.lowercase() !in tables) throw notABackup("No favorites table")
        val columns = columnsOf(db, Favorites.TABLE)
        if (Favorites.REQUIRED_COLUMNS.any { it.lowercase() !in columns }) throw notABackup("The favorites table lacks its key columns")
        val selected = Favorites.COLUMNS.filter { it.lowercase() in columns }
        val select = selected.joinToString { column ->
            val quoted = quote(column)
            if (column in Favorites.TEXT_COLUMNS) "CASE WHEN length($quoted) <= ${Favorites.MAX_TEXT} THEN $quoted END" else quoted
        }
        val rows = ArrayList<FavoriteRow>()
        db.rawQuery("SELECT $select FROM ${quote(Favorites.TABLE)} LIMIT ${BackupLimits.MAX_ROWS + 1}", null).use { cursor ->
            if (cursor.count > BackupLimits.MAX_ROWS) throw tooLarge("More than ${BackupLimits.MAX_ROWS} rows")
            while (cursor.moveToNext()) {
                val values = HashMap<String, Any?>(selected.size * 2)
                selected.forEachIndexed { index, column -> values[column] = valueOf(cursor, index) }
                FavoriteRow.of(values)?.let(rows::add)
            }
        }
        return rows to screenRanks(db, tables)
    }

    /** Older Launcher3 databases' page order, screen id to rank; empty without a readable `workspaceScreens` table. */
    private fun screenRanks(db: SQLiteDatabase, tables: Set<String>): Map<Long, Int> {
        if (Favorites.SCREENS_TABLE.lowercase() !in tables) return emptyMap()
        val columns = columnsOf(db, Favorites.SCREENS_TABLE)
        if (Favorites.SCREEN_ID.lowercase() !in columns || Favorites.SCREEN_RANK.lowercase() !in columns) return emptyMap()
        val query = "SELECT ${quote(Favorites.SCREEN_ID)}, ${quote(Favorites.SCREEN_RANK)} FROM ${quote(Favorites.SCREENS_TABLE)} " +
            "LIMIT ${BackupLimits.MAX_ROWS}"
        return db.rawQuery(query, null).use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val id = valueOf(cursor, 0) as? Long ?: continue
                    val rank = valueOf(cursor, 1) as? Long ?: continue
                    if (rank in Int.MIN_VALUE..Int.MAX_VALUE) putIfAbsent(id, rank.toInt())
                }
            }
        }
    }

    /** The lowercased column names of [table]. */
    private fun columnsOf(db: SQLiteDatabase, table: String): Set<String> =
        db.rawQuery("PRAGMA table_info(${quote(table)})", null).use { cursor ->
            val name = cursor.getColumnIndex("name")
            buildSet { if (name >= 0) while (cursor.moveToNext()) cursor.getString(name)?.let { add(it.lowercase()) } }
        }

    /** A value as SQLite holds it: a Long, Double or String; null for null and blobs. */
    private fun valueOf(cursor: Cursor, index: Int): Any? = when (cursor.getType(index)) {
        Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
        Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)
        Cursor.FIELD_TYPE_STRING -> cursor.getString(index)
        else -> null
    }

    /** The file's name as its provider shows it, for telling the backup's launcher apart; null when unknown. */
    private fun displayName(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }
    } catch (_: RuntimeException) {
        null
    }

    private companion object {
        /** The cache folder databases are copied to while a backup is read; emptied before and after. */
        const val CACHE_DIR = "layout-import"
        const val BUFFER_BYTES = 64 * 1024

        /** One read at a time: they share [CACHE_DIR]. */
        val LOCK = Any()

        val IGNORE_CORRUPTION = DatabaseErrorHandler { }

        /** An identifier quoted for SQL; the importer's own names only, never one read from the file. */
        fun quote(identifier: String): String = "\"$identifier\""

        fun notABackup(message: String, cause: Throwable? = null) = BackupException(BackupProblem.NOT_A_BACKUP, message, cause)

        fun tooLarge(message: String) = BackupException(BackupProblem.TOO_LARGE, message)
    }
}
