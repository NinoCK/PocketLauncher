package io.github.ninock.pocketlauncher.data

import androidx.annotation.WorkerThread
import io.github.ninock.pocketlauncher.core.layout.Layout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** The JSON shape of one snapshot file. */
@Serializable
internal data class SnapshotFile(
    val version: Int = SNAPSHOT_VERSION,
    val takenAt: Long,
    val pages: List<PageEntity>,
    val items: List<ItemEntity>,
)

private const val SNAPSHOT_VERSION = 1

/**
 * Rolling JSON exports of the layout in a folder (spec §6.3): `layout-<millis>.json`, newest [keep] kept. Each file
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
     * Writes a snapshot of [layout] and prunes the oldest beyond [keep]. Throws when the file can't be written.
     * Writes are serialized, and each uses its own `.part` name, so two snapshots never collide.
     */
    @WorkerThread
    @Synchronized
    fun write(layout: Layout): File {
        dir.mkdirs()
        val stamp = maxOf(clock(), (stamps().firstOrNull() ?: Long.MIN_VALUE) + 1)
        val body = SnapshotFile(
            takenAt = stamp,
            pages = layout.pages.map { it.toEntity() },
            items = layout.items.map { it.toEntity() },
        )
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

    /** The newest snapshot that decodes, skipping damaged ones; null when there is none. */
    @WorkerThread
    fun newest(): Layout? {
        for (file in files()) {
            try {
                val body = json.decodeFromString(SnapshotFile.serializer(), file.readText())
                return decodeLayout(body.pages, body.items)
            } catch (_: Exception) {
                // A damaged or unreadable snapshot: try the next older one.
            }
        }
        return null
    }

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
