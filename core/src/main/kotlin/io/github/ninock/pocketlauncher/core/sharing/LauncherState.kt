package io.github.ninock.pocketlauncher.core.sharing

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.hiddenKeys

/**
 * The launcher's names for the launcher-state contract (`docs/contracts/pocketsearch-launcher-state.md`): what the
 * launcher shares with PocketSearch so its app results match the drawer. PocketSearch keeps its own copy of these names;
 * there is no shared library.
 */
object LauncherStateContract {
    /** The contract version this launcher speaks (`info`'s `contract_version`). */
    const val VERSION = 1

    /** The only app the provider answers: PocketSearch (one package for its debug and release builds). */
    const val READER_PACKAGE = "com.bestassistant.app"

    /** The packages the provider answers, each also checked for its signing certificate ([READER_CERT_SHA256]). */
    val READER_PACKAGES: List<String> = listOf(READER_PACKAGE)

    /**
     * The SHA-256 digest of PocketSearch's release signing certificate (hex, lower case). A caller signed with it, or
     * with the launcher's own key (debug builds of both), is answered; any other app with PocketSearch's package name is
     * refused.
     */
    const val READER_CERT_SHA256 = "e4b7c03a1e5b6ed52c57c7453a86c18df35857c1aad4939b22b701f74873cb8e"

    /** The provider's authority in the launcher build [packageName]: the package name plus `.launcherstate`. */
    fun authority(packageName: String): String = "$packageName.launcherstate"

    /** Rows of [HIDDEN_COLUMNS]: the apps hidden from the drawer. */
    const val PATH_HIDDEN = "hidden"

    /** Rows of [LABEL_COLUMNS]: the apps renamed in the launcher, hidden ones left out. */
    const val PATH_LABELS = "labels"

    /** Rows of [SHORTCUT_COLUMNS]: the shortcuts of the apps the drawer shows. */
    const val PATH_SHORTCUTS = "shortcuts"

    /** Answers [KEY_CONTRACT_VERSION] and [KEY_SHARING]. */
    const val METHOD_INFO = "info"

    /**
     * Answers [KEY_INTENT], a PendingIntent that opens the shortcut whose id is in `arg`, of the app [KEY_PACKAGE] in
     * the profile [KEY_USER_SERIAL] (both in the extras), through the launcher; no [KEY_INTENT] when the launcher won't
     * open it.
     */
    const val METHOD_SHORTCUT_INTENT = "shortcut_intent"

    const val KEY_CONTRACT_VERSION = "contract_version"

    /** False when sharing is off (the setting, or the launcher isn't the home app): every path then has no rows. */
    const val KEY_SHARING = "sharing"
    const val KEY_PACKAGE = "package"
    const val KEY_USER_SERIAL = "user_serial"
    const val KEY_INTENT = "intent"

    const val COLUMN_PACKAGE = "package"
    const val COLUMN_ACTIVITY = "activity"
    const val COLUMN_USER_SERIAL = "user_serial"
    const val COLUMN_LABEL = "label"
    const val COLUMN_ID = "id"
    const val COLUMN_SHORT_LABEL = "short_label"
    const val COLUMN_LONG_LABEL = "long_label"
    const val COLUMN_ENABLED = "enabled"

    val HIDDEN_COLUMNS: List<String> = listOf(COLUMN_PACKAGE, COLUMN_ACTIVITY, COLUMN_USER_SERIAL)
    val LABEL_COLUMNS: List<String> = listOf(COLUMN_PACKAGE, COLUMN_ACTIVITY, COLUMN_USER_SERIAL, COLUMN_LABEL)
    val SHORTCUT_COLUMNS: List<String> =
        listOf(COLUMN_PACKAGE, COLUMN_ID, COLUMN_USER_SERIAL, COLUMN_ACTIVITY, COLUMN_SHORT_LABEL, COLUMN_LONG_LABEL, COLUMN_ENABLED)

    /** How long app shortcut changes settle before PocketSearch is told: apps often update them several at a time. */
    const val SHORTCUTS_SETTLE_MS = 1_000L
}

/** Where a shared shortcut comes from, in the order they are listed: the app's manifest, then its own, then home's. */
enum class ShortcutSource { MANIFEST, DYNAMIC, PINNED }

/**
 * One app shortcut as the launcher shares it: the shortcut [id] of the app [packageName] in profile [userSerial], the
 * activity it belongs to ([activityName], null when the app didn't say), its labels, and whether it can be opened.
 */
data class SharedShortcut(
    val packageName: String,
    val id: String,
    val userSerial: Long,
    val activityName: String?,
    val shortLabel: String,
    val longLabel: String?,
    val enabled: Boolean,
    val source: ShortcutSource,
    val rank: Int,
)

/**
 * Whether [shortcut] belongs to an app the drawer shows, given the [hidden] apps (flattened keys). A shortcut without
 * an activity counts as hidden when any of its app's activities in that profile is.
 */
fun isShared(shortcut: SharedShortcut, hidden: Set<String>): Boolean {
    if (hidden.isEmpty()) return true
    val activity = shortcut.activityName
    return if (activity != null) {
        AppKey(shortcut.packageName, activity, shortcut.userSerial).flatten() !in hidden
    } else {
        hiddenKeys(hidden).none { it.packageName == shortcut.packageName && it.userSerial == shortcut.userSerial }
    }
}

/**
 * The shortcuts the launcher shares from [shortcuts]: those of apps not [hidden], each once, listed by profile and
 * package, then manifest shortcuts, the app's own and those pinned on home, each in the app's rank order.
 */
fun sharedShortcuts(shortcuts: List<SharedShortcut>, hidden: Set<String>): List<SharedShortcut> =
    shortcuts
        .filter { isShared(it, hidden) }
        .sortedWith(compareBy({ it.userSerial }, { it.packageName }, { it.source }, { it.rank }))
        .distinctBy { Triple(it.userSerial, it.packageName, it.id) }

/** The renamed apps the launcher shares: [labels]' valid keys with a non-blank label (trimmed), hidden apps left out. */
fun sharedLabels(labels: Map<String, String>, hidden: Set<String>): Map<AppKey, String> =
    labels.entries.mapNotNull { (flat, label) ->
        val key = AppKey.parse(flat) ?: return@mapNotNull null
        val clean = label.trim()
        if (clean.isEmpty() || flat in hidden) null else key to clean
    }.toMap()
