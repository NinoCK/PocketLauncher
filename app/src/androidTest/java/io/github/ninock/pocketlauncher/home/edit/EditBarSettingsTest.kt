package io.github.ninock.pocketlauncher.home.edit

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Edit mode's third button (batch I, change 5): it is "Settings", and opens the whole app's settings at their root, no
 * longer only home's section.
 */
class EditBarSettingsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun theSettingsButton_opensTheSettingsRoot() {
        val ran = mutableListOf<Action>()
        rule.setContent {
            PocketLauncherTheme {
                EditModeBar(ActionRunner { ran += it; true }, onFailed = {})
            }
        }
        val settings = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.settings_title)
        rule.onNodeWithTag(EDIT_LABEL_TAG_PREFIX + "settings", useUnmergedTree = true).assertTextEquals(settings)
        rule.onNodeWithTag(EDIT_BUTTON_TAG_PREFIX + "settings").performClick()
        rule.runOnIdle { assertEquals(listOf<Action>(Action.OpenSettings(section = null)), ran) }
    }
}
