package io.github.ninock.pocketlauncher.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.drawer.APP_TILE_TAG_PREFIX
import io.github.ninock.pocketlauncher.drawer.DRAWER_GRID_TAG
import io.github.ninock.pocketlauncher.home.drag.DRAG_PICTURE_TAG
import io.github.ninock.pocketlauncher.home.edit.EDIT_BAR_TAG
import io.github.ninock.pocketlauncher.home.edit.EDIT_BUTTON_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MENU_TAG
import io.github.ninock.pocketlauncher.home.widget.WIDGET_PICKER_SEARCH_TAG
import io.github.ninock.pocketlauncher.home.widget.WIDGET_PICKER_TAG
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.widgets.WidgetHost
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.Test
import java.io.File

/**
 * Home's interactions on the real home window, with a known layout: two installed apps on one page. The layout is
 * replaced through the real repository (which snapshots the old one first). [OwnerHomeGuard] wraps every test, so
 * the owner's layout and settings (hidden apps included) always come back, even after a failure, and after a run that
 * died midway.
 */
class HomeInteractionsTest {
    private val guard = OwnerHomeGuard()
    private val rule = createAndroidComposeRule<HomeActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    private val graph = ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph
    private lateinit var apps: List<AppEntry>

    @Before fun setUp() = runBlocking {
        withTimeout(15_000) {
            apps = graph.catalog.state.first { it.loaded }.apps
                .filter { it.profile == ProfileKind.PERSONAL && !it.suspended && !it.archived }
                .distinctBy { it.key.packageName }
                .take(2)
            check(apps.size == 2) { "needs two installed apps" }
            graph.layout.geometry.first { it != null }
            val layout = Layout(
                listOf(Page("test-page", 0)),
                listOf(app("a", apps[0], 0), app("b", apps[1], 2)),
            )
            check(graph.layout.reset(layout)) { "the test layout could not be stored" }
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(HOME_TILE_TAG_PREFIX + "b").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun app(id: String, entry: AppEntry, x: Int) =
        LayoutItem(id, ItemKind.APP, Container.Page("test-page"), Cell(x, 0), target = ItemTarget.app(entry.key))

    @Test fun longPress_opensTheMenu_andBackClosesIt() {
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "a").performTouchInput { longClick() }
        rule.onNodeWithTag(MENU_TAG).assertIsDisplayed()
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "info").assertIsDisplayed()
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "hide").assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithTag(MENU_TAG).fetchSemanticsNodes().isEmpty())
    }

    @Test fun longPressThenMove_closesTheMenu_andStartsADrag() {
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "a").performTouchInput {
            down(center)
            // Hold past the long-press timeout: the menu opens.
            moveBy(Offset.Zero, delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
        }
        rule.onNodeWithTag(MENU_TAG).assertIsDisplayed()
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "a").performTouchInput {
            // Moving on, in the same gesture, turns it into a drag.
            repeat(6) { moveBy(Offset(0f, 12f.dp()), delayMillis = 16) }
        }
        rule.onNodeWithTag(DRAG_PICTURE_TAG).assertExists()
        assertTrue("the menu gave way", rule.onAllNodesWithTag(MENU_TAG).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "b").performTouchInput { up() }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(DRAG_PICTURE_TAG).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun droppingAnAppOnAnother_makesAFolderOfBoth() {
        val from = rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "a").fetchSemanticsNode().boundsInRoot
        val to = rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "b").fetchSemanticsNode().boundsInRoot
        val delta = to.center - from.center
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "a").performTouchInput {
            down(center)
            moveBy(Offset.Zero, delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
            val steps = 12
            repeat(steps) { moveBy(delta / steps.toFloat(), delayMillis = 16) }
            // Hold over the other app's centre for a moment, then drop.
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        rule.waitUntil(5_000) { graph.layout.layout.value?.items?.any { it.kind == ItemKind.FOLDER } == true }
        val layout = graph.layout.layout.value!!
        val folder = layout.items.single { it.kind == ItemKind.FOLDER }
        assertEquals(setOf("a", "b"), layout.folderMembers(folder.id).map { it.id }.toSet())
        assertEquals("the folder took the target's place", Cell(2, 0), folder.cell)
    }

    @Test fun hide_takesTheAppOutOfTheDrawer() {
        val key = apps[0].key
        val tag = APP_TILE_TAG_PREFIX + key.flatten()
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.6f, endY = top + 10f) }
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(DRAWER_GRID_TAG).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(DRAWER_GRID_TAG).performScrollToNode(hasTestTag(tag))
        rule.onNodeWithTag(tag).performTouchInput { longClick() }
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "hide").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }
        val hidden = runBlocking { graph.settings.flow(Prefs.HiddenApps).first() }
        assertTrue(key.flatten() in hidden)
        // Hidden from the drawer only: the app's item stays on home.
        assertTrue(graph.layout.layout.value!!.item("a") != null)
    }

    @Test fun longPressOnEmptySpace_entersEditMode_andBackLeavesIt() {
        // A cell near the bottom right of the page, where the test layout has nothing.
        rule.onNodeWithTag(HOME_PAGE_TAG_PREFIX + "test-page").performTouchInput { longClick(Offset(width * 0.9f, height * 0.8f)) }
        rule.onNodeWithTag(EDIT_BAR_TAG).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(EDIT_BAR_TAG).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun theWidgetSweepIsHeld_whileTheTestLayoutIsStored() {
        // If this run dies now, a launcher restarted meanwhile must not delete the owner's widget ids.
        assertTrue(File(ApplicationProvider.getApplicationContext<PocketLauncherApp>().filesDir, WidgetHost.SWEEP_HOLD_FILE).exists())
    }

    @Test fun editModesWidgetsButton_opensThePicker_andBackClosesIt() {
        rule.onNodeWithTag(HOME_PAGE_TAG_PREFIX + "test-page").performTouchInput { longClick(Offset(width * 0.9f, height * 0.8f)) }
        rule.onNodeWithTag(EDIT_BUTTON_TAG_PREFIX + "widgets").assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(WIDGET_PICKER_TAG).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(WIDGET_PICKER_SEARCH_TAG).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(WIDGET_PICKER_TAG).fetchSemanticsNodes().isEmpty() }
        // Edit mode is still up under it; Back again leaves it.
        rule.onNodeWithTag(EDIT_BAR_TAG).assertIsDisplayed()
    }

    private fun Float.dp(): Float = this * rule.activity.resources.displayMetrics.density
}
