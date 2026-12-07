package io.github.ninock.pocketlauncher.core.importing

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.fit
import io.github.ninock.pocketlauncher.core.layout.normalizeFolders
import io.github.ninock.pocketlauncher.core.layout.removeEmptyPages
import kotlin.math.floor

/**
 * What a backup's items can become on this phone, asked of the system by the app (L3):
 * - [apps]: the launchable activities of the profiles home shows (personal and work), in the catalog's order;
 * - [personalSerial] and [profiles]: the personal profile's serial and every shown profile's; an item from any other
 *   profile (one the backup's phone had, or private space) is looked for in the personal profile;
 * - [shortcutLabel]: a deep shortcut's label when it still exists and the launcher may pin it (null otherwise);
 * - [widgetLabel]: how to name a widget provider (a flattened component) in a profile when it can be added from the
 *   widget picker (null otherwise).
 */
class ImportTargets(
    val apps: List<AppKey>,
    val personalSerial: Long,
    val profiles: Set<Long>,
    val shortcutLabel: (packageName: String, shortcutId: String, userSerial: Long) -> String? = { _, _, _ -> null },
    val widgetLabel: (provider: String, userSerial: Long) -> String? = { _, _ -> null },
)

/**
 * A backup's home as it will be imported, and what the preview says about it.
 * - [layout] is ready to store: fitted to this home's grid and dock, with at least one page.
 * - [notInstalled] names the apps (and the apps of shortcuts) not installed here; [leftOut] what can't be brought over
 *   for another reason (a shortcut that isn't an app's, a deep shortcut that's gone, a widget that can't be added);
 *   [widgets] the widgets to add again, which are never imported (their ids belong to the old launcher). Each list is
 *   in the backup's order, without repeats.
 */
data class ImportPlan(
    val source: SourceLauncher,
    val metadata: BackupMetadata,
    val layout: Layout,
    val notInstalled: List<String>,
    val leftOut: List<String>,
    val widgets: List<String>,
) {
    val pages: Int get() = layout.pages.size

    /** Apps and shortcuts placed, those inside folders included. */
    val apps: Int get() = layout.items.count { it.isIcon }

    val folders: Int get() = layout.items.count { it.kind == ItemKind.FOLDER }

    /** False when nothing in the backup could be placed: there is nothing to import. */
    val hasItems: Boolean get() = layout.items.isNotEmpty()
}

/**
 * Maps [backup]'s layout onto this phone (L3):
 * - pages in the backup's screen order (its `workspaceScreens` ranks when it has them), only those holding something
 *   that comes over; the hotseat to the dock, in its slots; folders with their members in rank order and their names;
 * - apps matched to the launchable activities in [targets]: the intent's component, else the package's first launcher
 *   activity, in the item's profile;
 * - old-style shortcuts kept only as the app they open; deep shortcuts kept while [ImportTargets.shortcutLabel] knows
 *   them (pinned again for this launcher when the layout is stored); widgets only listed;
 * - positions taken as they are (a subgrid half cell rounds down), then the whole layout fitted to [geometry] with
 *   [fit]: what pokes out of a smaller grid or lands on a taken cell moves to the nearest free cell, and what finds no
 *   room flows onto new pages at the end. Folders left with one member turn into it; empty ones go.
 *
 * [newId] makes the ids of new pages and items.
 */
fun planImport(backup: LauncherBackup, targets: ImportTargets, geometry: HomeGeometry, newId: () -> String): ImportPlan {
    val planner = ImportPlanner(backup, targets, newId)
    val built = planner.build()
    // Empty pages go before fitting and again after: with nothing on the backup's desktop, the one page it gets stays
    // empty when what the dock has no room for lands on a page of its own.
    val layout = removeEmptyPages(fit(removeEmptyPages(normalizeFolders(built)), geometry).layout)
    return ImportPlan(
        source = backup.source,
        metadata = backup.metadata,
        layout = layout,
        notInstalled = planner.notInstalled.toList(),
        leftOut = planner.leftOut.toList(),
        widgets = planner.widgets.toList(),
    )
}

/** One planning pass over a backup's rows; [build] makes the layout and fills the preview's lists. */
private class ImportPlanner(private val backup: LauncherBackup, private val targets: ImportTargets, private val newId: () -> String) {
    val notInstalled = LinkedHashSet<String>()
    val leftOut = LinkedHashSet<String>()
    val widgets = LinkedHashSet<String>()

    private val installed = targets.apps.toHashSet()
    private val launchActivity = HashMap<Pair<String, Long>, AppKey>().apply {
        for (key in targets.apps) putIfAbsent(key.packageName to key.userSerial, key)
    }

    /** The layout item id of each folder placed on a page or in the dock, by the folder row's `_id`. */
    private val folderIds = LinkedHashMap<Long, String>()

    fun build(): Layout {
        // `_id` is the table's key; a file that repeats one is read as its first row.
        val rows = backup.rows.distinctBy { it.id }
        val desktop = rows.filter { it.container == Favorites.CONTAINER_DESKTOP }
        val hotseat = rows.filter { it.container == Favorites.CONTAINER_HOTSEAT }
        for (row in desktop + hotseat) {
            if (row.itemType == Favorites.TYPE_FOLDER) folderIds.putIfAbsent(row.id, newId())
        }

        val screens = desktop.map { it.screen ?: 0L }.distinct()
            .sortedWith(compareBy<Long>({ backup.screenRanks[it] ?: Int.MAX_VALUE }, { it }))
        val pageIds = screens.associateWith { newId() }
        val pages = pageIds.values.ifEmpty { listOf(newId()) }.mapIndexed { i, id -> Page(id, i) }

        val items = ArrayList<LayoutItem>()
        for (row in desktop.sortedWith(READING)) {
            val page = Container.Page(pageIds.getValue(row.screen ?: 0L))
            item(row, page, Cell(cell(row.cellX), cell(row.cellY)))?.let { items += it }
        }
        // Earlier dock pages first (Nova can have several), so their apps keep their slots when they meet.
        for (row in hotseat.sortedWith(compareBy({ dockPage(it) }, { dockSlot(it) }, { it.id }))) {
            item(row, Container.Dock, Cell(dockSlot(row), 0))?.let { items += it }
        }
        for ((rowId, folderId) in folderIds) {
            val members = rows.filter { it.container == rowId }.sortedWith(FOLDER_ORDER)
            var rank = 0
            for (member in members) {
                item(member, Container.Folder(folderId), Cell.ORIGIN, rank)?.let {
                    items += it
                    rank++
                }
            }
        }
        // Rows in any other container (Nova's drawer groups, Launcher3's predictions) aren't part of home.
        return Layout(pages, items)
    }

    /**
     * The item [row] becomes in [container], or null when it doesn't come over (then it is listed as not installed,
     * left out or a widget to add again, as fits).
     */
    private fun item(row: FavoriteRow, container: Container, cell: Cell, rank: Int = 0): LayoutItem? {
        val inFolder = container is Container.Folder
        return when (row.itemType) {
            Favorites.TYPE_APPLICATION -> app(row, requireApp = false)?.let { appItem(it, container, cell, rank) }
            Favorites.TYPE_SHORTCUT -> app(row, requireApp = true)?.let { appItem(it, container, cell, rank) }
            Favorites.TYPE_DEEP_SHORTCUT -> deepShortcut(row, container, cell, rank)
            Favorites.TYPE_FOLDER -> if (inFolder) {
                leaveOut(row, null)
                null
            } else {
                LayoutItem(folderIds.getValue(row.id), ItemKind.FOLDER, container, cell, label = row.title)
            }
            Favorites.TYPE_APPWIDGET, Favorites.TYPE_CUSTOM_APPWIDGET -> {
                widget(row)
                null
            }
            Favorites.TYPE_NON_ACTIONABLE -> null
            else -> {
                leaveOut(row, null)
                null
            }
        }
    }

    private fun appItem(key: AppKey, container: Container, cell: Cell, rank: Int) =
        LayoutItem(newId(), ItemKind.APP, container, cell, rank = rank, target = ItemTarget.app(key))

    /**
     * The installed activity [row]'s intent opens, in its profile. An old-style shortcut ([requireApp]) counts only
     * when its intent opens an app the way a launcher icon does; one that opens anything else is left out.
     */
    private fun app(row: FavoriteRow, requireApp: Boolean): AppKey? {
        val intent = row.intent?.let(LauncherIntent::parse)
        val pkg = intent?.targetPackage
        if (intent == null || pkg == null || (requireApp && !intent.opensApp)) {
            leaveOut(row, pkg)
            return null
        }
        val serial = profileOf(row)
        val exact = intent.component?.let { AppKey(it.packageName, it.className, serial) }?.takeIf { it in installed }
        val key = exact ?: launchActivity[pkg to serial]
        if (key == null) notInstalled += nameOf(row, pkg)
        return key
    }

    private fun deepShortcut(row: FavoriteRow, container: Container, cell: Cell, rank: Int): LayoutItem? {
        val intent = row.intent?.let(LauncherIntent::parse)
        val pkg = intent?.targetPackage
        val id = intent?.shortcutId
        if (pkg == null || id == null) {
            leaveOut(row, pkg)
            return null
        }
        val serial = profileOf(row)
        if ((pkg to serial) !in launchActivity) {
            notInstalled += nameOf(row, pkg)
            return null
        }
        val label = targets.shortcutLabel(pkg, id, serial)
        if (label == null) {
            leaveOut(row, pkg)
            return null
        }
        return LayoutItem(
            newId(),
            ItemKind.SHORTCUT,
            container,
            cell,
            rank = rank,
            target = ItemTarget.shortcut(pkg, id, serial),
            label = label.ifBlank { row.title.orEmpty() }.ifBlank { null },
        )
    }

    private fun widget(row: FavoriteRow) {
        val provider = row.widgetProvider?.let(ComponentRef::parse)
        val label = provider?.let { targets.widgetLabel(it.flatten(), profileOf(row)) }
        if (label != null) widgets += label else leaveOut(row, provider?.packageName)
    }

    private fun leaveOut(row: FavoriteRow, pkg: String?) {
        (row.title ?: pkg)?.let { leftOut += it }
    }

    private fun nameOf(row: FavoriteRow, pkg: String): String = row.title ?: pkg

    /** The profile to look for [row]'s app in: its own when home shows it, else the personal one. */
    private fun profileOf(row: FavoriteRow): Long = row.profileId?.takeIf { it in targets.profiles } ?: targets.personalSerial

    /** The dock page of a hotseat row: Nova keeps its dock pages in `screen`; Launcher3 has one dock. */
    private fun dockPage(row: FavoriteRow): Long = if (backup.source == SourceLauncher.NOVA) row.screen ?: 0L else 0L

    /**
     * The dock slot of a hotseat row: Nova keeps it in `cellX`; Launcher3 (Lawnchair) keeps the item's place in the
     * hotseat in `screen`, which is `cellX` too in a horizontal hotseat.
     */
    private fun dockSlot(row: FavoriteRow): Int = when (backup.source) {
        SourceLauncher.NOVA -> cell(row.cellX)
        SourceLauncher.LAWNCHAIR -> row.screen?.coerceIn(0L, MAX_CELL.toLong())?.toInt() ?: cell(row.cellX)
    }

    private companion object {
        /** The largest cell index kept; anything further is far outside any grid and is fitted like any other. */
        const val MAX_CELL = 99

        /** A stored position as a cell: a half cell (Nova's subgrid) rounds down. */
        fun cell(value: Double?): Int = value?.let { floor(it).coerceIn(0.0, MAX_CELL.toDouble()).toInt() } ?: 0

        val READING: Comparator<FavoriteRow> = compareBy({ it.screen ?: 0L }, { it.cellY ?: 0.0 }, { it.cellX ?: 0.0 }, { it.id })

        /** Folder members: by rank, then (for launchers that place them in a grid instead) by place. */
        val FOLDER_ORDER: Comparator<FavoriteRow> =
            compareBy({ it.rank ?: 0L }, { it.screen ?: 0L }, { it.cellY ?: 0.0 }, { it.cellX ?: 0.0 }, { it.id })
    }
}
