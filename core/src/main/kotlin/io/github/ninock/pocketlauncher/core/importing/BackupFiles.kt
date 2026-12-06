package io.github.ninock.pocketlauncher.core.importing

/*
 * L3: the files inside a Nova Launcher or Lawnchair backup, and what they say about the home they were made on. Both
 * backups are zip files around a Launcher3-style SQLite database (see Favorites.kt); everything here works from entry
 * names and small metadata files, so the app only has to stream the zip once. The format facts and their sources are
 * in docs/notes/release-1-decisions.md, ## L3.
 */

/** The launchers whose backups Settings › Home › Import from another launcher reads. */
enum class SourceLauncher { NOVA, LAWNCHAIR }

/** The home grid a backup was made on: [columns] across and [rows] down. */
data class SourceGrid(val columns: Int, val rows: Int)

/** What a backup says about the home it was made on, besides its database; each part is null when it doesn't say. */
data class BackupMetadata(val grid: SourceGrid? = null, val dockSlots: Int? = null)

/** Why a backup file couldn't be read; each has its own message on the import screen. */
enum class BackupProblem {
    /** Not a zip, no Nova or Lawnchair marker, or no layout database the importer understands. */
    NOT_A_BACKUP,

    /** Past one of [BackupLimits]: too many entries, too many bytes, too many rows. */
    TOO_LARGE,

    /** The file couldn't be read at all (the provider failed, the storage went away). */
    UNREADABLE,
}

/** A backup that can't be imported, and why ([problem]). */
class BackupException(val problem: BackupProblem, message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The bounds a backup must stay within. A backup is a file from anywhere, so nothing in it is trusted: reading stops,
 * with [BackupProblem.TOO_LARGE], as soon as one is passed. Real backups are far below them (a layout database is
 * tens or hundreds of kilobytes; a wallpaper and a screenshot are the largest entries).
 */
object BackupLimits {
    /** Zip entries looked at. */
    const val MAX_ENTRIES = 512

    /** Bytes of one database entry. */
    const val MAX_DATABASE_BYTES = 32L shl 20

    /** Bytes of all database entries together (each is copied to the cache while the zip is read). */
    const val MAX_DATABASES_BYTES = 64L shl 20

    /** Bytes of a metadata entry (Nova's settings, Lawnchair's info). */
    const val MAX_METADATA_BYTES = 1 shl 20

    /** Bytes read from the zip in all, entries skipped included: bounds a zip bomb. */
    const val MAX_TOTAL_BYTES = 256L shl 20

    /** Rows of the `favorites` table. */
    const val MAX_ROWS = 5_000

    /** The largest grid side a backup's metadata is believed for. */
    const val MAX_GRID_SIDE = 30
}

/** What one zip entry of a backup is to the importer. */
enum class BackupEntry {
    /** A database file (`nova.db`, `launcher.db`, a grid's `launcher_4_by_5.db`…), copied out and opened. */
    DATABASE,

    /** Nova's settings (`nova.xml`): its grid and dock size, and the mark of a Nova backup. */
    NOVA_SETTINGS,

    /** Lawnchair's backup info (`info.pb`, Lawnchair 12 and later): its grid, and the mark of a Lawnchair backup. */
    LAWNCHAIR_INFO,

    /** Lawnchair 2's backup info (`lcbkp`): only the mark of a Lawnchair backup. */
    LAWNCHAIR_LEGACY_INFO,

    /** Anything else (a wallpaper, a screenshot, other settings): skipped. */
    OTHER,
}

/** What the importer does with the zip entry [name]; folders in the name are ignored, and case. */
fun backupEntryKind(name: String): BackupEntry {
    val file = baseName(name)
    return when {
        file == NOVA_SETTINGS -> BackupEntry.NOVA_SETTINGS
        file == LAWNCHAIR_INFO -> BackupEntry.LAWNCHAIR_INFO
        file == LAWNCHAIR_LEGACY_INFO -> BackupEntry.LAWNCHAIR_LEGACY_INFO
        file.endsWith(".db") -> BackupEntry.DATABASE
        else -> BackupEntry.OTHER
    }
}

/**
 * Which launcher made the backup holding [entries] (zip entry names), or null when it is neither's. The entries decide
 * first (Nova's `nova.xml` or `nova.db`; Lawnchair's `info.pb` or Lawnchair 2's `lcbkp`); the file's own name
 * ([fileName], as the document provider shows it) only when they don't, as for an older Nova backup holding just a
 * `launcher.db`. Either way there must be a database among the entries.
 */
fun identifyBackup(entries: Collection<String>, fileName: String?): SourceLauncher? {
    val names = entries.map(::baseName)
    if (names.none { it.endsWith(".db") }) return null
    val kinds = entries.map(::backupEntryKind)
    return when {
        BackupEntry.NOVA_SETTINGS in kinds || NOVA_DATABASE in names -> SourceLauncher.NOVA
        BackupEntry.LAWNCHAIR_INFO in kinds || BackupEntry.LAWNCHAIR_LEGACY_INFO in kinds -> SourceLauncher.LAWNCHAIR
        else -> {
            val file = fileName?.lowercase().orEmpty()
            when {
                file.endsWith(".novabackup") -> SourceLauncher.NOVA
                file.endsWith(".lawnchairbackup") || file.endsWith(".shed") -> SourceLauncher.LAWNCHAIR
                else -> null
            }
        }
    }
}

/**
 * The database entry to read among [databases] (zip entry names): the only one; else, with several, the one for the
 * grid the backup was made on ([metadata]; Launcher3 names a grid's database `launcher_<columns>_by_<rows>.db`); else
 * [source]'s usual name (`nova.db`, then `launcher.db`); else the first. Null when there is none.
 */
fun chooseDatabase(source: SourceLauncher, databases: List<String>, metadata: BackupMetadata): String? {
    val candidates = databases.filter { backupEntryKind(it) == BackupEntry.DATABASE }.distinct()
    if (candidates.size <= 1) return candidates.firstOrNull()
    metadata.grid?.let { grid ->
        val gridName = "launcher_${grid.columns}_by_${grid.rows}.db"
        candidates.firstOrNull { baseName(it) == gridName }?.let { return it }
    }
    val usual = when (source) {
        SourceLauncher.NOVA -> listOf(NOVA_DATABASE, LAUNCHER_DATABASE)
        SourceLauncher.LAWNCHAIR -> listOf(LAUNCHER_DATABASE)
    }
    for (name in usual) candidates.firstOrNull { baseName(it) == name }?.let { return it }
    return candidates.first()
}

/**
 * Nova's grid and dock from its settings file [xml] (an Android shared-preferences file): `desktop_grid` holds
 * "<rows>x<columns>" (followed by other words when subgrid positioning is on), with `desktop_grid_rows` and
 * `desktop_grid_cols` as a fallback; `dock_grid_cols` is the dock's slots. Anything missing or implausible is null.
 */
fun novaMetadata(xml: String): BackupMetadata {
    val values = HashMap<String, String>()
    for (match in PREFERENCE.findAll(xml)) {
        val name = match.groupValues[2]
        val value = match.groupValues[3].ifEmpty { match.groupValues[4] }
        values.putIfAbsent(name, value.trim())
    }
    val fromGrid = values["desktop_grid"]?.let { NOVA_GRID.find(it) }?.let { match ->
        gridOf(columns = match.groupValues[2].toIntOrNull(), rows = match.groupValues[1].toIntOrNull())
    }
    val grid = fromGrid ?: gridOf(values["desktop_grid_cols"]?.toIntOrNull(), values["desktop_grid_rows"]?.toIntOrNull())
    return BackupMetadata(grid, plausibleSide(values["dock_grid_cols"]?.toIntOrNull()))
}

/**
 * Lawnchair's grid and dock from its `info.pb` ([info], a protocol-buffers `BackupInfo`): its field 7 is the grid
 * state, whose field 1 is the grid as "<columns>,<rows>" and field 2 the dock's slots. A malformed file says nothing.
 */
fun lawnchairMetadata(info: ByteArray): BackupMetadata = try {
    var grid: SourceGrid? = null
    var dock: Int? = null
    ProtoReader(info).forEachField { field, reader ->
        if (field == INFO_GRID_STATE) {
            reader.message().forEachField { inner, value ->
                when (inner) {
                    GRID_STATE_SIZE -> {
                        val parts = value.string().split(',')
                        grid = gridOf(parts.getOrNull(0)?.trim()?.toIntOrNull(), parts.getOrNull(1)?.trim()?.toIntOrNull())
                    }
                    GRID_STATE_HOTSEAT -> dock = value.int().takeIf { it in 1..BackupLimits.MAX_GRID_SIDE.toLong() }?.toInt()
                    else -> value.skip()
                }
            }
        } else {
            reader.skip()
        }
    }
    BackupMetadata(grid, dock)
} catch (_: MalformedProtoException) {
    BackupMetadata()
}

/** The length of an SQLite database file's header, the part [sqliteHeaderForReading] looks at. */
const val SQLITE_HEADER_BYTES = 100

/**
 * The first [SQLITE_HEADER_BYTES] of a database entry as the importer's copy should start: null when [header] isn't an
 * SQLite database's. A database saved in write-ahead-log mode comes without its log, so its copy is marked as a
 * rollback-journal database (header bytes 18 and 19), which SQLite opens read-only with nothing beside it.
 */
fun sqliteHeaderForReading(header: ByteArray): ByteArray? {
    if (header.size < SQLITE_HEADER_BYTES) return null
    for (i in SQLITE_MAGIC.indices) if (header[i] != SQLITE_MAGIC[i]) return null
    val copy = header.copyOf()
    if (copy[WRITE_VERSION].toInt() == WAL_MODE) copy[WRITE_VERSION] = ROLLBACK_MODE.toByte()
    if (copy[READ_VERSION].toInt() == WAL_MODE) copy[READ_VERSION] = ROLLBACK_MODE.toByte()
    return copy
}

private fun baseName(name: String): String = name.substringAfterLast('/').substringAfterLast('\\').lowercase()

private fun gridOf(columns: Int?, rows: Int?): SourceGrid? {
    val c = plausibleSide(columns) ?: return null
    val r = plausibleSide(rows) ?: return null
    return SourceGrid(c, r)
}

private fun plausibleSide(value: Int?): Int? = value?.takeIf { it in 1..BackupLimits.MAX_GRID_SIDE }

private const val NOVA_SETTINGS = "nova.xml"
private const val NOVA_DATABASE = "nova.db"
private const val LAUNCHER_DATABASE = "launcher.db"
private const val LAWNCHAIR_INFO = "info.pb"
private const val LAWNCHAIR_LEGACY_INFO = "lcbkp"

/** One shared-preferences value: `<int name="n" value="5" />` or `<string name="n">text</string>`. */
private val PREFERENCE = Regex("""<(string|int|long|boolean|float)\s+name="([^"]{1,200})"(?:\s+value="([^"]{0,200})")?\s*(?:/>|>([^<]{0,200})</\1>)""")

/** Nova's `desktop_grid`: rows, then columns. */
private val NOVA_GRID = Regex("""(\d{1,3})\s*[xX×]\s*(\d{1,3})""")

private const val INFO_GRID_STATE = 7
private const val GRID_STATE_SIZE = 1
private const val GRID_STATE_HOTSEAT = 2

private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
private const val WRITE_VERSION = 18
private const val READ_VERSION = 19
private const val WAL_MODE = 2
private const val ROLLBACK_MODE = 1

private class MalformedProtoException : Exception()

/**
 * Just enough of the protocol-buffers wire format to read a few fields of a small message: varints and
 * length-delimited values, skipping the rest. Anything inconsistent throws [MalformedProtoException].
 */
private class ProtoReader(private val bytes: ByteArray, private var pos: Int = 0, private val end: Int = bytes.size) {
    private var wireType = -1

    /** Calls [block] with each field's number and this reader, positioned on its value, which [block] must read or skip. */
    fun forEachField(block: (Int, ProtoReader) -> Unit) {
        while (pos < end) {
            val tag = varint()
            val field = (tag ushr 3).toInt()
            if (field <= 0) throw MalformedProtoException()
            wireType = (tag and 7).toInt()
            block(field, this)
        }
    }

    /** The current value as an integer; it must be a varint. */
    fun int(): Long {
        if (wireType != WIRE_VARINT) throw MalformedProtoException()
        return varint()
    }

    private fun varint(): Long {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            if (pos >= end) throw MalformedProtoException()
            val b = bytes[pos++].toInt()
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
        throw MalformedProtoException()
    }

    /** The current length-delimited value as a reader of its own. */
    fun message(): ProtoReader {
        val (start, stop) = lengthDelimited()
        return ProtoReader(bytes, start, stop)
    }

    fun string(): String {
        val (start, stop) = lengthDelimited()
        return String(bytes, start, stop - start, Charsets.UTF_8)
    }

    fun skip() {
        when (wireType) {
            WIRE_VARINT -> varint()
            WIRE_FIXED64 -> advance(8)
            WIRE_LENGTH -> lengthDelimited()
            WIRE_FIXED32 -> advance(4)
            else -> throw MalformedProtoException()
        }
    }

    private fun lengthDelimited(): Pair<Int, Int> {
        if (wireType != WIRE_LENGTH) throw MalformedProtoException()
        val length = varint()
        if (length < 0 || length > end - pos) throw MalformedProtoException()
        val start = pos
        pos += length.toInt()
        return start to pos
    }

    private fun advance(count: Int) {
        if (count > end - pos) throw MalformedProtoException()
        pos += count
    }

    private companion object {
        const val WIRE_VARINT = 0
        const val WIRE_FIXED64 = 1
        const val WIRE_LENGTH = 2
        const val WIRE_FIXED32 = 5
    }
}
