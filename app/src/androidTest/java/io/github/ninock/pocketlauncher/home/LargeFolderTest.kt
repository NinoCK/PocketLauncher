package io.github.ninock.pocketlauncher.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.lifecycle.ViewModelProvider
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
import io.github.ninock.pocketlauncher.home.folder.FOLDER_OVERFLOW_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.folder.FOLDER_SCREEN_GRID_TAG
import io.github.ninock.pocketlauncher.home.folder.FOLDER_SCREEN_TAG
import io.github.ninock.pocketlauncher.home.folder.FOLDER_TITLE_TAG
import io.github.ninock.pocketlauncher.home.folder.LARGE_FOLDER_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.FOLDER_SIZE_TAG_PREFIX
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
 * Big folders on the real home window: a known page with one folder of installed apps, small (whose size is changed
 * from its long-press menu) or already large. [OwnerHomeGuard] wraps every test, so the owner's layout and settings
 * always come back.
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
                .take(6)
            check(apps.size >= 3) { "needs three installed apps" }
            graph.layout.geometry.first { it != null }
        }
    }

    /** Stores a page holding folder "f" of [count] of the apps (m0, m1, …), of [style], at the top-left cell. */
    private fun storeFolder(count: Int, style: FolderStyle = FolderStyle.SMALL) = runBlocking {
        withTimeout(15_000) {
            val folder = LayoutItem("f", ItemKind.FOLDER, Container.Page(PAGE), Cell(0, 0), style.span, label = "Big", folderStyle = style)
            val members = apps.take(count).mapIndexed { rank, entry ->
                LayoutItem("m$rank", ItemKind.APP, Container.Folder("f"), rank = rank, target = ItemTarget.app(entry.key))
            }
            check(graph.layout.reset(Layout(listOf(Page(PAGE, 0)), listOf(folder) + members))) { "the test layout could not be stored" }
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(HOME_TILE_TAG_PREFIX + "f").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun shown(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun bounds(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    /** App [id]'s tile in the full-screen folder's grid (its first apps are tiles of the card on home too). */
    private fun screenTile(id: String) =
        rule.onNode(hasTestTag(HOME_TILE_TAG_PREFIX + id) and hasAnyAncestor(hasTestTag(FOLDER_SCREEN_TAG))).fetchSemanticsNode().boundsInRoot

    /** Opens folder "f" full screen from its overflow slot, and waits until its apps have landed. */
    private fun openFullScreen() {
        rule.onNodeWithTag(FOLDER_OVERFLOW_TAG_PREFIX + "f").performClick()
        rule.waitUntil(5_000) { shown(FOLDER_SCREEN_TAG) }
        rule.waitForIdle()
    }

    /** Taps the full-screen folder at [at] (root pixels): it closes. */
    private fun tapClosesIt(at: Offset) {
        val screen = bounds(FOLDER_SCREEN_TAG)
        rule.onNodeWithTag(FOLDER_SCREEN_TAG).performTouchInput { click(at - screen.topLeft) }
        rule.waitUntil(5_000) { !shown(FOLDER_SCREEN_TAG) }
    }

    @Test fun large4_fromTheEditModeMenu_makesTheFolderTwoByTwo_threeAppsInSlots_andTheMiniGridLast() {
        val count = minOf(apps.size, 4)
        storeFolder(count)
        // Edit mode: a long press on empty space, far from the folder in the top-left cell.
        rule.onNodeWithTag(HOME_PAGE_TAG_PREFIX + PAGE).performTouchInput { longClick(Offset(width * 0.9f, height * 0.8f)) }
        rule.onNodeWithTag(EDIT_BAR_TAG).assertIsDisplayed()
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "f").performTouchInput { longClick() }
        rule.onNodeWithTag(MENU_TAG).assertIsDisplayed()
        rule.onNodeWithTag(FOLDER_SIZE_TAG_PREFIX + FolderStyle.LARGE_4.name).assertIsDisplayed().performClick()

        // Stored through the one writer: the folder's style and span change together.
        rule.waitUntil(5_000) { graph.layout.layout.value?.item("f")?.folderStyle == FolderStyle.LARGE_4 }
        assertEquals(Span(2, 2), graph.layout.layout.value!!.item("f")!!.span)
        assertEquals("its apps stay in it", count, graph.layout.layout.value!!.folderMembers("f").size)

        // On screen: a card two cells wide, its first three apps in slots of their own, and the last slot always the
        // mini grid (K1), never an app, even when all four would fit.
        rule.waitUntil(5_000) { shown(LARGE_FOLDER_TAG_PREFIX + "f") }
        for (i in 0 until minOf(count, 3)) rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "m$i").assertIsDisplayed()
        for (i in 3 until count) assertTrue("m$i is only in the mini grid", !shown(HOME_TILE_TAG_PREFIX + "m$i"))
        rule.onNodeWithTag(FOLDER_OVERFLOW_TAG_PREFIX + "f").assertIsDisplayed()
        val columns = graph.layout.geometry.value!!.grid.columns
        val cell = rule.onNodeWithTag(HOME_PAGE_TAG_PREFIX + PAGE).fetchSemanticsNode().boundsInRoot.width / columns
        val folder = rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "f").fetchSemanticsNode().boundsInRoot.width
        assertEquals("the folder takes two columns", 2f, folder / cell, 0.1f)
    }

    @Test fun large9_fromTheNormalMenu_andATapAroundItsApps_opensItFullScreen() {
        storeFolder(minOf(apps.size, 4))
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "f").performTouchInput { longClick() }
        rule.onNodeWithTag(FOLDER_SIZE_TAG_PREFIX + FolderStyle.LARGE_9.name).assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { shown(LARGE_FOLDER_TAG_PREFIX + "f") }
        assertEquals(FolderStyle.LARGE_9, graph.layout.layout.value!!.item("f")!!.folderStyle)
        // A 3×3 grid shows eight apps in slots of their own (all of these), and the mini grid last.
        for (i in 0 until minOf(apps.size, 4)) rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "m$i").assertIsDisplayed()
        rule.onNodeWithTag(FOLDER_OVERFLOW_TAG_PREFIX + "f").assertIsDisplayed()

        // A long press on an app inside it is that app's menu.
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "m0").performTouchInput { longClick() }
        rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + "info").assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { !shown(MENU_TAG) }

        // A tap on the card's bottom-right slot (the mini grid) opens the folder full screen, never the small card.
        rule.onNodeWithTag(LARGE_FOLDER_TAG_PREFIX + "f").performTouchInput { click(Offset(width * 0.85f, height * 0.85f)) }
        rule.waitUntil(5_000) { shown(FOLDER_SCREEN_TAG) }
        assertTrue("not the pop-up card", !shown(FOLDER_CARD_TAG))
        // Back closes it, back into its card.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { !shown(FOLDER_SCREEN_TAG) }

        // Back to small: one cell again, and a tap opens the small card as before.
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "f").performTouchInput { longClick() }
        rule.onNodeWithTag(FOLDER_SIZE_TAG_PREFIX + FolderStyle.SMALL.name).performClick()
        rule.waitUntil(5_000) { graph.layout.layout.value?.item("f")?.folderStyle == FolderStyle.SMALL }
        assertEquals(Span.ONE, graph.layout.layout.value!!.item("f")!!.span)
        rule.waitUntil(5_000) { !shown(MENU_TAG) && !shown(LARGE_FOLDER_TAG_PREFIX + "f") }
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "f").performClick()
        rule.waitUntil(5_000) { shown(FOLDER_CARD_TAG) }
        assertTrue(!shown(FOLDER_SCREEN_TAG))
    }

    @Test fun theOverflowSlot_showsTheRest_andATapOpensTheFolderFullScreen_withEveryApp() {
        check(apps.size >= 5) { "needs five installed apps, so a Large · 4 folder overflows" }
        storeFolder(apps.size, FolderStyle.LARGE_4)
        rule.waitUntil(5_000) { shown(LARGE_FOLDER_TAG_PREFIX + "f") }
        // Three apps of their own, and the last slot standing for the rest: those are not tiles on home.
        for (i in 0 until 3) rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "m$i").assertIsDisplayed()
        for (i in 3 until apps.size) assertTrue("m$i is only in the overflow slot", !shown(HOME_TILE_TAG_PREFIX + "m$i"))
        rule.onNodeWithTag(FOLDER_OVERFLOW_TAG_PREFIX + "f").assertIsDisplayed()

        // A tap on it opens the folder full screen (no app launches: home is still here), every app with its own tile.
        rule.onNodeWithTag(FOLDER_OVERFLOW_TAG_PREFIX + "f").performClick()
        rule.waitUntil(5_000) { shown(FOLDER_SCREEN_TAG) }
        rule.onNodeWithTag(FOLDER_SCREEN_TAG).assertIsDisplayed()
        assertTrue("not the pop-up card", !shown(FOLDER_CARD_TAG))
        for (i in apps.indices) rule.waitUntil(5_000) { shown(HOME_TILE_TAG_PREFIX + "m$i") }

        // Its apps sit three across, below the name, low on the screen (J1, the owner's reference).
        val name = bounds(FOLDER_TITLE_TAG)
        val first = screenTile("m0")
        val fourth = screenTile("m3")
        assertTrue("the second row is below the first", fourth.top > first.bottom)
        assertEquals("three across: the fourth app starts the second row", first.center.x, fourth.center.x, 2f)
        assertTrue("the grid is below the name", first.top > name.bottom)
        assertTrue("the grid is in the lower part of the screen", first.top > bounds(FOLDER_SCREEN_TAG).height * 0.3f)

        // Back puts it back into its card.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { !shown(FOLDER_SCREEN_TAG) }

        // A pull down closes it too.
        rule.onNodeWithTag(FOLDER_OVERFLOW_TAG_PREFIX + "f").performClick()
        rule.waitUntil(5_000) { shown(FOLDER_SCREEN_TAG) }
        rule.waitForIdle()
        rule.onNodeWithTag(FOLDER_SCREEN_TAG).performTouchInput { swipeDown(startY = height * 0.3f, endY = height * 0.9f, durationMillis = 250) }
        rule.waitUntil(5_000) { !shown(FOLDER_SCREEN_TAG) }
    }

    /**
     * The owner's rule (J1): a tap on any empty space of the full-screen folder closes it, above the name, between and
     * around the icons (their cells' padding too), and below the grid; a tap on the name never does (it renames, or
     * does nothing while home is locked).
     */
    @Test fun fullScreen_aTapOnEmptySpaceClosesIt_aboveTheName_besideAndBetweenTheIcons_andBelowTheGrid_butNotOnTheName() {
        check(apps.size >= 5) { "needs five installed apps, so a Large · 4 folder overflows" }
        storeFolder(apps.size, FolderStyle.LARGE_4)
        rule.waitUntil(5_000) { shown(LARGE_FOLDER_TAG_PREFIX + "f") }
        val dp = rule.density.density

        // Above the name.
        openFullScreen()
        val name = bounds(FOLDER_TITLE_TAG)
        tapClosesIt(Offset(name.center.x, name.top / 2f))

        // Between two icons of a row: the gap between their cells.
        openFullScreen()
        val first = screenTile("m0")
        val second = screenTile("m1")
        assertTrue("a gap between the icons", second.left - first.right > 8 * dp)
        tapClosesIt(Offset((first.right + second.left) / 2f, first.top + 8 * dp))

        // Beside an icon, inside its own cell, level with it.
        openFullScreen()
        val icon = screenTile("m1")
        tapClosesIt(Offset(icon.left - 4 * dp, icon.top + 8 * dp))

        // Just above an icon, inside its cell.
        openFullScreen()
        val lower = screenTile("m4")
        tapClosesIt(Offset(lower.center.x, lower.top - 4 * dp))

        // Below the grid.
        openFullScreen()
        val grid = bounds(FOLDER_SCREEN_GRID_TAG)
        val screen = bounds(FOLDER_SCREEN_TAG)
        assertTrue("room below the grid", screen.bottom - grid.bottom > 16 * dp)
        tapClosesIt(Offset(screen.center.x, (grid.bottom + screen.bottom) / 2f))

        // On the name: it turns into the rename field, and the folder stays open.
        openFullScreen()
        rule.onNodeWithTag(FOLDER_TITLE_TAG).performClick()
        rule.waitForIdle()
        assertTrue("the name keeps its tap", shown(FOLDER_SCREEN_TAG))
        rule.onNodeWithTag(FOLDER_TITLE_TAG).assert(hasSetTextAction())
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { !shown(FOLDER_SCREEN_TAG) }

        // Locked: the name can't rename, and a tap on it still doesn't close the folder.
        runBlocking { withTimeout(5_000) { check(graph.settings.set(Prefs.LockHome, true)) { "the lock could not be turned on" } } }
        val vm = rule.runOnUiThread { ViewModelProvider(rule.activity)[HomeViewModel::class.java] }
        rule.waitUntil(5_000) { vm.homeLocked.value == true }
        openFullScreen()
        rule.onNodeWithTag(FOLDER_TITLE_TAG).performClick()
        rule.waitForIdle()
        assertTrue("locked, the name still keeps its tap", shown(FOLDER_SCREEN_TAG))
        rule.onNodeWithTag(FOLDER_TITLE_TAG).assert(!hasSetTextAction())
        // Empty space still closes it.
        tapClosesIt(Offset(bounds(FOLDER_SCREEN_TAG).center.x, bounds(FOLDER_TITLE_TAG).top / 2f))
    }

    private companion object {
        const val PAGE = "test-page"
    }
}
