package io.github.ninock.pocketlauncher.drawer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.rememberHomeState
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DrawerSettingsButtonTest {
    @get:Rule val rule = createComposeRule()

    @Test fun settingsButton_opensTheSettingsRoot() {
        val vm = HomeViewModel(ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph, SavedStateHandle())
        val actions = mutableListOf<Action>()
        lateinit var state: HomeState
        rule.setContent {
            PocketLauncherTheme {
                state = rememberHomeState()
                CompositionLocalProvider(LocalActionRunner provides ActionRunner { actions += it; true }) {
                    DrawerLayer(state, vm)
                }
            }
        }
        rule.runOnIdle { state.openDrawer() }
        rule.onNodeWithTag(DRAWER_SETTINGS_TAG).assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(listOf<Action>(Action.OpenSettings()), actions) }
    }
}
