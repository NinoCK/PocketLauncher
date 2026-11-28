package io.github.ninock.pocketlauncher.core.drawer

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import java.text.Normalizer
import java.util.Locale

data class Section(val letter: String, val firstIndex: Int)

enum class DrawerTab { ALL, WORK }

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
    val order = Comparator<AppEntry> { a, b -> labelOrder.compare(a.label, b.label) }
        .thenBy { it.key.packageName }
        .thenBy { it.key.activityName }
        .thenBy { it.key.userSerial }
    val sorted = apps.sortedWith(order)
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

fun resolveTab(requested: DrawerTab, model: DrawerModel): DrawerTab =
    if (requested == DrawerTab.WORK && model.work == null) DrawerTab.ALL else requested

private fun sections(apps: List<AppEntry>): List<Section> {
    val out = ArrayList<Section>()
    apps.forEachIndexed { i, app ->
        val letter = sectionLetter(app.label)
        if (out.none { it.letter == letter }) out += Section(letter, i)
    }
    return out
}
