package io.github.ninock.pocketlauncher.core.importing

/**
 * Launcher3's `favorites` table, as Nova Launcher and Lawnchair both keep their home layout: one row per placed thing,
 * with its container (the desktop, the hotseat, or a folder's `_id`), its place and what it opens. These are the
 * values the importer reads; their meanings come from AOSP Launcher3's `LauncherSettings.Favorites`.
 */
object Favorites {
    const val TABLE = "favorites"

    /** Older Launcher3 databases order their pages here: `_id` (the screen) and `screenRank`. */
    const val SCREENS_TABLE = "workspaceScreens"
    const val SCREEN_ID = "_id"
    const val SCREEN_RANK = "screenRank"

    const val CONTAINER_DESKTOP = -100L
    const val CONTAINER_HOTSEAT = -101L

    const val TYPE_NON_ACTIONABLE = -1
    const val TYPE_APPLICATION = 0

    /** An old-style shortcut: an intent of its own, which may or may not open an app. */
    const val TYPE_SHORTCUT = 1
    const val TYPE_FOLDER = 2
    const val TYPE_APPWIDGET = 4

    /** A widget the launcher draws itself (its own search bar, say). */
    const val TYPE_CUSTOM_APPWIDGET = 5
    const val TYPE_DEEP_SHORTCUT = 6

    /** The columns the importer reads, when the table has them; any other column is left alone. */
    val COLUMNS: List<String> = listOf(
        "_id", "container", "itemType", "screen", "cellX", "cellY", "rank", "profileId", "intent", "title", "appWidgetProvider",
    )

    /** Of [COLUMNS], those holding text, read only when no longer than [MAX_TEXT]. */
    val TEXT_COLUMNS: Set<String> = setOf("intent", "title", "appWidgetProvider")

    /** Without these a row means nothing, and a table without them isn't a layout. */
    val REQUIRED_COLUMNS: List<String> = listOf("_id", "container", "itemType")

    /** The longest text value read: an intent (titles are cut much shorter, to [MAX_TITLE]). */
    const val MAX_TEXT = LauncherIntent.MAX_LENGTH

    /** The longest title kept. */
    const val MAX_TITLE = 120
}

/**
 * One row of a backup's `favorites` table, with the columns the importer uses. A column the backup lacks reads as
 * null. Positions are numbers that may have fractions: Nova's subgrid positioning places items between cells.
 */
data class FavoriteRow(
    val id: Long,
    val container: Long,
    val itemType: Int,
    val screen: Long? = null,
    val cellX: Double? = null,
    val cellY: Double? = null,
    val rank: Long? = null,
    val profileId: Long? = null,
    val intent: String? = null,
    val title: String? = null,
    val widgetProvider: String? = null,
) {
    companion object {
        /**
         * A row from its column [values] as SQLite gives them (a Long, Double or String, or null), keyed by column name
         * in any case. Numbers stored as text are read as numbers; text stored as numbers as text. Null when the row
         * has no usable `_id`, `container` or `itemType`. Titles are trimmed and cut to [Favorites.MAX_TITLE].
         */
        fun of(values: Map<String, Any?>): FavoriteRow? {
            val byName = values.mapKeys { it.key.lowercase() }
            fun long(name: String): Long? = when (val v = byName[name.lowercase()]) {
                is Long -> v
                is Int -> v.toLong()
                is Double -> v.takeIf { it.isFinite() }?.toLong()
                is String -> v.trim().toLongOrNull()
                else -> null
            }
            fun double(name: String): Double? = when (val v = byName[name.lowercase()]) {
                is Long -> v.toDouble()
                is Int -> v.toDouble()
                is Double -> v.takeIf { it.isFinite() }
                is String -> v.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                else -> null
            }
            fun text(name: String): String? = when (val v = byName[name.lowercase()]) {
                is String -> v.takeIf { it.length <= Favorites.MAX_TEXT }
                is Long, is Int, is Double -> v.toString()
                else -> null
            }
            val type = long("itemType")?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt() ?: return null
            return FavoriteRow(
                id = long("_id") ?: return null,
                container = long("container") ?: return null,
                itemType = type,
                screen = long("screen"),
                cellX = double("cellX"),
                cellY = double("cellY"),
                rank = long("rank"),
                profileId = long("profileId"),
                intent = text("intent"),
                title = text("title")?.trim()?.take(Favorites.MAX_TITLE)?.takeIf { it.isNotEmpty() },
                widgetProvider = text("appWidgetProvider"),
            )
        }
    }
}

/**
 * Everything the importer took from a backup: which launcher made it, what it says about its grid, the rows of its
 * layout database, and the order of its pages where the database keeps one apart ([screenRanks]: screen id to rank;
 * empty when pages are simply in screen order, as in current Launcher3 databases and Nova's).
 */
data class LauncherBackup(
    val source: SourceLauncher,
    val metadata: BackupMetadata,
    val rows: List<FavoriteRow>,
    val screenRanks: Map<Long, Int> = emptyMap(),
)
