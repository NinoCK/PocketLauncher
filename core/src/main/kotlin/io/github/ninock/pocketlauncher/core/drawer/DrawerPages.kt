package io.github.ninock.pocketlauncher.core.drawer

import io.github.ninock.pocketlauncher.core.apps.AppEntry

/** The start of a drawer folder's [DrawerItem.key]; no app key can start this way (a package name has no colon). */
const val DRAWER_FOLDER_KEY_PREFIX = "folder:"

/** One tile of a drawer grid (L11): an app, or, in All, a drawer folder. [key] is unique within its grid. */
sealed interface DrawerItem {
    val key: String

    /** The name it shows, and is sorted and sectioned by in A to Z. */
    val label: String

    data class App(val entry: AppEntry) : DrawerItem {
        override val key: String = entry.key.flatten()
        override val label: String get() = entry.label
    }

    /** Drawer folder [id], showing [name] ("Folder" when it has none), with its [apps] in the drawer's order (never none). */
    data class Folder(val id: String, val name: String, val apps: List<AppEntry>) : DrawerItem {
        override val key: String = DRAWER_FOLDER_KEY_PREFIX + id
        override val label: String get() = name
    }
}

/** A grid's tiles in order, and its sections, for the letter bar: none in a sort other than A to Z. */
data class DrawerPage(val items: List<DrawerItem>, val sections: List<Section>)

/** A custom tab as the drawer shows it: its name, and its apps that are installed and not hidden. */
data class TabPage(val id: String, val name: String, val page: DrawerPage)

/**
 * Everything the drawer's grids show (L11), in [sort]: All, with its folders; Work, null without a work profile; and the
 * custom tabs, in their order.
 */
data class DrawerPages(val all: DrawerPage, val work: DrawerPage?, val tabs: List<TabPage>, val sort: DrawerSort)

/**
 * The drawer's grids from [model] (installed apps, hidden ones already left out, label overrides applied, A to Z by
 * [labelOrder]) and the user's [groups], in [sort] by [ranks]:
 * - **All** has the personal apps that aren't in a folder, and the folders that still have an app to show (their apps
 *   are the personal ones of [model], so a hidden or uninstalled app is never in one; [unnamedFolder] names those with
 *   no name). In A to Z a folder takes its place by name, before an app of the same name; in the other sorts it sits
 *   where its highest-ranked app would. A folder's apps follow the sort too.
 * - **Work** is [model]'s work apps, in the sort.
 * - **A custom tab** has its chosen apps, personal and work together, that [model] lists, in the sort.
 * Only A to Z has sections; ties in the other sorts stay A to Z.
 */
fun drawerPages(
    model: DrawerModel,
    groups: DrawerGroups,
    sort: DrawerSort,
    ranks: AppRanks,
    labelOrder: Comparator<in String>,
    unnamedFolder: String,
): DrawerPages {
    val folders = groups.folders.mapNotNull { folder ->
        val members = folder.apps.toHashSet()
        // model.all's order is A to Z, so the folder's apps go by the drawer's sort as well.
        val apps = model.all.filter { it.key in members }
        if (apps.isEmpty()) null else DrawerItem.Folder(folder.id, folder.name.ifBlank { unnamedFolder }, sortedApps(apps, sort, ranks))
    }
    val grouped = folders.flatMapTo(HashSet()) { folder -> folder.apps.map { it.key } }
    val loose = model.all.filter { it.key !in grouped }.map { DrawerItem.App(it) }
    val byName = (folders + loose).sortedWith(
        compareBy<DrawerItem, String>(labelOrder) { it.label }.thenBy { if (it is DrawerItem.Folder) 0 else 1 },
    )
    val all = if (sort == DrawerSort.ALPHABETICAL) byName else byName.sortedByDescending { it.rank(sort, ranks) }

    val everyone = (model.all + model.work.orEmpty()).associateBy { it.key }
    val order = appOrder(labelOrder)
    val tabs = groups.tabs.map { tab ->
        val apps = tab.apps.mapNotNull { everyone[it] }.distinct().sortedWith(order)
        TabPage(tab.id, tab.name, page(sortedApps(apps, sort, ranks).map { DrawerItem.App(it) }, sort))
    }
    return DrawerPages(
        all = page(all, sort),
        work = model.work?.let { apps -> page(sortedApps(apps, sort, ranks).map { DrawerItem.App(it) }, sort) },
        tabs = tabs,
        sort = sort,
    )
}

private fun DrawerItem.rank(sort: DrawerSort, ranks: AppRanks): Long = when (this) {
    is DrawerItem.App -> ranks.of(entry.key, sort)
    is DrawerItem.Folder -> apps.maxOf { ranks.of(it.key, sort) }
}

private fun page(items: List<DrawerItem>, sort: DrawerSort): DrawerPage =
    DrawerPage(items, if (sort.hasSections) sectionsOf(items.map { it.label }) else emptyList())
