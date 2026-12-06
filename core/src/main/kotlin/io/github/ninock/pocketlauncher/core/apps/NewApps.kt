package io.github.ninock.pocketlauncher.core.apps

import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.PackageUser
import io.github.ninock.pocketlauncher.core.layout.placeOnPage

/*
 * New apps (L9): which installed apps are new, where one goes on home, and when the drawer's "new" mark shows and
 * goes. Pure rules; the clock is always passed in. Everything is decided per package and profile ([PackageUser]):
 * one app with several launcher activities is one install, and the same package in the work profile is another.
 */

/**
 * One launchable app as the new-apps rules see it. [firstInstallMillis] is when its package was first installed, or
 * null when the system can't say for this profile (only the launcher's own profile reports it reliably); [archived]
 * apps are installed in name only.
 */
data class InstalledApp(val key: AppKey, val firstInstallMillis: Long?, val archived: Boolean = false) {
    val pkg: PackageUser get() = PackageUser(key.packageName, key.userSerial)
}

/**
 * What the launcher has seen of the installed packages, persisted between runs: [seen] (every package it has listed),
 * when it last compared ([scannedAtMillis]), and [fresh], the packages that arrived since and have not been opened,
 * each with its arrival time (the "new" mark). A package leaves [seen] only when it is confirmed uninstalled
 * ([forgetting]), never because a scan didn't list it: a disabled app, a paused work profile or an archived app that
 * comes back is an old app, not a new one.
 */
data class KnownPackages(
    val seen: Set<PackageUser>,
    val scannedAtMillis: Long,
    val fresh: Map<PackageUser, Long> = emptyMap(),
) {
    /** These without [removed]: an uninstalled package that is installed again later is new. */
    fun forgetting(removed: PackageUser): KnownPackages = copy(seen = seen - removed, fresh = fresh - removed)

    /** These with [pkg] opened: its "new" mark is cleared, from any of its activities. */
    fun opened(pkg: PackageUser): KnownPackages = if (pkg in fresh) copy(fresh = fresh - pkg) else this
}

/** The result of comparing a scan with what was known: [known] to store, and the packages that were installed since. */
data class NewAppsScan(val known: KnownPackages, val arrivals: List<InstalledApp>)

/**
 * Installs that happened in the minute or two before the last comparison still count as new when it didn't list them
 * yet (the system announces an install a moment after its install time); older unseen packages are not new.
 */
const val INSTALL_SLACK_MILLIS = 2 * 60 * 1000L

/** How long an app counts as new in the drawer, from its arrival. */
const val NEW_MARK_DAYS = 3
private const val NEW_MARK_MILLIS = NEW_MARK_DAYS * 24 * 60 * 60 * 1000L

/**
 * Compares the apps [current] lists with [previous] and works out which packages are new. A package is new when it
 * was not seen before and, where its first install time is known, that time is after the last comparison (less
 * [INSTALL_SLACK_MILLIS]): so an install made while the launcher was not running counts, and an old app that was
 * merely not seen (a lost store) does not. An unseen package whose time is unknown (the work profile's) is new, since
 * its profile was already known. With no [previous] (the first run, or the first start with this feature) and for a
 * profile with nothing seen yet (a work profile that was just set up), everything listed is taken as known and nothing
 * is new. One arrival per package (its first listed activity); an archived app never arrives.
 *
 * The arrivals join [KnownPackages.fresh] at their install time (else [nowMillis]); marks past [NEW_MARK_DAYS] drop.
 */
fun scanForNewApps(previous: KnownPackages?, current: List<InstalledApp>, nowMillis: Long): NewAppsScan {
    val packages = current.mapTo(LinkedHashSet()) { it.pkg }
    if (previous == null) return NewAppsScan(KnownPackages(packages, nowMillis), emptyList())
    val knownProfiles = previous.seen.mapTo(HashSet()) { it.userSerial }
    val since = previous.scannedAtMillis - INSTALL_SLACK_MILLIS
    val arrivals = current
        .filter { app ->
            app.pkg !in previous.seen && !app.archived && app.key.userSerial in knownProfiles &&
                (app.firstInstallMillis?.let { it > since } ?: true)
        }
        .distinctBy { it.pkg }
    val fresh = (previous.fresh + arrivals.associate { it.pkg to (it.firstInstallMillis ?: nowMillis) })
        .filterValues { nowMillis - it <= NEW_MARK_MILLIS }
    return NewAppsScan(KnownPackages(previous.seen + packages, nowMillis, fresh), arrivals)
}

/** The packages the drawer marks "new" at [nowMillis]: [KnownPackages.fresh] still inside the mark's [NEW_MARK_DAYS] days. */
fun newMarked(fresh: Map<PackageUser, Long>, nowMillis: Long): Set<PackageUser> =
    fresh.filterValues { nowMillis - it in 0..NEW_MARK_MILLIS }.keys

/**
 * Of the [arrivals], the apps to put on home: not hidden ([hidden]: flattened keys), and not already on home
 * somewhere ([layout]: a page, the dock or a folder).
 */
fun appsToAddToHome(arrivals: List<InstalledApp>, hidden: Set<String>, layout: Layout): List<AppKey> {
    val placed = layout.items.mapNotNullTo(HashSet()) { if (it.kind == ItemKind.APP) it.target.appKey else null }
    return arrivals.filter { it.key.flatten() !in hidden && it.key !in placed }.map { it.key }
}

/**
 * [layout] with an icon for each of [keys] added, in order: on page [defaultPage] when it has a free cell, else the
 * next page that has one, else a new page at the end ([newId] makes item and page ids). Null when there is nothing to
 * add, or home has no items at all (the first-run layout is still to come).
 */
fun addNewApps(layout: Layout, keys: List<AppKey>, defaultPage: Int, grid: Grid, newId: () -> String): Layout? {
    if (keys.isEmpty() || layout.items.isEmpty()) return null
    var out = layout
    val page = defaultPage.coerceIn(0, (layout.pages.size - 1).coerceAtLeast(0))
    for (key in keys) {
        val item = LayoutItem(newId(), ItemKind.APP, Container.Page(""), target = ItemTarget.app(key))
        out = placeOnPage(out, item, page, grid, newId) ?: continue
    }
    return out.takeIf { it != layout }
}
