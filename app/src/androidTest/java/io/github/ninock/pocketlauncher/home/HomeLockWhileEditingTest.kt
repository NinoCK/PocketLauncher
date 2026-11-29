package io.github.ninock.pocketlauncher.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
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
import io.github.ninock.pocketlauncher.home.edit.ADD_PAGE_TAG
import io.github.ninock.pocketlauncher.home.edit.EDIT_BAR_TAG
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * I fix wave (review I-1): the home screen lock turned on while edit mode is open (edit mode's Settings, Lock home
 * screen, Back) closes edit mode, and its add-page slot writes nothing any more. On the real home window with a known
 * layout, inside [OwnerHomeGuard], which turns the lock off before the test and gives the owner's own setting back.
 */
class HomeLockWhileEditingTest {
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
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(HOME_TILE_TAG_PREFIX + "b").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun app(id: String, entry: AppEntry, x: Int) =
        LayoutItem(id, ItemKind.APP, Container.Page("test-page"), Cell(x, 0), target = ItemTarget.app(entry.key))

    @Test fun lockingWhileEditing_closesEditMode_andAddPageDoesNothing() {
        val vm = rule.runOnUiThread { ViewModelProvider(rule.activity)[HomeViewModel::class.java] }
        rule.onNodeWithTag(HOME_PAGE_TAG_PREFIX + "test-page").performTouchInput { longClick(Offset(width * 0.9f, height * 0.8f)) }
        rule.onNodeWithTag(EDIT_BAR_TAG).assertIsDisplayed()
        // The add-page slot follows the last page in edit mode; keep its button's own click to press it later.
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(ADD_PAGE_TAG).fetchSemanticsNodes().isNotEmpty() }
        val addPage = rule.onNodeWithTag(ADD_PAGE_TAG).fetchSemanticsNode().config[SemanticsActions.OnClick].action
        assertNotNull("the add-page button can be pressed", addPage)
        val before = graph.layout.layout.value

        // The lock is turned on (from Settings, in real use) while edit mode is still open.
        check(runBlocking { graph.settings.set(Prefs.LockHome, true) }) { "the lock could not be turned on" }
        rule.waitUntil(5_000) { vm.homeLocked.value == true }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(EDIT_BAR_TAG).fetchSemanticsNodes().isEmpty() }

        // Add page, pressed now, is refused: no page is added, and home says it is locked.
        rule.runOnUiThread { addPage!!.invoke() }
        rule.waitForIdle()
        val locked = rule.activity.getString(R.string.home_locked)
        rule.waitUntil(5_000) { rule.onAllNodesWithText(locked).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("no page was added", before?.pages, graph.layout.layout.value?.pages)
        assertEquals("the layout is as it was", before, graph.layout.layout.value)
    }
}
