package io.github.ninock.pocketlauncher.backup

import android.appwidget.AppWidgetManager
import android.content.Context
import android.net.Uri
import android.util.Log
import io.github.ninock.pocketlauncher.BuildConfig
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.apps.CatalogProfile
import io.github.ninock.pocketlauncher.core.backup.BackupProfile
import io.github.ninock.pocketlauncher.core.backup.InstalledHere
import io.github.ninock.pocketlauncher.core.backup.ProviderKey
import io.github.ninock.pocketlauncher.core.backup.RestorePlan
import io.github.ninock.pocketlauncher.core.backup.SerialMapping
import io.github.ninock.pocketlauncher.core.backup.planRestore
import io.github.ninock.pocketlauncher.core.backup.settingsToBackUp
import io.github.ninock.pocketlauncher.core.backup.settingsToRestore
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.data.LayoutRepository
import io.github.ninock.pocketlauncher.home.HomeEditor
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException

/** Why a picked file can't be restored (L2). */
enum class RestoreProblem {
    /** The file couldn't be opened or read, or is far too big to be a backup. */
    UNREADABLE,

    /** It isn't a PocketLauncher backup. */
    NOT_A_BACKUP,

    /** It was made by a newer version, in a format this one doesn't read. */
    TOO_NEW,

    /** It is a backup, but damaged. */
    DAMAGED,
}

/**
 * A backup file read and planned for this phone (L2), waiting for the user's yes: the [backup], the [plan] its restore
 * would store, the [mapping] of its profiles to this phone's (its settings are moved by it when applied), and the
 * [summary] the confirmation shows.
 */
class PreparedRestore(val backup: Backup, val plan: RestorePlan, val mapping: SerialMapping) {
    val summary: RestoreSummary = summaryOf(backup, plan)
}

/** What [HomeBackups.prepare] found in a file. */
sealed interface RestoreRead {
    data class Ready(val restore: PreparedRestore) : RestoreRead

    data class Problem(val problem: RestoreProblem) : RestoreRead
}

/** How applying a restore went. */
enum class RestoreOutcome {
    /** Home, the panel's cards and the settings are the backup's now. */
    RESTORED,

    /** Home couldn't be replaced (a read-only session, a failed snapshot or write): nothing changed. */
    HOME_FAILED,

    /** Home and the panel were restored, but the settings couldn't be written: they are as they were. */
    SETTINGS_FAILED,
}

/**
 * Backing up home to a file, and restoring it from one (L2; spec §6.6's restore path):
 * - [backUp] writes the stored layout and panel cards, every setting but the [PHONE_ONLY_SETTINGS], the profiles, each
 *   widget card's profile and the names of the apps and widgets home holds ([Backup], [BackupCodec]) to a document the
 *   user created with the system's file picker.
 * - [prepare] reads and checks a file the user picked, and plans its restore against this phone (`:core`'s
 *   [planRestore]: profiles mapped, apps not installed here left out, widgets as placeholders).
 * - [restore] applies a confirmed plan: home and the panel's cards first, through [HomeEditor.replaceHome] (a snapshot,
 *   then both in one transaction; pins and widget ids kept in step), then all the settings in one DataStore write.
 *
 * Everything stays on the phone and in the file the user chose: no network, no Android cloud backup (which stays off).
 */
class HomeBackups(
    context: Context,
    private val layout: LayoutRepository,
    private val editor: HomeEditor,
    private val settings: SettingsStore,
    private val catalog: AppCatalog,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val app = context.applicationContext

    /** Writes a backup of home to [uri]. False when home can't be read (a read-only session) or the file can't be written. */
    suspend fun backUp(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val backup = current() ?: return@withContext false
            write(uri, BackupCodec.encode(backup))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Backup failed", e)
            false
        }
    }

    /**
     * Reads the backup at [uri] and plans its restore on this phone; nothing is written. A file that passed the checks
     * but can't be planned (a hand-edited one, say) reads as damaged rather than failing.
     */
    suspend fun prepare(uri: Uri): RestoreRead = withContext(Dispatchers.IO) {
        val text = try {
            read(uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Backup file unreadable", e)
            null
        } ?: return@withContext RestoreRead.Problem(RestoreProblem.UNREADABLE)
        when (val read = BackupCodec.decode(text)) {
            BackupRead.NotABackup -> RestoreRead.Problem(RestoreProblem.NOT_A_BACKUP)
            is BackupRead.TooNew -> RestoreRead.Problem(RestoreProblem.TOO_NEW)
            BackupRead.Damaged -> RestoreRead.Problem(RestoreProblem.DAMAGED)
            is BackupRead.Read -> try {
                RestoreRead.Ready(plan(read.backup))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Backup file couldn't be planned", e)
                RestoreRead.Problem(RestoreProblem.DAMAGED)
            }
        }
    }

    /**
     * Applies [restore]: replaces home and the panel's cards (after a snapshot of the current ones), then every setting
     * but the [PHONE_ONLY_SETTINGS], which keep this phone's values. Settings are written only once home is restored.
     */
    suspend fun restore(restore: PreparedRestore): RestoreOutcome {
        if (!editor.replaceHome(restore.plan.layout, restore.plan.cards)) return RestoreOutcome.HOME_FAILED
        val written = try {
            val values = settingsToRestore(restore.backup.settings, settings.readAll(), PHONE_ONLY_SETTINGS, restore.mapping)
            settings.replaceAll(values)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Restoring the settings failed", e)
            false
        }
        return if (written) RestoreOutcome.RESTORED else RestoreOutcome.SETTINGS_FAILED
    }

    /** The backup of home as stored now; null when the panel's cards can't be read. Binder calls: call on IO. */
    private suspend fun current(): Backup? {
        val home = layout.awaitLoaded()
        val cards = layout.panelCards() ?: return null
        val profiles = catalog.profiles()
        val manager = AppWidgetManager.getInstance(app)
        val widgetIds = home.items.filter { it.kind == ItemKind.WIDGET }.mapNotNull { it.target.widgetId } +
            cards.filter { it.kind == PanelCardKind.WIDGET }.mapNotNull { it.widgetId }
        val infos = widgetIds.associateWith { id -> manager.getAppWidgetInfo(id) }
        val widgetLabels = infos.values.filterNotNull().mapNotNull { info ->
            try {
                info.provider.flattenToString() to info.loadLabel(app.packageManager)
            } catch (_: RuntimeException) {
                null
            }
        }.toMap()
        val cardProfiles = cards.mapNotNull { card ->
            val user = card.widgetId?.let { infos[it] }?.profile ?: return@mapNotNull null
            profiles.firstOrNull { it.user == user }?.let { card.id to it.serial }
        }.toMap()
        val packages = home.items.mapNotNullTo(HashSet()) { it.target.ownerPackage } +
            cards.mapNotNull { card -> card.widgetProvider?.substringBefore('/') }
        val appLabels = catalog.state.first { it.loaded }.apps
            .filter { it.key.packageName in packages }
            .associate { it.key.packageName to it.label }
        return Backup(
            createdAt = clock(),
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            profiles = profiles.map { BackupProfile(it.serial, it.kind) },
            layout = home,
            panelCards = cards,
            panelWidgetProfiles = cardProfiles,
            settings = settingsToBackUp(settings.readAll(), PHONE_ONLY_SETTINGS),
            appLabels = appLabels,
            widgetLabels = widgetLabels,
        )
    }

    /**
     * [backup]'s restore planned against this phone: its profiles mapped to this phone's, checked against the apps the
     * catalog lists and every widget provider installed (those hidden from the picker too, since a widget pinned by an
     * app may be one). A paused work profile can't be checked, so its items are kept as they are.
     */
    private suspend fun plan(backup: Backup): PreparedRestore {
        val profiles = catalog.profiles()
        val mapping = SerialMapping(backup.profiles, profiles.map { BackupProfile(it.serial, it.kind) })
        val state = catalog.state.first { it.loaded }
        val unchecked = setOfNotNull(state.work?.takeIf { it.paused }?.userSerial)
        val here = InstalledHere(state.apps.map { it.key }, providers(profiles), unchecked)
        return PreparedRestore(backup, planRestore(backup.layout, backup.panelCards, backup.panelWidgetProfiles, mapping, here), mapping)
    }

    /** Every widget provider installed in [profiles]; a profile that can't list them lists none. */
    private fun providers(profiles: List<CatalogProfile>): Set<ProviderKey> {
        val manager = AppWidgetManager.getInstance(app)
        return profiles.flatMapTo(HashSet()) { profile ->
            try {
                manager.getInstalledProvidersForProfile(profile.user).map { ProviderKey(it.provider.flattenToString(), profile.serial) }
            } catch (e: RuntimeException) {
                Log.w(TAG, "No widget providers listed for a profile", e)
                emptyList()
            }
        }
    }

    private fun write(uri: Uri, text: String) {
        val resolver = app.contentResolver
        // "wt" truncates a file being replaced; not every provider takes it, and a new document is empty anyway.
        val stream = try {
            resolver.openOutputStream(uri, "wt")
        } catch (_: FileNotFoundException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } ?: resolver.openOutputStream(uri, "w")
        checkNotNull(stream) { "No stream for the backup file" }.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /** The text of the file at [uri]; null when it can't be opened or is over [MAX_BYTES], too big for a backup. */
    private fun read(uri: Uri): String? = app.contentResolver.openInputStream(uri)?.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) return null
        }
        out.toString(Charsets.UTF_8.name())
    }

    private companion object {
        const val TAG = "HomeBackups"

        /** Far more than any home's backup (a few hundred kB at most), and still safe to hold in memory. */
        const val MAX_BYTES = 8 * 1024 * 1024
        const val BUFFER_BYTES = 64 * 1024
    }
}
