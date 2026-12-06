package io.github.ninock.pocketlauncher.core.drawer

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import java.text.Normalizer
import java.util.Locale

data class Section(val letter: String, val firstIndex: Int)

enum class DrawerTab { ALL, WORK }

/**
 * Where the drawer's search field sits: at the top, above the tabs and apps (the default, as in 1.4), or at the bottom,
 * above the keyboard, where its results line up from the bottom too, the best match next to the field, within one
 * thumb's reach.
 */
enum class DrawerSearchPosition { TOP, BOTTOM }

data class DrawerModel(
    val all: List<AppEntry>,
    val allSections: List<Section>,
    val work: List<AppEntry>?,
    val workSections: List<Section>,
    val workPaused: Boolean,
)

/** Section letter for [label]: its first letter without diacritics, uppercased, or "#". */
fun sectionLetter(label: String): String {
    if (label.isEmpty()) return "#"
    val first = String(Character.toChars(label.codePointAt(0)))
    val base = Normalizer.normalize(first, Normalizer.Form.NFD)
        .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
    if (base.isEmpty()) return "#"
    val cp = base.codePointAt(0)
    return if (Character.isLetter(cp)) String(Character.toChars(cp)).uppercase(Locale.ROOT) else "#"
}

fun drawerModel(
    apps: List<AppEntry>,
    hasWorkProfile: Boolean,
    workPaused: Boolean,
    labelOrder: Comparator<in String>,
): DrawerModel {
    val sorted = apps.sortedWith(appOrder(labelOrder))
    val all = sorted.filter { it.profile == ProfileKind.PERSONAL }
    val work = if (hasWorkProfile) sorted.filter { it.profile == ProfileKind.WORK } else null
    return DrawerModel(
        all = all,
        allSections = sections(all),
        work = work,
        workSections = work?.let(::sections).orEmpty(),
        workPaused = workPaused,
    )
}

/**
 * The drawer's A to Z order of apps: by label with [labelOrder], then by package, activity and profile, so apps with
 * the same name always come in the same order. A custom tab (L11) mixes personal and work apps in it.
 */
fun appOrder(labelOrder: Comparator<in String>): Comparator<AppEntry> =
    Comparator<AppEntry> { a, b -> labelOrder.compare(a.label, b.label) }
        .thenBy { it.key.packageName }
        .thenBy { it.key.activityName }
        .thenBy { it.key.userSerial }

fun resolveTab(requested: DrawerTab, model: DrawerModel): DrawerTab =
    if (requested == DrawerTab.WORK && model.work == null) DrawerTab.ALL else requested

/**
 * Which of [count] section letters the fast scroller draws when it has room for [room]: all of them when they fit,
 * else [room] of them spread evenly, the first and the last always among them (an alphabet plus Greek, say, is more
 * letters than a short strip can hold legibly). Touches still map onto every section; this only thins the labels.
 */
fun shownSections(count: Int, room: Int): List<Int> {
    if (count <= 0) return emptyList()
    if (count <= room) return List(count) { it }
    if (room <= 1) return listOf(0)
    return List(room) { j -> Math.round(j * (count - 1).toDouble() / (room - 1)).toInt() }.distinct()
}

private fun sections(apps: List<AppEntry>): List<Section> = sectionsOf(apps.map { it.label })

/**
 * The sections of a list in A to Z order whose items show [labels]: each [sectionLetter] once, at the index of its
 * first item. Drawer folders (L11) take their place among the apps by name, so they count by their name too.
 */
fun sectionsOf(labels: List<String>): List<Section> {
    val out = ArrayList<Section>()
    labels.forEachIndexed { i, label ->
        val letter = sectionLetter(label)
        if (out.none { it.letter == letter }) out += Section(letter, i)
    }
    return out
}
