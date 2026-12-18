package io.github.ninock.pocketlauncher.settings

import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.core.notifications.DotMode
import io.github.ninock.pocketlauncher.core.settings.searchSettings
import io.github.ninock.pocketlauncher.core.weather.TemperatureChoice
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.allSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
            // The panel's old mode (read only, into its pages), and that its built-in cards were added once.
            Prefs.PanelMode.key,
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

        // Both "Columns" rows by title (sections have no summaries any more).
        assertEquals(listOf("home_columns", "drawer_columns"), rows("columns"))
        assertTrue("the theme", "theme_mode" in rows("theme"))
        assertTrue("about section", "ABOUT" in rows("about"))
        assertTrue("usage access", "usage_access" in rows("usage"))
        assertTrue("usage access, by its summary", "usage_access" in rows("elsewhere"))
        assertTrue("search provider", "search_provider" in rows("search with"))
        assertTrue("hidden apps", "hidden_apps" in rows("hidden apps"))
        assertTrue("swipe down", "swipe_down" in rows("swipe down"))
        assertTrue("double tap", "double_tap" in rows("double tap"))
        assertTrue("the accessibility service", "accessibility_service" in rows("accessibility"))
        assertTrue("the panel section", "PANEL" in rows("panel"))
        assertTrue("the panel's pages", "panel_pages" in rows("pages"))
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
        assertTrue("the colours", "accent_color" in rows("colours"))
        assertEquals("the colours are in Icons & look", "ICONS_AND_LOOK", catalog.sectionOfRow("accent_color")?.section?.name)
        assertTrue("the font", "app_font" in rows("font"))
        assertEquals("the font is in Icons & look", "ICONS_AND_LOOK", catalog.sectionOfRow("app_font")?.section?.name)
        assertTrue("the drawer's background", "drawer_background" in rows("background"))
        assertEquals("its background is the Drawer section's", "DRAWER", catalog.sectionOfRow("drawer_background")?.section?.name)
        assertTrue("the page transition", "page_transition" in rows("transition"))
        assertEquals("the transition is the Home section's", "HOME", catalog.sectionOfRow("page_transition")?.section?.name)
        // I1: the search bar's own section holds its switch, its position, its items and the weather.
        assertTrue("the search bar section", "SEARCH_BAR" in rows("search bar"))
        assertEquals("the search bar's switch moved there", "SEARCH_BAR", catalog.sectionOfRow("search_pill")?.section?.name)
        assertTrue("the position", "search_bar_position" in rows("position"))
        assertTrue("the items", "search_bar_items" in rows("items on the bar"))
        assertTrue("the weather's place", "weather_location" in rows("location"))
        assertTrue("the units", "weather_units" in rows("units"))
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

    private inline fun <reified R : SettingRow> rowOf(id: String): R =
        catalog.sections.flatMap { it.rows }.single { it.id == id } as R

    @Test fun everySetting_isEditedByExactlyOneRow() {
        // Two rows writing one setting would fight over it, and search would offer it twice.
        val keys = catalog.sections.flatMap { it.rows }.flatMap { row ->
            when (row) {
                is SwitchRow -> listOf(row.setting.key)
                is SliderRow -> listOf(row.setting.key)
                is ChoiceRow<*> -> listOf(row.setting.key)
                is CustomRow -> row.edits.map { it.key }
                is NavRow, is InfoRow -> emptyList()
            }
        }
        assertEquals("settings shown twice: ${keys.groupingBy { it }.eachCount().filterValues { it > 1 }.keys}", keys.size, keys.toSet().size)
    }

    @Test fun everyRow_isInExactlyOneGroupOfExactlyOneSection() {
        val perSection = catalog.sections.map { spec -> spec.groups.sumOf { it.rows.size } to spec.rows.size }
        perSection.forEach { (inGroups, rows) -> assertEquals(inGroups, rows) }
        assertEquals(catalog.sections.sumOf { it.rows.size }, catalog.sections.flatMap { it.rows }.map { it.id }.toSet().size)
    }

    @Test fun anUnknownRowOrPage_isNotFound() {
        assertNull(catalog.sectionOfRow("no_such_row"))
        assertNull(catalog.page("no_such_page"))
        SettingsSection.entries.forEach { assertEquals(it, catalog.section(it).section) }
    }

    @Test fun rowsThatNeedSomethingOutsideTheApp_startHidden_untilTheCheckAnswers() {
        // An unanswered check reads as "not there", so a row never flashes in and out on the way to its real answer.
        assertFalse(rowOf<SwitchRow>("icon_pack_style_unthemed").available())
        // Themed icons need Android 13's monochrome layers; the unit tests run on the stubs' API level 0.
        assertFalse(rowOf<ChoiceRow<*>>("themed_icons").available())
        // The rows without a condition are always there.
        assertTrue(rowOf<ChoiceRow<*>>("notification_dots").available())
    }

    @Test fun theDefaultPageShown_isTheOneHomeReallyUses() {
        val row = rowOf<ChoiceRow<Int>>("default_page")
        val three = List(3) { ChoiceOption(it, "Page ${it + 1}") }
        assertEquals(1, row.shownAs(1, three))
        assertEquals("past the last page", 2, row.shownAs(7, three))
        assertEquals("before the first", 0, row.shownAs(-4, three))
        assertEquals("no options at all is page 1", 0, row.shownAs(3, emptyList()))
    }

    @Test fun anIconPackThatIsGone_showsAsSystemIcons() {
        val row = rowOf<ChoiceRow<String>>("icon_pack")
        val options = listOf(ChoiceOption("", "System icons"), ChoiceOption("com.pack", "Pack"))
        assertEquals("com.pack", row.shownAs("com.pack", options))
        assertEquals("", row.shownAs("com.removed", options))
        assertEquals("", row.shownAs("", options))
    }

    @Test fun anExplicitTemperatureUnit_isShownAsStored() {
        val row = rowOf<ChoiceRow<TemperatureChoice>>("weather_units")
        assertEquals(TemperatureChoice.FAHRENHEIT, row.shownAs(TemperatureChoice.FAHRENHEIT, emptyList()))
        assertEquals(TemperatureChoice.CELSIUS, row.shownAs(TemperatureChoice.CELSIUS, emptyList()))
    }

    @Test fun choosingDots_explainsNothing_untilNotificationAccessIsKnownToBeMissing() {
        // The access check hasn't run here (null, not false), so no dialog is raised for any choice.
        val row = rowOf<ChoiceRow<DotMode>>("notification_dots")
        DotMode.entries.forEach { assertNull("$it", row.onChosen(it)) }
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
