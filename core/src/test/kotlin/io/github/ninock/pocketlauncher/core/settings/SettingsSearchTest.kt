package io.github.ninock.pocketlauncher.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    private val entries = listOf(
        SearchEntry("columns", "Columns", "Icons across each page"),
        SearchEntry("rows", "Rows", "Icons down each page"),
        SearchEntry("icon_size", "Icon size", "Size of home and dock icons"),
        SearchEntry("labels", "App names", "Show a name under each icon"),
        SearchEntry("drawer_columns", "Drawer columns", "Apps across each row of the drawer"),
        SearchEntry("theme", "Theme", null),
        SearchEntry("greek", "Θέμα εμφάνισης", "Φωτεινό ή σκοτεινό"),
    )

    private fun keys(query: String) = searchSettings(entries, query).map { it.key }

    @Test fun blankQuery_matchesNothing() {
        assertTrue(keys("").isEmpty())
        assertTrue(keys("   ").isEmpty())
    }

    @Test fun matchesTitleOrSummary_ignoringCase() {
        assertEquals(listOf("theme"), keys("THEME"))
        assertEquals(listOf("drawer_columns"), keys("drawer"))
        // "page" is only in summaries.
        assertEquals(listOf("columns", "rows"), keys("page"))
    }

    @Test fun titlePrefix_rankFirst_thenWordStarts_thenTitleSubstring_thenSummary() {
        // "columns" starts Columns; "Drawer columns" has it as a later word; nothing else has it.
        assertEquals(listOf("columns", "drawer_columns"), keys("col"))
        // "icon": Icon size starts with it; App names and Columns/Rows only mention it in the summary.
        assertEquals(listOf("icon_size", "columns", "rows", "labels"), keys("icon"))
        // "umns" is inside a title word but starts none.
        assertEquals(listOf("columns", "drawer_columns"), keys("umns"))
    }

    @Test fun everyWordMustMatch_inAnyField_andAnyOrder() {
        assertEquals(listOf("drawer_columns"), keys("columns drawer"))
        assertEquals(listOf("labels"), keys("names icon"))
        assertTrue(keys("columns theme").isEmpty())
    }

    @Test fun accentsAndGreekTonos_andFinalSigma_areIgnored() {
        assertEquals(listOf("greek"), keys("θεμα"))
        assertEquals(listOf("greek"), keys("ΕΜΦΑΝΙΣΗΣ"))
        assertEquals(listOf("greek"), keys("φωτεινο"))
        assertEquals("ecran", foldForSearch("Écran"))
        // Upper case, lower case and the final form of sigma all fold alike.
        assertEquals(foldForSearch("σας"), foldForSearch("ΣΑΣ"))
        assertEquals("σασ", foldForSearch("σας"))
    }

    @Test fun tiesKeepCatalogueOrder() {
        val same = listOf(SearchEntry(2, "Dock slots"), SearchEntry(1, "Dock slots"), SearchEntry(3, "Dock slots"))
        assertEquals(listOf(2, 1, 3), searchSettings(same, "dock").map { it.key })
    }
}
