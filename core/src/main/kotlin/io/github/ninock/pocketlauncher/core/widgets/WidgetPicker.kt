package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.settings.foldForSearch

/**
 * One widget kind the picker offers: [provider] (a flattened `ComponentName`) in the profile [userSerial], with its
 * own [label] and the [appLabel] of the app it belongs to ([packageName]).
 */
data class WidgetChoice(
    val provider: String,
    val userSerial: Long,
    val packageName: String,
    val label: String,
    val appLabel: String,
    val work: Boolean = false,
)

/** The picker's group for one app in one profile: its [choices], sorted by label. */
data class WidgetGroup(val packageName: String, val userSerial: Long, val appLabel: String, val work: Boolean, val choices: List<WidgetChoice>)

/**
 * [choices] grouped by app and profile (spec §5.1: "grouped by app"), groups in [order] of their app label (personal
 * before work for the same app), widgets in each by their label.
 */
fun groupWidgets(choices: List<WidgetChoice>, order: Comparator<String>): List<WidgetGroup> =
    choices.groupBy { it.packageName to it.userSerial }
        .map { (key, list) ->
            val first = list.first()
            WidgetGroup(key.first, key.second, first.appLabel, first.work, list.sortedWith(compareBy(order) { it.label }))
        }
        .sortedWith(compareBy<WidgetGroup, String>(order) { it.appLabel }.thenBy { it.work }.thenBy { it.packageName })

/**
 * The picker's search: the groups whose app label matches [query] keep all their widgets; otherwise only the widgets
 * whose own label matches stay, and groups left empty go. Matching ignores case and accents, and every word of the
 * query must occur. A blank query keeps everything.
 */
fun filterWidgets(groups: List<WidgetGroup>, query: String): List<WidgetGroup> {
    val words = foldForSearch(query).trim().split(WHITESPACE).filter { it.isNotEmpty() }
    if (words.isEmpty()) return groups
    fun matches(text: String): Boolean {
        val folded = foldForSearch(text)
        return words.all { it in folded }
    }
    return groups.mapNotNull { group ->
        if (matches(group.appLabel)) return@mapNotNull group
        val kept = group.choices.filter { matches(it.label) || matches("${group.appLabel} ${it.label}") }
        if (kept.isEmpty()) null else group.copy(choices = kept)
    }
}

private val WHITESPACE = Regex("\\s+")
