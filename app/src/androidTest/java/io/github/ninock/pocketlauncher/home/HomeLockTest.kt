package io.github.ninock.pocketlauncher.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.home.drag.DRAG_PICTURE_TAG
import io.github.ninock.pocketlauncher.home.edit.EDIT_BAR_TAG
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MENU_TAG
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * I4: Settings › Home › Lock home screen, on the real home window with a known layout (two installed apps on one
 * page). [OwnerHomeGuard] wraps every test, so the owner's layout and settings, the lock included, come back.
 */
class HomeLockTest {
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
            val layout = Layout(listOf(Page("test-page", 0)), listOf(app("a", apps[0], 0), app("b", apps[1], 2)))
            check(graph.layout.reset(layout)) { "the test layout could not be stored" }
            check(graph.settings.set(Prefs.LockHome, true)) { "the lock could not be turned on" }
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(HOME_TILE_TAG_PREFIX + "b").fetchSemanticsNodes().isNotEmpty() }
        // Home follows the setting through its view model; wait until it has.
        val vm = rule.runOnUiThread { ViewModelProvider(rule.activity)[HomeViewModel::class.java] }
        rule.waitUntil(5_000) { vm.homeLocked.value == true }
        rule.waitForIdle()
    }

    private fun app(id: String, entry: AppEntry, x: Int) =
        LayoutItem(id, ItemKind.APP, Container.Page("test-page"), Cell(x, 0), target = ItemTarget.app(entry.key))

    @Test fun locked_aLongPressOnEmptySpace_saysSo_andNeverOpensEditMode() {
        rule.onNodeWithTag(HOME_PAGE_TAG_PREFIX + "test-page").performTouchInput { longClick(Offset(width * 0.9f, height * 0.8f)) }
        val locked = rule.activity.getString(R.string.home_locked)
        rule.waitUntil(5_000) { rule.onAllNodesWithText(locked).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(locked).assertIsDisplayed()
        rule.onNodeWithText(rule.activity.getString(R.string.home_unlock)).assertIsDisplayed()
        assertTrue("no edit mode", rule.onAllNodesWithTag(EDIT_BAR_TAG).fetchSemanticsNodes().isEmpty())
    }

    @Test fun locked_anAppsMenu_keepsAppInfo_withoutTheEntriesThatChangeTheLayout() {
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "a").performTouchInput { longClick() }
        rule.onNodeWithTag(MENU_TAG).assertIsDisplayed()
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "info").assertIsDisplayed()
        listOf("edit", "hide", "remove").forEach { entry ->
            assertTrue("no $entry", rule.onAllNodesWithTag(MENU_ITEM_TAG_PREFIX + entry).fetchSemanticsNodes().isEmpty())
        }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test fun locked_movingOnAfterTheLongPress_dragsNothing() {
        val before = graph.layout.layout.value
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "a").performTouchInput {
            down(center)
            moveBy(Offset.Zero, delayMillis = viewConfiguration.longPressTimeoutMillis + 100)
            repeat(8) { moveBy(Offset(0f, 12f * rule.activity.resources.displayMetrics.density), delayMillis = 16) }
        }
        assertTrue("no drag", rule.onAllNodesWithTag(DRAG_PICTURE_TAG).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "a").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals("the layout is as it was", before, graph.layout.layout.value)
    }
}
