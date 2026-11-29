package io.github.ninock.pocketlauncher.home.widget

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuFacts
import io.github.ninock.pocketlauncher.core.widgets.widgetMenuRows
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MENU_TAG
import io.github.ninock.pocketlauncher.home.menu.MenuLayer
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import io.github.ninock.pocketlauncher.home.rememberHomeState
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * I4: a widget's long-press menu, on home and on a panel widget card (both draw [WidgetMenuRows] from `:core`'s
 * [widgetMenuRows]), in the real in-tree menu: Resize and Padding show; Padding is a switch that keeps the menu open
 * and shows the stored Padding (a refused change never shows as made); Resize gives way to the resize frame; a widget
 * of one size shows Resize greyed; while home is locked they are gone.
 */
class WidgetMenuRowsTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var state: HomeState
    private val padding = mutableListOf<Boolean>()
    private var resized = 0

    /** The widget's Padding as stored; [saves] false makes every change refused, as a failed write is. */
    private var stored by mutableStateOf(true)
    private var saves = true

    private fun show(facts: WidgetMenuFacts, startPadding: Boolean = true) {
        stored = startPadding
        rule.setContent {
            PocketLauncherTheme {
                state = rememberHomeState()
                Box(Modifier.fillMaxSize()) { MenuLayer(state) }
            }
        }
        rule.runOnIdle {
            state.openMenu(
                MenuRequest(Rect(300f, 900f, 600f, 1100f)) {
                    WidgetMenuRows(
                        widgetMenuRows(facts),
                        padding = stored,
                        onResize = {
                            dismiss()
                            resized++
                        },
                        onPadding = {
                            padding += it
                            if (saves) stored = it
                        },
                        onReconfigure = { dismiss() },
                        onRemove = { dismiss() },
                    )
                },
            )
        }
        rule.onNodeWithTag(MENU_TAG).assertIsDisplayed()
    }

    @Test fun theMenu_showsResizeAndPadding() {
        show(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = false))
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "resize").assertIsDisplayed().assertIsEnabled()
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "padding").assertIsDisplayed()
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "remove").assertIsDisplayed()
        assertTrue("no configure screen, no Reconfigure", rule.onAllNodesWithTag(MENU_ITEM_TAG_PREFIX + "reconfigure").fetchSemanticsNodes().isEmpty())
    }

    @Test fun padding_isASwitch_thatKeepsTheMenuOpen() {
        show(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = true))
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "padding").assertIsOn()
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "padding").performClick()
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "padding").assertIsOff()
        rule.onNodeWithTag(MENU_TAG).assertIsDisplayed()
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "padding").performClick()
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "padding").assertIsOn()
        assertEquals(listOf(false, true), padding)
    }

    @Test fun padding_thatCouldntBeSaved_staysAsItWas() {
        // I fix wave (review M10): the switch follows the stored Padding, not the tap.
        saves = false
        show(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = false))
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "padding").performClick()
        rule.waitForIdle()
        assertEquals("the change was asked for", listOf(false), padding)
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "padding").assertIsOn()
        rule.onNodeWithTag(MENU_TAG).assertIsDisplayed()
    }

    @Test fun resize_givesWayToTheFrame() {
        show(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = false))
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "resize").performClick()
        rule.waitForIdle()
        assertEquals(1, resized)
        assertNull("the menu gave way", state.menu)
    }

    @Test fun aWidgetOfOneSize_showsResizeGreyed() {
        show(WidgetMenuFacts(bound = true, resizable = false, reconfigurable = false), startPadding = false)
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "resize").assertIsDisplayed().assertIsNotEnabled()
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "padding").assertIsOff()
    }

    @Test fun locked_onlyReconfigureIsLeft() {
        show(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = true, overlapping = true, locked = true))
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "reconfigure").assertIsDisplayed()
        listOf("resize", "padding", "front", "back", "remove").forEach { entry ->
            assertTrue("no $entry", rule.onAllNodesWithTag(MENU_ITEM_TAG_PREFIX + entry).fetchSemanticsNodes().isEmpty())
        }
    }
}
