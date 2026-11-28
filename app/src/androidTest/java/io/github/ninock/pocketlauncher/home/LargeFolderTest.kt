package io.github.ninock.pocketlauncher.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.home.edit.EDIT_BAR_TAG
import io.github.ninock.pocketlauncher.home.folder.FOLDER_CARD_TAG
import io.github.ninock.pocketlauncher.home.folder.FOLDER_EXPAND_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.folder.LARGE_FOLDER_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.FOLDER_SIZE_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MENU_TAG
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
 * Big folders on the real home window: a known page with one small folder of four installed apps (three when the
 * phone has only three), whose size is changed from its long-press menu. [OwnerHomeGuard] wraps every test, so the
 * owner's layout and settings always come back.
 */
class LargeFolderTest {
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
                .take(4)
            check(apps.size >= 3) { "needs three installed apps" }
            graph.layout.geometry.first { it != null }
            val folder = LayoutItem("f", ItemKind.FOLDER, Container.Page(PAGE), Cell(0, 0), label = "Big")
            val members = apps.mapIndexed { rank, entry ->
                LayoutItem("m$rank", ItemKind.APP, Container.Folder("f"), rank = rank, target = ItemTarget.app(entry.key))
            }
            check(graph.layout.reset(Layout(listOf(Page(PAGE, 0)), listOf(folder) + members))) { "the test layout could not be stored" }
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(HOME_TILE_TAG_PREFIX + "f").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun large4_fromTheEditModeMenu_makesTheFolderTwoByTwo_showingThreeAppsAndTheExpandButton() {
        // Edit mode: a long press on empty space, far from the folder in the top-left cell.
        rule.onNodeWithTag(HOME_PAGE_TAG_PREFIX + PAGE).performTouchInput { longClick(Offset(width * 0.9f, height * 0.8f)) }
        rule.onNodeWithTag(EDIT_BAR_TAG).assertIsDisplayed()
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "f").performTouchInput { longClick() }
        rule.onNodeWithTag(MENU_TAG).assertIsDisplayed()
        rule.onNodeWithTag(FOLDER_SIZE_TAG_PREFIX + FolderStyle.LARGE_4.name).assertIsDisplayed().performClick()

        // Stored through the one writer: the folder's style and span change together.
        rule.waitUntil(5_000) { graph.layout.layout.value?.item("f")?.folderStyle == FolderStyle.LARGE_4 }
        assertEquals(Span(2, 2), graph.layout.layout.value!!.item("f")!!.span)
        assertEquals("its apps stay in it", apps.size, graph.layout.layout.value!!.folderMembers("f").size)

        // On screen: a card two cells wide, its first three apps, and the expand button last.
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(LARGE_FOLDER_TAG_PREFIX + "f").fetchSemanticsNodes().isNotEmpty() }
        for (i in 0 until 3) rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "m$i").assertIsDisplayed()
        assertTrue("the fourth app is only in the expand button's preview", rule.onAllNodesWithTag(HOME_TILE_TAG_PREFIX + "m3").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag(FOLDER_EXPAND_TAG_PREFIX + "f").assertIsDisplayed()
        val columns = graph.layout.geometry.value!!.grid.columns
        val cell = rule.onNodeWithTag(HOME_PAGE_TAG_PREFIX + PAGE).fetchSemanticsNode().boundsInRoot.width / columns
        val folder = rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "f").fetchSemanticsNode().boundsInRoot.width
        assertEquals("the folder takes two columns", 2f, folder / cell, 0.1f)
    }

    @Test fun large9_fromTheNormalMenu_andItsExpandButtonOpensTheFolder() {
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "f").performTouchInput { longClick() }
        rule.onNodeWithTag(FOLDER_SIZE_TAG_PREFIX + FolderStyle.LARGE_9.name).assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(LARGE_FOLDER_TAG_PREFIX + "f").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(FolderStyle.LARGE_9, graph.layout.layout.value!!.item("f")!!.folderStyle)
        // A 3×3 grid shows up to eight apps: all of these.
        for (i in apps.indices) rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "m$i").assertIsDisplayed()

        // A long press on an app inside it is that app's menu.
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "m0").performTouchInput { longClick() }
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "info").assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(MENU_TAG).fetchSemanticsNodes().isEmpty() }

        // The expand button opens the folder card.
        rule.onNodeWithTag(FOLDER_EXPAND_TAG_PREFIX + "f").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(FOLDER_CARD_TAG).fetchSemanticsNodes().isNotEmpty() }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

        // Back to small: one cell again.
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(FOLDER_CARD_TAG).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "f").performTouchInput { longClick() }
        rule.onNodeWithTag(FOLDER_SIZE_TAG_PREFIX + FolderStyle.SMALL.name).performClick()
        rule.waitUntil(5_000) { graph.layout.layout.value?.item("f")?.folderStyle == FolderStyle.SMALL }
        assertEquals(Span.ONE, graph.layout.layout.value!!.item("f")!!.span)
    }

    private companion object {
        const val PAGE = "test-page"
    }
}
