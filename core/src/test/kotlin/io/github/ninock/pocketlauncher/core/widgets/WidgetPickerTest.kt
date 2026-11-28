package io.github.ninock.pocketlauncher.core.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetPickerTest {
    private val order = Comparator<String> { a, b -> a.lowercase().compareTo(b.lowercase()) }

    private fun choice(pkg: String, label: String, app: String, serial: Long = 0, work: Boolean = false) =
        WidgetChoice("$pkg/$pkg.$label", serial, pkg, label, app, work)

    private val choices = listOf(
        choice("com.clock", "Digital", "Clock"),
        choice("com.clock", "Analog", "Clock"),
        choice("com.cal", "Agenda", "Calendar"),
        choice("com.cal", "Month", "Calendar", serial = 10, work = true),
        choice("com.cafe", "Café du jour", "Bistro"),
    )

    @Test fun groups_byAppAndProfile_sorted() {
        val groups = groupWidgets(choices, order)
        assertEquals(listOf("Bistro", "Calendar", "Calendar", "Clock"), groups.map { it.appLabel })
        assertEquals("personal before work", listOf(false, true), groups.filter { it.appLabel == "Calendar" }.map { it.work })
        assertEquals(listOf("Analog", "Digital"), groups.last().choices.map { it.label })
    }

    @Test fun search_byAppLabel_keepsTheWholeGroup() {
        val found = filterWidgets(groupWidgets(choices, order), "clo")
        assertEquals(listOf("Clock"), found.map { it.appLabel })
        assertEquals(2, found.single().choices.size)
    }

    @Test fun search_byWidgetLabel_keepsOnlyMatchingWidgets_ignoringCaseAndAccents() {
        val found = filterWidgets(groupWidgets(choices, order), "CAFE")
        assertEquals(listOf("Café du jour"), found.flatMap { g -> g.choices.map { it.label } })
        val agenda = filterWidgets(groupWidgets(choices, order), "agenda")
        assertEquals(listOf("Agenda"), agenda.flatMap { g -> g.choices.map { it.label } })
    }

    @Test fun search_wordsMayMixAppAndWidget() {
        val found = filterWidgets(groupWidgets(choices, order), "calendar month")
        assertEquals(listOf("Month"), found.flatMap { g -> g.choices.map { it.label } })
    }

    @Test fun blankSearch_keepsEverything_andNoMatchIsEmpty() {
        val groups = groupWidgets(choices, order)
        assertEquals(groups, filterWidgets(groups, "  "))
        assertTrue(filterWidgets(groups, "zzz").isEmpty())
    }
}
