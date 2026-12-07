package io.github.ninock.pocketlauncher.settings

import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.prefs.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsModelTest {
    private fun row(id: String, available: () -> Boolean = Always) = SwitchRow(id, title = 0, summary = null, setting = Prefs.ShowLabels, available = available)

    private fun section(vararg groups: RowGroup) = SectionSpec(SettingsSection.HOME, title = 0, summary = 0, groups = groups.toList())

    @Test fun always_isAvailable() {
        assertTrue(Always())
        assertTrue(row("r").available())
    }

    @Test fun availableGroups_dropHiddenRows_andGroupsLeftEmpty_keepingTheirTitlesAndOrder() {
        var shown = false
        val spec = section(
            RowGroup(1, listOf(row("a"), row("hidden") { false })),
            RowGroup(2, listOf(row("b", available = { false }))),
            RowGroup(null, listOf(row("c"), row("late") { shown }, row("d"))),
        )
        val groups = spec.availableGroups()
        assertEquals(listOf(1, null), groups.map { it.title })
        assertEquals(listOf(listOf("a"), listOf("c", "d")), groups.map { g -> g.rows.map { it.id } })
        // A row's availability is read each time, so a check that answers later brings its row in.
        shown = true
        assertEquals(listOf("c", "late", "d"), spec.availableGroups().last().rows.map { it.id })
    }

    @Test fun aSectionIsShown_onceAnyOfItsRowsIsAvailable() {
        var thereNow = false
        val spec = section(RowGroup(1, listOf(row("a") { false })), RowGroup(2, listOf(row("b") { thereNow })))
        assertFalse(spec.isShown)
        assertTrue(spec.availableGroups().isEmpty())
        thereNow = true
        assertTrue(spec.isShown)
    }

    @Test fun aSectionWithoutRows_isNotShown_andRowsListEveryGroupsRowsInOrder() {
        assertFalse(section().isShown)
        assertFalse(section(RowGroup(null, emptyList())).isShown)
        assertEquals(listOf("a", "b", "c"), section(RowGroup(1, listOf(row("a"), row("b"))), RowGroup(2, listOf(row("c")))).rows.map { it.id })
    }
}
