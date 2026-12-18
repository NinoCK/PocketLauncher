package io.github.ninock.pocketlauncher.panel

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.panel.FeedStatus
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.panel.DEFAULT_CARDS_PAGE_ID
import io.github.ninock.pocketlauncher.core.panel.DEFAULT_NEWS_PAGE_ID
import io.github.ninock.pocketlauncher.home.HOME_TILE_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.HomeActivity
import io.github.ninock.pocketlauncher.home.OwnerHomeGuard
import io.github.ninock.pocketlauncher.news.PocketNews
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.Setting
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * The left panel on the real home window (spec §5.4): a swipe right on the first page, or from the left edge of any
 * page, pulls it in; Back closes it; its pages (L20) are what Settings › Panel › Pages says, swiped between. The home
 * layout is a known two-page one, and the pages are set per test. Opening the panel can write its cards (a panel opened for the first time
 * gets its built-in cards, and the seeded flag is set); [OwnerHomeGuard] puts the owner's layout, panel cards and
 * settings (the pages and that flag included) back whatever happens. Nothing here writes a launch.
 */
class PanelTest {
    private val guard = OwnerHomeGuard()
    private val rule = createAndroidComposeRule<HomeActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    private val app = ApplicationProvider.getApplicationContext<PocketLauncherApp>()
    private val graph = app.graph

    @Before fun setUp() = runBlocking {
        withTimeout(15_000) {
            val apps = graph.catalog.state.first { it.loaded }.apps
                .filter { it.profile == ProfileKind.PERSONAL && !it.suspended && !it.archived }
                .distinctBy { it.key.packageName }
                .take(2)
            check(apps.size == 2) { "needs two installed apps" }
            graph.layout.geometry.first { it != null }
            val layout = Layout(
                listOf(Page("panel-p1", 0), Page("panel-p2", 1)),
                listOf(
                    LayoutItem("a", ItemKind.APP, Container.Page("panel-p1"), Cell(0, 0), target = ItemTarget.app(apps[0].key)),
                    LayoutItem("b", ItemKind.APP, Container.Page("panel-p2"), Cell(0, 0), target = ItemTarget.app(apps[1].key)),
                ),
            )
            check(graph.layout.reset(layout)) { "the test layout could not be stored" }
            check(graph.settings.set(Prefs.PanelPages, "+CARDS,-NEWS,-GOOGLE"))
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(HOME_TILE_TAG_PREFIX + "a").fetchSemanticsNodes().isNotEmpty() }
        showFirstPage()
    }

    private fun displayed(tag: String): Boolean = try {
        rule.onNodeWithTag(tag).assertIsDisplayed()
        true
    } catch (_: AssertionError) {
        false
    }

    private fun exists(tag: String): Boolean = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** The owner's default page may be another: page back (a swipe right off the edge pages, it doesn't open the panel). */
    private fun showFirstPage() {
        repeat(3) {
            if (displayed(HOME_TILE_TAG_PREFIX + "a")) return
            rule.onRoot().performTouchInput { swipe(Offset(width * 0.3f, centerY), Offset(width * 0.9f, centerY), durationMillis = 250) }
            rule.waitForIdle()
        }
        rule.waitUntil(5_000) { displayed(HOME_TILE_TAG_PREFIX + "a") }
    }

    private fun swipeRight(fromX: (Float) -> Float) {
        rule.onRoot().performTouchInput { swipe(Offset(fromX(width.toFloat()), centerY), Offset(width * 0.95f, centerY), durationMillis = 300) }
    }

    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

    private fun <T> set(setting: Setting<T>, value: T) = runBlocking { check(graph.settings.set(setting, value)) }

    @Test fun swipeRightOnTheFirstPage_opensThePanel_andBackClosesIt() {
        assertTrue("parked off-screen before", !displayed(PANEL_TAG))
        swipeRight { width -> width * 0.3f }
        rule.waitUntil(5_000) { displayed(PANEL_TAG) }
        rule.waitUntil(5_000) { exists(PANEL_CARDS_TAG) }
        back()
        rule.waitUntil(5_000) { !displayed(PANEL_TAG) }
        // Home is back, on the same page.
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "a").assertIsDisplayed()
    }

    @Test fun theLeftEdgeSwipe_opensThePanel_fromAnotherPage() {
        rule.onRoot().performTouchInput { swipe(Offset(width * 0.8f, centerY), Offset(width * 0.1f, centerY), durationMillis = 250) }
        rule.waitUntil(5_000) { displayed(HOME_TILE_TAG_PREFIX + "b") }
        // From the middle, a swipe right pages back; from the edge it opens the panel.
        swipeRight { 2f }
        rule.waitUntil(5_000) { displayed(PANEL_TAG) }
        back()
        rule.waitUntil(5_000) { !displayed(PANEL_TAG) }
        rule.onNodeWithTag(HOME_TILE_TAG_PREFIX + "b").assertIsDisplayed()
    }

    private fun swipeOnPanel(fromX: Float, toX: Float) {
        rule.onNodeWithTag(PANEL_TAG).performTouchInput { swipe(Offset(width * fromX, centerY), Offset(width * toX, centerY), durationMillis = 300) }
        rule.waitForIdle()
    }

    @Test fun thePagesSetting_choosesThePages_andASwipeMovesBetweenThem() {
        swipeRight { width -> width * 0.3f }
        rule.waitUntil(5_000) { displayed(PANEL_TAG) }
        // Cards alone: the cards, no indicator.
        rule.waitUntil(5_000) { exists(PANEL_CARDS_TAG) }
        assertTrue(!exists(PANEL_DOT_TAG_PREFIX + DEFAULT_CARDS_PAGE_ID) && !exists(PANEL_NEWS_TAG))
        // News alone: the News page (whatever PocketNews's state, the page says it).
        set(Prefs.PanelPages, "-CARDS,+NEWS,-GOOGLE")
        rule.waitUntil(5_000) { exists(PANEL_NEWS_TAG) && !exists(PANEL_CARDS_TAG) }
        assertTrue(!exists(PANEL_DOT_TAG_PREFIX + DEFAULT_NEWS_PAGE_ID))
        // Cards then News: two pages, unless PocketNews isn't installed at all (then the cards alone). Any installed
        // PocketNews counts, also one too old for the feed or without the permission.
        set(Prefs.PanelPages, "+CARDS,+NEWS,-GOOGLE")
        val pocketNewsInstalled = PocketNews.presence(app).status != FeedStatus.MISSING
        if (pocketNewsInstalled) {
            rule.waitUntil(5_000) { exists(PANEL_DOT_TAG_PREFIX + DEFAULT_NEWS_PAGE_ID) }
            rule.waitUntil(5_000) { displayed(PANEL_CARDS_TAG) }
            // A swipe right goes on to page 2, News; a swipe left comes back to the cards, and another closes the panel.
            swipeOnPanel(0.2f, 0.9f)
            rule.waitUntil(5_000) { displayed(PANEL_NEWS_TAG) && !displayed(PANEL_CARDS_TAG) }
            swipeOnPanel(0.9f, 0.2f)
            rule.waitUntil(5_000) { displayed(PANEL_CARDS_TAG) && displayed(PANEL_TAG) }
            swipeOnPanel(0.9f, 0.1f)
            rule.waitUntil(5_000) { !displayed(PANEL_TAG) }
            // It opens on page 1 again.
            swipeRight { width -> width * 0.3f }
            rule.waitUntil(5_000) { displayed(PANEL_CARDS_TAG) }
        } else {
            rule.waitUntil(5_000) { exists(PANEL_CARDS_TAG) && !exists(PANEL_DOT_TAG_PREFIX + DEFAULT_CARDS_PAGE_ID) }
            assertTrue("no News page without PocketNews", !exists(PANEL_NEWS_TAG))
        }
        // L21: two Cards pages, each its own dot; a swipe right goes on to the second.
        set(Prefs.PanelPages, "+CARDS:cards,+CARDS:c2,-GOOGLE")
        rule.waitUntil(5_000) { exists(PANEL_DOT_TAG_PREFIX + DEFAULT_CARDS_PAGE_ID) && exists(PANEL_DOT_TAG_PREFIX + "c2") }
        rule.waitUntil(5_000) { displayed(PANEL_PAGE_TAG_PREFIX + DEFAULT_CARDS_PAGE_ID) }
        swipeOnPanel(0.2f, 0.9f)
        rule.waitUntil(5_000) { displayed(PANEL_PAGE_TAG_PREFIX + "c2") }
        back()
        rule.waitUntil(5_000) { !displayed(PANEL_TAG) }
    }

    @Test fun aLongPressOnACard_entersEditMode_andBackLeavesItBeforeClosingThePanel() {
        swipeRight { width -> width * 0.3f }
        rule.waitUntil(5_000) { exists(PANEL_CARDS_TAG) }
        rule.waitUntil(5_000) { graph.layout.panel.value != null }
        val first = graph.layout.panel.value!!.firstOrNull { it.kind != PanelCardKind.WIDGET }
        assumeTrue("needs a built-in card in the panel", first != null)
        rule.waitUntil(5_000) { exists(PANEL_CARD_TAG_PREFIX + first!!.id) }
        rule.onNodeWithTag(PANEL_CARD_TAG_PREFIX + first!!.id).performTouchInput { longClick(Offset(width * 0.5f, 8f)) }
        rule.waitUntil(5_000) { exists(PANEL_EDIT_DONE_TAG) }
        rule.onNodeWithTag(PANEL_CARD_REMOVE_TAG_PREFIX + first.id).assertIsDisplayed()
        back()
        rule.waitUntil(5_000) { !exists(PANEL_EDIT_DONE_TAG) }
        assertTrue("the panel stays", displayed(PANEL_TAG))
        back()
        rule.waitUntil(5_000) { !displayed(PANEL_TAG) }
    }
}
