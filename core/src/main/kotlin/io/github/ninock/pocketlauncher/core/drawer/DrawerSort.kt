package io.github.ninock.pocketlauncher.core.drawer

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey

/**
 * How the drawer orders its apps (L11, Settings › Drawer › Sort): A to Z (the default, as before), the most used first,
 * or the newest install first. Only A to Z has sections: the letter bar and its fast scroller go with it, and in the
 * other two the grid takes the whole width, since a letter means nothing in a list ordered by use or by date.
 */
enum class DrawerSort {
    /** By name, in the phone's language. */
    ALPHABETICAL,

    /** The apps opened most often lately first: launches from the launcher, and the system's usage with usage access. */
    MOST_USED,

    /** The newest install first, by the system's first install time (an update doesn't move an app). */
    RECENTLY_INSTALLED,
    ;

    /** Whether lists in this order have sections, and so the letter bar and its fast scroller. */
    val hasSections: Boolean get() = this == ALPHABETICAL
}

/**
 * What the sorts other than A to Z go by, app by app: how often it was opened lately ([launches]), and when it was
 * first installed ([installedAt], epoch milliseconds). An app the sort's map doesn't know counts as never opened, or as
 * the oldest install.
 */
data class AppRanks(val launches: Map<AppKey, Int> = emptyMap(), val installedAt: Map<AppKey, Long> = emptyMap()) {
    /** [key]'s rank in [sort], the highest first; 0 for every app in A to Z. */
    fun of(key: AppKey, sort: DrawerSort): Long = when (sort) {
        DrawerSort.ALPHABETICAL -> 0L
        DrawerSort.MOST_USED -> launches[key]?.toLong() ?: 0L
        DrawerSort.RECENTLY_INSTALLED -> installedAt[key] ?: 0L
    }
}

/**
 * [apps], given in A to Z order, in [sort]'s order: the highest rank first, and apps of the same rank (all those never
 * opened, say) still A to Z among themselves.
 */
fun sortedApps(apps: List<AppEntry>, sort: DrawerSort, ranks: AppRanks): List<AppEntry> =
    if (sort == DrawerSort.ALPHABETICAL) apps else apps.sortedByDescending { ranks.of(it.key, sort) }
