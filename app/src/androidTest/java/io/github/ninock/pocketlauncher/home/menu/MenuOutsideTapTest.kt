package io.github.ninock.pocketlauncher.home.menu

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.WidgetResize
import io.github.ninock.pocketlauncher.home.rememberHomeState
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * A widget's long press shows its resize handles with its menu (spec §5.1): a tap outside closes both (the menu's
 * outside tap), Back closes the menu first and then the handles.
 */
class MenuOutsideTapTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var state: HomeState

    private fun show() {
        rule.setContent {
            PocketLauncherTheme {
                state = rememberHomeState()
                Box(Modifier.fillMaxSize().testTag(ROOT)) { MenuLayer(state) }
            }
        }
    }

    /** What a widget's long press does: the handles, then the menu on top, whose outside tap closes the handles. */
    private fun openWidgetMenu() {
        rule.runOnIdle {
            state.startResize(WidgetResize("w", "p1"))
            state.openMenu(MenuRequest(Rect(300f, 900f, 600f, 1100f), onOutsideTap = state::stopResize) { MenuGroup { Text("Remove") } })
        }
        rule.onNodeWithTag(MENU_TAG).assertIsDisplayed()
        assertEquals(Layer.MENU, state.layers.top)
    }

    @Test fun aTapOutside_closesTheMenuAndTheHandles() {
        show()
        openWidgetMenu()
        rule.onNodeWithTag(ROOT).performTouchInput { click(Offset(8f, 8f)) }
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithTag(MENU_TAG).fetchSemanticsNodes().isEmpty())
        assertNull(state.resize)
        assertNull(state.layers.top)
    }

    @Test fun back_closesTheMenuFirst_thenTheHandles() {
        show()
        openWidgetMenu()
        rule.runOnIdle { state.onBack() }
        rule.waitForIdle()
        assertNull(state.menu)
        assertEquals(Layer.WIDGET_RESIZE, state.layers.top)
        rule.runOnIdle { state.onBack() }
        assertNull(state.resize)
        assertNull(state.layers.top)
    }

    @Test fun aMenuWithoutAnOutsideTap_onlyCloses() {
        show()
        rule.runOnIdle {
            state.startResize(WidgetResize("w", "p1"))
            state.openMenu(MenuRequest(Rect(300f, 900f, 600f, 1100f)) { MenuGroup { Text("Remove") } })
        }
        rule.onNodeWithTag(ROOT).performTouchInput { click(Offset(8f, 8f)) }
        rule.waitForIdle()
        assertNull(state.menu)
        assertEquals("the handles stay", WidgetResize("w", "p1"), state.resize)
    }

    private companion object {
        const val ROOT = "root"
    }
}
