package io.github.ninock.pocketlauncher.home

import android.util.Log
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.data.LayoutSnapshots
import io.github.ninock.pocketlauncher.widgets.WidgetHost
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.runners.model.MultipleFailureException
import java.io.File
import java.util.Base64
import java.util.UUID

/**
 * The phone owner's home as [OwnerHomeBackup] sees it: its layout, the left panel's cards, and its settings (the whole
 * settings store, which holds the hidden apps, label overrides, "Search with", the gestures, the panel's mode and the
 * rest), to read and to put back.
 */
interface OwnerHome {
    suspend fun layout(): Layout

    /** The left panel's cards, or null when they can't be read now (a read-only session). */
    suspend fun panelCards(): List<PanelCard>?

    /** Stores [cards] as the panel's cards, replacing what is there; false when they could not be stored. */
    suspend fun putPanelCards(cards: List<PanelCard>): Boolean

    /** Everything in the settings store, by key (`SettingsStore.readAll`). */
    suspend fun settings(): Map<String, Any>

    /** Stores [layout] as home's layout; false when it could not be stored. */
    suspend fun putLayout(layout: Layout): Boolean

    /** Replaces the whole settings store with [settings]; false when it could not be stored. */
    suspend fun putSettings(settings: Map<String, Any>): Boolean
}

/** Runs a suspending block to its end from a test thread: the guard's `runBlocking`, with a timeout. */
interface Blocking {
    fun <T> run(block: suspend () -> T): T
}

/**
 * What the owner's home was before a test: put back afterwards. [panelCards] null means they couldn't be read when it
 * was backed up, and are then left as they are.
 */
class OwnerHomeState(val layout: Layout, val settings: Map<String, Any>, val panelCards: List<PanelCard>? = null)

/** A backup left by an earlier run could not be put back. It is kept, untouched, for the next run to retry. */
class LeftOverBackupException(message: String) : IllegalStateException(message)

/**
 * The owner's home could not be put back after a test (a store refused it, or the restore threw or timed out). The run
 * must fail: the backup and the widget-sweep hold stay in place, and the next guarded run retries.
 */
class OwnerHomeNotRestoredException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/**
 * The backup logic of `OwnerHomeGuard` (androidTest), kept apart so the JVM tests cover it too: the owner's layout,
 * panel cards and settings are written to [dir] before a test that may change them, and put back after it. The layout
 * and the panel's cards share one file (a layout snapshot holds both).
 *
 * A backup still in [dir] when a test starts was left by a run that died midway (a crash, a timeout, a killed
 * process). It, not what home shows now (the dead run's test layout and settings), is the owner's. So it is put back
 * first, and it is never replaced or pruned while it may be the only copy of the owner's home:
 * - put back fine: it stays as the backup, and the test runs;
 * - can't be read or put back: the test setup fails loudly, and the backup stays exactly as it was.
 *
 * The layout is backed up first and the settings second, each file written whole before it counts (a part file,
 * then a rename). So a leftover layout without settings means the earlier run died before its test began: the
 * settings as they are now are the owner's, and are backed up beside it.
 *
 * While a test layout may be stored, the launcher's widget sweep is held ([hold], a file named
 * [WidgetHost.SWEEP_HOLD_FILE] in [dir], the app's files folder): a process started meanwhile (the run died, and
 * Android restarted the launcher as home) must not delete the owner's widget ids because the test layout doesn't
 * reference them. The hold is written before anything else and removed only once the owner's home is back, so a dead
 * run leaves it until a later run puts the owner's home back.
 */
class OwnerHomeBackup(private val dir: File, private val home: OwnerHome, private val hold: File = File(dir, WidgetHost.SWEEP_HOLD_FILE)) {
    private val layoutBackup = LayoutSnapshots(File(dir, "test-owner-layout"), keep = 1)
    private val settingsBackup = File(dir, SETTINGS_FILE)

    /** Before a test: the owner's home, backed up (or restored from a leftover backup, which then stays the backup). */
    suspend fun backUp(): OwnerHomeState {
        hold.writeText("Held by OwnerHomeGuard until the owner's home is put back\n")
        if (layoutBackup.files().isNotEmpty()) return restoreLeftOver()
        val owner = OwnerHomeState(home.layout(), home.settings(), home.panelCards())
        layoutBackup.write(owner.layout, owner.panelCards)
        writeSettings(owner.settings)
        return owner
    }

    /**
     * After a test: puts [owner] back. The backup is deleted only once the layout, the panel's cards (when they were
     * known) and the settings are all back; otherwise it is kept for the next run, and this returns false.
     */
    suspend fun restore(owner: OwnerHomeState): Boolean {
        val layoutBack = home.putLayout(owner.layout)
        val cardsBack = owner.panelCards?.let { home.putPanelCards(it) } ?: true
        val settingsBack = home.putSettings(owner.settings)
        if (!layoutBack || !cardsBack || !settingsBack) {
            Log.e(TAG, "The owner's home could not be put back; the next test run will retry")
            return false
        }
        layoutBackup.files().forEach { it.delete() }
        settingsBackup.delete()
        hold.delete()
        return true
    }

    /**
     * Runs [test] between [backUp] and [restore], each run through [blocking] (the guard's `runBlocking` with a
     * timeout), and puts the owner's home back whatever the test did. A restore that fails, by returning false or by
     * throwing (a timeout, say), fails the run with [OwnerHomeNotRestoredException]: a green run must mean the owner's
     * home is back. The backup and the hold then stay for the next run. When the test failed too, both failures are
     * reported, the test's first.
     */
    fun guard(test: String, blocking: Blocking, body: () -> Unit) {
        val owner = blocking.run { backUp() }
        val failures = ArrayList<Throwable>()
        try {
            body()
        } catch (t: Throwable) {
            failures += t
        }
        val notBack = try {
            if (blocking.run { restore(owner) }) null else OwnerHomeNotRestoredException(notRestored(test))
        } catch (t: Throwable) {
            OwnerHomeNotRestoredException(notRestored(test), t)
        }
        if (notBack != null) {
            Log.e(TAG, notBack.message, notBack.cause)
            failures += notBack
        }
        MultipleFailureException.assertEmpty(failures)
    }

    private fun notRestored(test: String) =
        "$test: the owner's home could not be put back. Its backup (in $dir) and the widget-sweep hold are kept; the " +
            "next guarded run puts it back"

    private suspend fun restoreLeftOver(): OwnerHomeState {
        Log.w(TAG, "Restoring the owner's home left behind by an interrupted test run")
        val snapshot = layoutBackup.newestSnapshot()
            ?: throw LeftOverBackupException("The owner's home backup in ${layoutBackup.files().first().parent} can't be read; it was kept")
        val layout = snapshot.layout
        // Without a settings backup the earlier run died before its test began, so the settings are the owner's as
        // they are: they are backed up now, beside the leftover layout. Both are read before anything is put back.
        val savedSettings = if (settingsBackup.exists()) readSettings() else null
        if (!home.putLayout(layout)) {
            throw LeftOverBackupException("The owner's home left by an interrupted run could not be put back; the backup was kept")
        }
        val cards = snapshot.panelCards
        if (cards != null && !home.putPanelCards(cards)) {
            throw LeftOverBackupException("The owner's panel cards left by an interrupted run could not be put back; the backup was kept")
        }
        if (savedSettings != null && !home.putSettings(savedSettings)) {
            throw LeftOverBackupException("The owner's settings left by an interrupted run could not be put back; the backup was kept")
        }
        val settings = savedSettings ?: home.settings().also(::writeSettings)
        return OwnerHomeState(layout, settings, cards)
    }

    /** Writes [settings] whole: to a part file first, renamed into place once complete. */
    private fun writeSettings(settings: Map<String, Any>) {
        val part = File(dir, "$SETTINGS_FILE.${UUID.randomUUID()}.part")
        try {
            part.writeText(encodeSettings(settings))
            if (!part.renameTo(settingsBackup)) {
                settingsBackup.delete()
                check(part.renameTo(settingsBackup)) { "The owner's settings backup could not be written" }
            }
        } finally {
            part.delete()
        }
    }

    private fun readSettings(): Map<String, Any> = try {
        decodeSettings(settingsBackup.readText())
    } catch (e: Exception) {
        throw LeftOverBackupException("The owner's settings backup $settingsBackup can't be read (${e.message}); it was kept")
    }

    companion object {
        private const val TAG = "OwnerHomeGuard"

        /** The settings backup's file name, in the guard's folder. */
        const val SETTINGS_FILE = "test-owner-settings.json"

        /**
         * [settings] as JSON, each value with its type, so it reads back exactly (an Int stays an Int, a set a set):
         * `{"key": {"type": "int", "value": 3}, …}`.
         */
        fun encodeSettings(settings: Map<String, Any>): String = buildJsonObject {
            settings.toSortedMap().forEach { (key, value) ->
                val (type, json) = when (value) {
                    is Boolean -> "boolean" to JsonPrimitive(value)
                    is Int -> "int" to JsonPrimitive(value)
                    is Long -> "long" to JsonPrimitive(value)
                    is Float -> "float" to JsonPrimitive(value)
                    is Double -> "double" to JsonPrimitive(value)
                    is String -> "string" to JsonPrimitive(value)
                    is ByteArray -> "bytes" to JsonPrimitive(Base64.getEncoder().encodeToString(value))
                    is Set<*> -> "strings" to JsonArray(value.map { JsonPrimitive(it as String) })
                    else -> throw IllegalArgumentException("Setting $key has a value of an unknown type")
                }
                put(key, JsonObject(mapOf("type" to JsonPrimitive(type), "value" to json)))
            }
        }.toString()

        /** The inverse of [encodeSettings]; throws on anything it can't read. */
        fun decodeSettings(text: String): Map<String, Any> = Json.parseToJsonElement(text).jsonObject.mapValues { (key, entry) ->
            val value = entry.jsonObject.getValue("value")
            when (val type = entry.jsonObject.getValue("type").jsonPrimitive.content) {
                "boolean" -> value.jsonPrimitive.boolean
                "int" -> value.jsonPrimitive.int
                "long" -> value.jsonPrimitive.long
                "float" -> value.jsonPrimitive.float
                "double" -> value.jsonPrimitive.double
                "string" -> value.jsonPrimitive.content
                "bytes" -> Base64.getDecoder().decode(value.jsonPrimitive.content)
                "strings" -> value.jsonArray.mapTo(LinkedHashSet()) { it.jsonPrimitive.content }
                else -> throw IllegalArgumentException("Setting $key has an unknown type $type")
            }
        }
    }
}
