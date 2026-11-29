package io.github.ninock.pocketlauncher.settings

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.home.OwnerHomeGuard
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.Setting
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * Drives the real settings activity against the app's own DataStore. [OwnerHomeGuard] wraps every test, so the
 * owner's settings come back whatever happens, even after a run that died midway.
 */
class SettingsActivityTest {
    private val guard = OwnerHomeGuard()
    private val rule = createAndroidComposeRule<SettingsActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    private val settings = ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph.settings
    private var labels: Boolean = Prefs.ShowLabels.default
    private var drawerColumns: Int = Prefs.DrawerColumns.default

    private fun <T> stored(setting: Setting<T>): T = runBlocking { settings.flow(setting).first() }

    @Before fun rememberValues() {
        labels = stored(Prefs.ShowLabels)
        drawerColumns = stored(Prefs.DrawerColumns)
    }

    @Test fun homeSection_labelsSwitch_writesThePref() {
        rule.onNodeWithTag(SECTION_TAG_PREFIX + "HOME").performClick()
        val row = SETTING_TAG_PREFIX + "show_labels"
        rule.onNodeWithTag(SETTINGS_LIST_TAG).performScrollToNode(hasTestTag(row))
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(row) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(row).performClick()
        rule.waitUntil(5_000) { stored(Prefs.ShowLabels) == !labels }
        rule.onNodeWithTag(row).performClick()
        rule.waitUntil(5_000) { stored(Prefs.ShowLabels) == labels }
    }

    @Test fun slider_isStoredOnlyOnRelease() {
        rule.onNodeWithTag(SECTION_TAG_PREFIX + "DRAWER").performClick()
        val slider = SLIDER_TAG_PREFIX + "drawer_columns"
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(slider) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        // Drag from the far left (3 columns) to the far right (7) and hold.
        rule.onNodeWithTag(slider).performTouchInput {
            down(Offset(1f, centerY))
            moveTo(Offset(width / 2f, centerY))
            moveTo(Offset(width - 1f, centerY))
        }
        rule.waitForIdle()
        assertEquals("nothing is stored while dragging", drawerColumns, stored(Prefs.DrawerColumns))
        rule.onNodeWithTag(slider).performTouchInput { up() }
        rule.waitUntil(5_000) { stored(Prefs.DrawerColumns) == Prefs.DrawerColumns.range.last }
    }

    /**
     * I4: the home columns slider's left end is its minimum, 4 (Auto is a chip of its own, not the slider's first
     * stop), and the chip turns Auto back on.
     */
    @Test fun columnsSlider_startsAtFour_andAutoIsAChip() {
        rule.onNodeWithTag(SECTION_TAG_PREFIX + "HOME").performClick()
        val slider = SLIDER_TAG_PREFIX + "home_columns"
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(slider) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(slider).performTouchInput {
            down(Offset(1f, centerY))
            moveTo(Offset(2f, centerY))
            up()
        }
        rule.waitUntil(5_000) { stored(Prefs.HomeColumns) == 4 }
        rule.onNodeWithTag(SLIDER_AUTO_TAG_PREFIX + "home_columns").performClick()
        rule.waitUntil(5_000) { stored(Prefs.HomeColumns) == io.github.ninock.pocketlauncher.core.layout.AUTO }
    }

    @Test fun search_findsARowInAnotherSection_andOpensIt() {
        rule.onNodeWithTag(SETTINGS_SEARCH_TAG).performTextInput("app names")
        rule.onNodeWithTag(SEARCH_RESULT_TAG_PREFIX + "show_labels").assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(SETTING_TAG_PREFIX + "show_labels")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(SETTING_TAG_PREFIX + "show_labels").assertIsDisplayed()
    }
}
