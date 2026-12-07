package io.github.ninock.pocketlauncher.backup

import io.github.ninock.pocketlauncher.core.backup.BackupProfile
import io.github.ninock.pocketlauncher.core.backup.LeftOutReason
import io.github.ninock.pocketlauncher.core.backup.RestorePlan
import io.github.ninock.pocketlauncher.core.backup.SettingsJson
import io.github.ninock.pocketlauncher.core.backup.isWellFormed
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.data.SnapshotFile
import io.github.ninock.pocketlauncher.data.snapshotFileOf
import io.github.ninock.pocketlauncher.data.toSnapshot
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.text.Collator
import java.time.LocalDate
import java.util.Locale

/** What a backup file says it is in its `format` field, so no other JSON file is ever taken for one. */
internal const val BACKUP_FORMAT = "io.github.ninock.pocketlauncher.backup"

/** The backup format this version writes. It reads this one and any older; a newer one is refused, never guessed at. */
internal const val BACKUP_FORMAT_VERSION = 1

/** The MIME type a backup file is created with: it has none of its own, and this one keeps the name as given. */
const val BACKUP_MIME_TYPE = "application/octet-stream"

/** The name a new backup file is offered under, with the day it is made: `PocketLauncher-2026-12-06.plbackup`. */
fun backupFileName(date: LocalDate): String = "PocketLauncher-$date.plbackup"

/**
 * The settings a backup leaves out, and a restore leaves as they are on the phone (L2), by key. They describe that
 * phone or the app's own progress on it rather than the user's setup:
 * - whether the launcher asked to be the home app (it asks the phone's own system);
 * - the hints already shown (usage access, the notification service);
 * - the first-run flow's step, and whether it was finished;
 * - the panel's last tab, which is where the panel was left, not a choice.
 *
 * Every other setting is carried, those of features added later included, without this list knowing them: a new
 * setting that only makes sense on one phone (a hint shown, a cache) belongs here. The weather's forecast (a file) and
 * the usage log (a store of its own) aren't settings, so no backup holds them.
 */
val PHONE_ONLY_SETTINGS: Set<String> = setOf(
    Prefs.HomeRoleAsked.key,
    Prefs.UsageHintShown.key,
    Prefs.ServiceHintShown.key,
    Prefs.OnboardingDone.key,
    Prefs.OnboardingStep.key,
    Prefs.PanelLastTab.key,
)

/**
 * A backup of home (L2): the [layout] and the left panel's [panelCards] as stored, every setting but the
 * [PHONE_ONLY_SETTINGS] ([settings], as `SettingsStore.readAll` gives them), and what a restore on another phone needs
 * to make sense of them: the [profiles] the user serials belong to, each widget card's profile ([panelWidgetProfiles],
 * by card id: a card has no serial of its own), and the names of the apps ([appLabels], by package) and widgets
 * ([widgetLabels], by provider) it holds, to list those that phone hasn't got. [createdAt] and the app's version say
 * when and by what it was made.
 */
data class Backup(
    val createdAt: Long,
    val appVersionName: String,
    val appVersionCode: Int,
    val profiles: List<BackupProfile>,
    val layout: Layout,
    val panelCards: List<PanelCard>,
    val panelWidgetProfiles: Map<String, Long>,
    val settings: Map<String, Any>,
    val appLabels: Map<String, String>,
    val widgetLabels: Map<String, String>,
)

/** What reading a backup file gave (L2). */
sealed interface BackupRead {
    /** A backup this version can restore. */
    data class Read(val backup: Backup) : BackupRead

    /** Not a backup file at all: not JSON, or JSON of something else. */
    data object NotABackup : BackupRead

    /** A backup in a newer format ([formatVersion]) than this version reads: the app needs an update first. */
    data class TooNew(val formatVersion: Int) : BackupRead

    /** A backup that doesn't decode, or whose layout doesn't hold together: nothing of it may be restored. */
    data object Damaged : BackupRead
}

/**
 * A backup file's JSON shape (L2, format 1). [home] is a snapshot's shape (`data/LayoutSnapshots.kt`), so the file
 * holds exactly the rows the database held, every item's and card's extras included, except the widget ids, which are
 * left out: an id is the phone's own, meaningless anywhere else (or after a reinstall), so a widget is recorded by its
 * provider, span and settings alone. [settings] is `:core`'s typed [SettingsJson].
 */
@Serializable
internal data class BackupFile(
    val format: String,
    @SerialName("format_version") val formatVersion: Int,
    @SerialName("app_version_name") val appVersionName: String,
    @SerialName("app_version_code") val appVersionCode: Int,
    @SerialName("created_at") val createdAt: Long,
    val profiles: List<BackupProfile>,
    val home: SnapshotFile,
    @SerialName("panel_widget_profiles") val panelWidgetProfiles: Map<String, Long> = emptyMap(),
    val settings: JsonObject,
    @SerialName("app_labels") val appLabels: Map<String, String> = emptyMap(),
    @SerialName("widget_labels") val widgetLabels: Map<String, String> = emptyMap(),
)

/** Writes and reads backup files (L2). Pure: the file's bytes come from and go to the caller. */
object BackupCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** [backup] as a backup file's text, without any widget id. */
    fun encode(backup: Backup): String {
        val layout = backup.layout.copy(
            items = backup.layout.items.map { item ->
                if (item.kind == ItemKind.WIDGET) item.copy(target = item.target.copy(widgetId = null)) else item
            },
        )
        val file = BackupFile(
            format = BACKUP_FORMAT,
            formatVersion = BACKUP_FORMAT_VERSION,
            appVersionName = backup.appVersionName,
            appVersionCode = backup.appVersionCode,
            createdAt = backup.createdAt,
            profiles = backup.profiles,
            home = snapshotFileOf(layout, backup.panelCards.map { it.copy(widgetId = null) }, backup.createdAt),
            panelWidgetProfiles = backup.panelWidgetProfiles,
            settings = SettingsJson.encode(backup.settings),
            appLabels = backup.appLabels,
            widgetLabels = backup.widgetLabels,
        )
        return json.encodeToString(BackupFile.serializer(), file)
    }

    /**
     * Reads a backup file's [text]. Its `format` must say it is one, and its `format_version` must be one this version
     * reads (a newer one is [BackupRead.TooNew]); then everything must decode and the layout must hold together
     * (`:core`'s [isWellFormed]), or it is [BackupRead.Damaged].
     */
    fun decode(text: String): BackupRead {
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return BackupRead.NotABackup
        if ((root["format"] as? JsonPrimitive)?.contentOrNull != BACKUP_FORMAT) return BackupRead.NotABackup
        val version = (root["format_version"] as? JsonPrimitive)?.intOrNull ?: return BackupRead.Damaged
        if (version > BACKUP_FORMAT_VERSION) return BackupRead.TooNew(version)
        if (version < 1) return BackupRead.Damaged
        return try {
            val file = json.decodeFromJsonElement(BackupFile.serializer(), root)
            val home = file.home.toSnapshot()
            val cards = home.panelCards ?: return BackupRead.Damaged
            if (!isWellFormed(home.layout, cards)) return BackupRead.Damaged
            BackupRead.Read(
                Backup(
                    createdAt = file.createdAt,
                    appVersionName = file.appVersionName,
                    appVersionCode = file.appVersionCode,
                    profiles = file.profiles,
                    layout = home.layout,
                    panelCards = cards,
                    panelWidgetProfiles = file.panelWidgetProfiles,
                    settings = SettingsJson.decode(file.settings),
                    appLabels = file.appLabels,
                    widgetLabels = file.widgetLabels,
                ),
            )
        } catch (_: Exception) {
            BackupRead.Damaged
        }
    }
}

/**
 * What the restore's confirmation shows (L2): when the backup was made ([createdAt]) and by which version, what it
 * brings back ([pages], [apps], [widgets]), and what it leaves out: the apps and the widgets not installed here, by
 * name, and how many items were in a profile this phone doesn't have ([fromMissingProfile]).
 */
data class RestoreSummary(
    val createdAt: Long,
    val appVersionName: String,
    val pages: Int,
    val apps: Int,
    val widgets: Int,
    val appsLeftOut: List<String>,
    val widgetsLeftOut: List<String>,
    val fromMissingProfile: Int,
)

/**
 * [plan]'s summary for [backup]: apps and shortcuts left out are named by their app's label in the backup (else their
 * package), widgets by their own label (else their app's, else their package), each name once, in alphabetical order.
 */
fun summaryOf(backup: Backup, plan: RestorePlan): RestoreSummary {
    val order = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
    fun appName(packageName: String) = backup.appLabels[packageName] ?: packageName
    fun names(reason: LeftOutReason, name: (String) -> String): List<String> =
        plan.leftOut.filter { it.reason == reason && it.name.isNotEmpty() }.map { name(it.name) }.distinct().sortedWith(order)
    return RestoreSummary(
        createdAt = backup.createdAt,
        appVersionName = backup.appVersionName,
        pages = plan.pages,
        apps = plan.apps,
        widgets = plan.widgets,
        appsLeftOut = names(LeftOutReason.NOT_INSTALLED, ::appName),
        widgetsLeftOut = names(LeftOutReason.WIDGET_UNAVAILABLE) { provider ->
            backup.widgetLabels[provider] ?: appName(provider.substringBefore('/'))
        },
        fromMissingProfile = plan.leftOut.count { it.reason == LeftOutReason.NO_PROFILE },
    )
}
