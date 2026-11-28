package io.github.ninock.pocketlauncher.core.shortcuts

import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout

/*
 * Pinned shortcuts (spec §6.4). A shortcut placed on home is pinned for the launcher; `LauncherApps.pinShortcuts`
 * REPLACES the launcher's pinned list for a package, so every change is merged into the list the system already holds:
 * never pinned with the new id alone, never unpinned while another placed item still shows the shortcut.
 */

/** The shortcut ids of one app (package [packageName] in profile [userSerial]) to pin and to unpin. */
data class PinChange(val packageName: String, val userSerial: Long, val added: Set<String>, val removed: Set<String>)

/**
 * What an edit from [before] to [after] changes in the pinned shortcuts: per app, the shortcut ids that now appear on
 * home (folders included) and did not before, and those no placed item shows any more. Apps with no change are left
 * out.
 */
fun pinChanges(before: Layout, after: Layout): List<PinChange> {
    val was = placedShortcuts(before)
    val now = placedShortcuts(after)
    return (was.keys + now.keys).mapNotNull { app ->
        val old = was[app].orEmpty()
        val new = now[app].orEmpty()
        val added = new - old
        val removed = old - new
        if (added.isEmpty() && removed.isEmpty()) null else PinChange(app.first, app.second, added, removed)
    }
}

/**
 * [changes] brought up to date with [latest], the layout stored now: every id an edit added or removed is to be pinned
 * when some item on home shows it now, and unpinned when none does. Pin syncs for edits made close together may then
 * run in any order and still leave the pins matching home.
 */
fun settlePinChanges(changes: List<PinChange>, latest: Layout): List<PinChange> {
    val placed = placedShortcuts(latest)
    return changes.map { change ->
        val ids = change.added + change.removed
        val shown = placed[change.packageName to change.userSerial].orEmpty()
        PinChange(change.packageName, change.userSerial, ids intersect shown, ids - shown)
    }
}

/** The pinned list to hand `pinShortcuts`: [existing] (the system's current list, order kept) with [change] merged in. */
fun mergePinned(existing: List<String>, change: PinChange): List<String> {
    val out = LinkedHashSet<String>(existing)
    out.removeAll(change.removed)
    out.addAll(change.added)
    return out.toList()
}

/** Shortcut ids placed on home, by (package, user serial). */
private fun placedShortcuts(layout: Layout): Map<Pair<String, Long>, Set<String>> {
    val out = HashMap<Pair<String, Long>, MutableSet<String>>()
    for (item in layout.items) {
        if (item.kind != ItemKind.SHORTCUT) continue
        val pkg = item.target.packageName ?: continue
        val serial = item.target.userSerial ?: continue
        val id = item.target.shortcutId ?: continue
        out.getOrPut(pkg to serial) { HashSet() } += id
    }
    return out
}
