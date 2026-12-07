package io.github.ninock.pocketlauncher.settings

import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.core.settings.searchSettings
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.allSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class SettingsCatalogTest {
    private val catalog = SettingsCatalog

    @Test fun everySection_hasExactlyOneSpec_andOneRootPlace() {
        SettingsSection.entries.forEach { section ->
            assertEquals("$section specs", 1, catalog.sections.count { it.section == section })
            assertEquals("$section on the root", 1, catalog.rootGroups.flatten().count { it == section })
        }
    }

    @Test fun everySection_hasRows_andShowsOnTheRoot() {
        val hidden = catalog.sections.filterNot { it.isShown }.map { it.section }.toSet()
        assertEquals(emptySet<SettingsSection>(), hidden)
    }

    @Test fun rowIds_areUniqueAcrossTheCatalogue() {
        val ids = catalog.sections.flatMap { spec -> spec.rows.map { it.id } }
        assertEquals(ids.size, ids.toSet().size)
        ids.forEach { assertEquals(it, catalog.sectionOfRow(it)?.rows?.single { row -> row.id == it }?.id) }
    }

    @Test fun sliderScales_matchTheirSettings() {
        val sliders = catalog.sections.flatMap { it.rows }.filterIsInstance<SliderRow>()
        assertTrue(sliders.size >= 5)
        sliders.forEach { row ->
            assertEquals("${row.id} range", row.setting.range, row.scale.range)
            assertEquals("${row.id} auto", row.setting.auto, row.scale.auto)
            // The default sits on a stop, so the slider never rewrites it by just showing it.
            assertEquals("${row.id} default", row.setting.default, row.scale.snap(row.setting.default))
        }
    }

    @Test fun pageTargets_exist_andPageIdsAreUnique() {
        val pageIds = catalog.pages.map { it.id }
        assertEquals(pageIds.size, pageIds.toSet().size)
        val targets = catalog.sections.flatMap { it.rows }.filterIsInstance<NavRow>().mapNotNull { it.target as? SettingsTarget.Page }
        assertTrue(targets.isNotEmpty())
        targets.forEach { assertNotNull("page ${it.id}", catalog.page(it.id)) }
        License.entries.forEach { assertNotNull(catalog.page(it.pageId)) }
    }

    @Test fun everyUserSetting_hasARow() {
        // Label overrides are edited in place, from an app's long-press menu.
        val internal = setOf(
            Prefs.HomeRoleAsked.key,
            Prefs.UsageHintShown.key,
            Prefs.AppLabels.key,
            Prefs.ServiceHintShown.key,
            // The panel remembers its last tab, and that its built-in cards were added once.
            Prefs.PanelLastTab.key,
            Prefs.PanelCardsSeeded.key,
            // The first-run flow was finished or skipped.
            Prefs.OnboardingDone.key,
            // H2: the step the first-run flow has reached.
            Prefs.OnboardingStep.key,
            // L16: the 5-minute allowances Focus's dialog grants.
            Prefs.FocusAllowances.key,
            // L4: apps' custom icons are chosen in place, with Edit in an app's long-press menu.
            Prefs.AppIcons.key,
        )
        val shown = catalog.sections.flatMap { it.rows }.flatMap { row ->
            when (row) {
                is SwitchRow -> listOf(row.setting.key)
                is SliderRow -> listOf(row.setting.key)
                is ChoiceRow<*> -> listOf(row.setting.key)
                is CustomRow -> row.edits.map { it.key }
                else -> emptyList()
            }
        }.toSet()
        val missing = allSettings().map { it.key }.filter { it !in internal && it !in shown }
        assertTrue("settings without a row: $missing", missing.isEmpty())
    }

    @Test fun search_findsRowsAcrossSections_byTheirRealTexts() {
        val entries = searchEntries(::english)
        fun rows(query: String) = searchSettings(entries, query).map { it.key.rowId ?: it.key.section.name }

        // Both "Columns" rows by title, then the Drawer section, whose summary mentions columns.
        assertEquals(listOf("home_columns", "drawer_columns", "DRAWER"), rows("columns"))
        assertEquals(listOf("theme_mode"), rows("dark"))
        assertTrue("about section", "ABOUT" in rows("about"))
        assertTrue("usage access", "usage_access" in rows("anywhere"))
        assertTrue("search provider via its summary", "search_provider" in rows("gesture"))
        assertTrue("hidden apps", "hidden_apps" in rows("unhide"))
        assertTrue("swipe down", "swipe_down" in rows("swipe down"))
        assertTrue("double tap", "double_tap" in rows("double tap"))
        assertTrue("the accessibility service", "accessibility_service" in rows("accessibility"))
        assertTrue("the panel section", "PANEL" in rows("panel"))
        assertTrue("the panel mode, by its summary", "panel_mode" in rows("headlines"))
        assertTrue("PocketNews's state", "pocketnews_state" in rows("pocketnews"))
        assertTrue("headlines in the browser", "news_in_browser" in rows("browser"))
        assertEquals("headlines in the browser is the Panel section's", "PANEL", catalog.sectionOfRow("news_in_browser")?.section?.name)
        assertTrue("notification access", "notification_access" in rows("notification"))
        assertTrue("calendar access", "calendar_access" in rows("calendar"))
        assertTrue("the drawer's keyboard", "drawer_keyboard" in rows("keyboard"))
        assertEquals("the drawer's keyboard is the Drawer section's", "DRAWER", catalog.sectionOfRow("drawer_keyboard")?.section?.name)
        assertTrue("the drawer's letter bar", "drawer_letter_bar" in rows("letter bar"))
        assertEquals("the letter bar is the Drawer section's", "DRAWER", catalog.sectionOfRow("drawer_letter_bar")?.section?.name)
        assertTrue("the drawer's search bar position", "drawer_search_position" in rows("search bar"))
        assertEquals("its position is the Drawer section's", "DRAWER", catalog.sectionOfRow("drawer_search_position")?.section?.name)
        // L17: the colours (the wallpaper's or a seed's), the font, the drawer's background, the page transition.
        assertTrue("the colours", "accent_color" in rows("wallpaper"))
        assertEquals("the colours are in Icons & look", "ICONS_AND_LOOK", catalog.sectionOfRow("accent_color")?.section?.name)
        assertTrue("the font", "app_font" in rows("typeface"))
        assertEquals("the font is in Icons & look", "ICONS_AND_LOOK", catalog.sectionOfRow("app_font")?.section?.name)
        assertTrue("the drawer's background", "drawer_background" in rows("behind"))
        assertEquals("its background is the Drawer section's", "DRAWER", catalog.sectionOfRow("drawer_background")?.section?.name)
        assertTrue("the page transition", "page_transition" in rows("transition"))
        assertEquals("the transition is the Home section's", "HOME", catalog.sectionOfRow("page_transition")?.section?.name)
        // I1: the search bar's own section holds its switch, its position, its items and the weather.
        assertTrue("the search bar section", "SEARCH_BAR" in rows("search bar"))
        assertEquals("the search bar's switch moved there", "SEARCH_BAR", catalog.sectionOfRow("search_pill")?.section?.name)
        assertTrue("the position", "search_bar_position" in rows("position"))
        assertTrue("the items, by their summary", "search_bar_items" in rows("buttons"))
        assertTrue("the weather's place", "weather_location" in rows("city"))
        assertTrue("the units", "weather_units" in rows("fahrenheit"))
        assertTrue("where the weather comes from", "weather_source" in rows("weather data"))
        // L4: the icon pack is the Icons & look section's.
        assertTrue("the icon pack", "icon_pack" in rows("icon pack"))
        assertEquals("the icon pack is the Icons & look section's", "ICONS_AND_LOOK", catalog.sectionOfRow("icon_pack")?.section?.name)
    }

    @Test fun theSearchBarSection_isOnTheRoot_afterSearch() {
        val first = catalog.rootGroups.first()
        assertEquals(first.indexOf(SettingsSection.SEARCH) + 1, first.indexOf(SettingsSection.SEARCH_BAR))
        assertEquals(listOf("search_pill", "search_bar_position", "search_bar_items", "weather_location", "weather_units", "weather_source"), catalog.section(SettingsSection.SEARCH_BAR).rows.map { it.id })
    }

    @Test fun search_entriesList_sectionsFirst_thenRowsInCatalogueOrder() {
        val entries = searchEntries(::english)
        val sectionEntries = entries.takeWhile { it.key.rowId == null }.map { it.key.section }
        assertEquals(catalog.sections.filter { it.isShown }.map { it.section }, sectionEntries)
        val rowIds = entries.drop(sectionEntries.size).map { it.key.rowId }
        assertEquals(catalog.sections.filter { it.isShown }.flatMap { s -> s.availableGroups().flatMap { g -> g.rows.map { it.id } } }, rowIds)
    }

    /** The English text of a string resource, read from `res/values/strings.xml` by the resource's field name. */
    private fun english(id: Int): String {
        val name = R.string::class.java.fields.first { it.getInt(null) == id }.name
        return requireNotNull(strings[name]) { "no string $name" }
    }

    private val strings: Map<String, String> by lazy {
        val file = File("src/main/res/values/strings.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.getElementsByTagName("string")
        (0 until nodes.length).associate { i ->
            val node = nodes.item(i)
            node.attributes.getNamedItem("name").nodeValue to node.textContent.replace("\\'", "'")
        }
    }
}
