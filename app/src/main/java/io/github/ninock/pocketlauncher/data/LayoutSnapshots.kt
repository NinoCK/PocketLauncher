package io.github.ninock.pocketlauncher.data

import androidx.annotation.WorkerThread
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.panelWidgetIds
import io.github.ninock.pocketlauncher.core.widgets.widgetIds
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * The JSON shape of one snapshot file. [panelCards] is null in snapshots taken before the panel's cards were kept, or
 * while they couldn't be read: unknown, not "none".
 */
@Serializable
internal data class SnapshotFile(
    val version: Int = SNAPSHOT_VERSION,
    val takenAt: Long,
    val pages: List<PageEntity>,
    val items: List<ItemEntity>,
    @SerialName("panel_cards") val panelCards: List<PanelCardEntity>? = null,
)

/** One snapshot: the layout, and the left panel's cards when they were known when it was taken (else null). */
data class LayoutSnapshot(val layout: Layout, val panelCards: List<PanelCard>?)

private const val SNAPSHOT_VERSION = 1

/**
 * [layout] and the panel's [panelCards] (null when they aren't known) in a snapshot file's JSON shape, taken at
 * [takenAt]: exactly the rows the database holds. A backup file (L2) carries home in this shape too.
 */
internal fun snapshotFileOf(layout: Layout, panelCards: List<PanelCard>?, takenAt: Long) = SnapshotFile(
    takenAt = takenAt,
    pages = layout.pages.map { it.toEntity() },
    items = layout.items.map { it.toEntity() },
    panelCards = panelCards?.map { it.toEntity() },
)

/** The layout and panel cards this file holds. Throws [LayoutDecodeException] on a row that doesn't decode. */
internal fun SnapshotFile.toSnapshot(): LayoutSnapshot = LayoutSnapshot(decodeLayout(pages, items), panelCards?.map { it.toModel() })

/**
 * Rolling JSON exports of the layout and the left panel's cards in a folder (spec §6.3): `layout-<millis>.json`,
 * newest [keep] kept. Each file
 * is written to a `.part` file first and renamed, so a crash never leaves a half-written snapshot. The file just
 * written always carries the newest stamp, so it is never pruned, even if the clock went back. Calls block on disk.
 *
 * [folder] is asked for on first use, from a worker thread, since resolving app storage can touch the disk.
 */
class LayoutSnapshots(
    folder: () -> File,
    private val keep: Int = 5,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    constructor(dir: File, keep: Int = 5, clock: () -> Long = System::currentTimeMillis) : this({ dir }, keep, clock)

    private val dir: File by lazy(folder)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Writes a snapshot of [layout] and the panel's [panelCards] (null when they aren't known), and prunes the oldest
     * beyond [keep]. Throws when the file can't be written. Writes are serialized, and each uses its own `.part` name,
     * so two snapshots never collide.
     */
    @WorkerThread
    @Synchronized
    fun write(layout: Layout, panelCards: List<PanelCard>? = null): File {
        dir.mkdirs()
        val stamp = maxOf(clock(), (stamps().firstOrNull() ?: Long.MIN_VALUE) + 1)
        val body = snapshotFileOf(layout, panelCards, stamp)
        val file = File(dir, "$PREFIX$stamp$SUFFIX")
        val part = File(dir, "${file.name}.${UUID.randomUUID()}.part")
        try {
            part.writeText(json.encodeToString(SnapshotFile.serializer(), body))
            if (!part.renameTo(file)) error("Could not write snapshot ${file.name}")
        } finally {
            if (part.exists()) part.delete()
        }
        files().drop(keep).forEach { it.delete() }
        return file
    }

    /** The newest snapshot's layout that decodes, skipping damaged ones; null when there is none. */
    @WorkerThread
    fun newest(): Layout? = newestSnapshot()?.layout

    /** The newest snapshot that decodes (layout and panel cards), skipping damaged ones; null when there is none. */
    @WorkerThread
    fun newestSnapshot(): LayoutSnapshot? {
        for (file in files()) {
            try {
                return decode(file)
            } catch (_: Exception) {
                // A damaged or unreadable snapshot: try the next older one.
            }
        }
        return null
    }

    /**
     * Every widget id the retained snapshots hold, in their items and panel cards: the widgets a reset, a test run or
     * a recovery may bring back. Null when a snapshot can't be read, since its widgets can't be known.
     */
    @WorkerThread
    @Synchronized
    fun widgetIds(): Set<Int>? {
        val ids = HashSet<Int>()
        for (file in files()) {
            val snapshot = try {
                decode(file)
            } catch (_: Exception) {
                return null
            }
            ids += widgetIds(snapshot.layout)
            snapshot.panelCards?.let { ids += panelWidgetIds(it) }
        }
        return ids
    }

    private fun decode(file: File): LayoutSnapshot = json.decodeFromString(SnapshotFile.serializer(), file.readText()).toSnapshot()

    /** When the newest snapshot was taken, or null when there is none. */
    @WorkerThread
    fun newestTime(): Long? = stamps().firstOrNull()

    /** Snapshot files, newest first. */
    @WorkerThread
    fun files(): List<File> =
        (dir.listFiles() ?: emptyArray())
            .mapNotNull { f -> stampOf(f)?.let { it to f } }
            .sortedByDescending { it.first }
            .map { it.second }

    private fun stamps(): List<Long> = files().mapNotNull { stampOf(it) }

    private fun stampOf(file: File): Long? =
        file.name.takeIf { it.startsWith(PREFIX) && it.endsWith(SUFFIX) }
            ?.removePrefix(PREFIX)?.removeSuffix(SUFFIX)?.toLongOrNull()

    private companion object {
        const val PREFIX = "layout-"
        const val SUFFIX = ".json"
    }
}
