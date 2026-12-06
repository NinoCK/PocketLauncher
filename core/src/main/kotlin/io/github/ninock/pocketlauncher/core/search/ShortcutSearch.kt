package io.github.ninock.pocketlauncher.core.search

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind

/** How many shortcuts the built-in search lists under the apps, in the search layer and in the drawer (L10). */
const val SHORTCUT_RESULTS = 4

/**
 * One app shortcut search can find ("New message", "Scan QR code"): what the system calls it ([packageName], [id],
 * [userSerial]), its [shortLabel] and its optional [longLabel], and the visible app it belongs to ([app], whose name
 * the row shows; [profile] is that app's profile, for the drawer's tabs).
 */
data class ShortcutEntry(
    val packageName: String,
    val id: String,
    val userSerial: Long,
    val shortLabel: String,
    val longLabel: String?,
    val app: AppKey,
    val profile: ProfileKind,
)

/** The label of [entry] that matched, to show as the row's title: its short label, or else its long one. */
data class ShortcutLabel(val entry: ShortcutEntry, val text: String)

/**
 * The app shortcuts search finds, matched by their short and long labels exactly as apps are ([AppIndex]: prefix, word
 * start, substring, initials, one typo; case and accents ignored). A shortcut is listed once, by its best match, and a
 * long label that only repeats the short one is not matched twice. Built once per list of shortcuts (off the main
 * thread); each [search] only folds the query.
 */
class ShortcutIndex(entries: List<ShortcutEntry>) {
    private val index = AppIndex(
        entries.flatMap { entry ->
            listOfNotNull(
                ShortcutLabel(entry, entry.shortLabel).takeIf { entry.shortLabel.isNotBlank() },
                entry.longLabel?.takeIf { it.isNotBlank() && it != entry.shortLabel }?.let { ShortcutLabel(entry, it) },
            )
        },
    ) { it.text }

    /** The shortcuts matching [query], best first, at most [limit]; a blank query matches nothing. */
    fun search(query: String, limit: Int = SHORTCUT_RESULTS): List<Match<ShortcutLabel>> {
        // Both labels of one shortcut may match: the better one ranks first and is the one kept.
        val seen = HashSet<ShortcutEntry>()
        return index.search(query).filter { seen.add(it.item.entry) }.take(limit)
    }
}

/**
 * The shortcuts to list under [apps] for [query]: the best of [index], at most [limit]. A shortcut that only matches
 * with a typo is left out while any app matched better, so a query that found the app it names isn't followed by
 * near misses (apps rank above shortcuts, and are never crowded by them).
 */
fun matchShortcuts(query: String, index: ShortcutIndex?, apps: List<Match<*>>, limit: Int = SHORTCUT_RESULTS): List<Match<ShortcutLabel>> {
    val hits = index?.search(query, limit).orEmpty()
    return if (apps.any { it.kind != MatchKind.TYPO }) hits.filter { it.kind != MatchKind.TYPO } else hits
}
