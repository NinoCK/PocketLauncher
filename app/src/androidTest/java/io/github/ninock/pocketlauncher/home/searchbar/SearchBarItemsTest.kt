package io.github.ninock.pocketlauncher.home.searchbar

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItem
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItems
import io.github.ninock.pocketlauncher.home.HomeActivity
import io.github.ninock.pocketlauncher.home.OwnerHomeGuard
import io.github.ninock.pocketlauncher.home.SEARCH_PILL_TAG
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import java.util.Calendar

/**
 * The search bar's items on the real home window (batch I, change 8): turning Today's date on in the settings shows its
 * chip on the bar at once, and turning it off takes it away. Only the items and the bar's switch are changed;
 * [OwnerHomeGuard] puts the owner's settings back whatever happens. Weather stays off, so nothing goes to the network.
 */
class SearchBarItemsTest {
    private val guard = OwnerHomeGuard()
    private val rule = createAndroidComposeRule<HomeActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    private val graph = ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph
    private val date = SEARCH_BAR_ITEM_TAG_PREFIX + SearchBarItem.DATE.name

    private fun store(items: SearchBarItems) = runBlocking { check(graph.settings.set(Prefs.SearchBarItems, items.encode())) }

    private fun shows(tag: String): Boolean = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Before fun setUp() {
        runBlocking { check(graph.settings.set(Prefs.SearchPillVisible, true)) }
        // Nothing on the bar to begin with (voice search off too).
        store(SearchBarItems.DEFAULT.turned(SearchBarItem.VOICE, false))
        rule.waitUntil(10_000) { shows(SEARCH_PILL_TAG) }
    }

    @Test fun turningTheDateOn_showsItsChip_andOffTakesItAway() {
        rule.waitUntil(5_000) { !shows(date) }
        store(SearchBarItems.DEFAULT.turned(SearchBarItem.VOICE, false).turned(SearchBarItem.DATE, true))
        rule.waitUntil(5_000) { shows(date) }
        rule.onNodeWithTag(date).assertIsDisplayed()
        // It says today's date, and that a tap opens the calendar.
        val description = rule.onNodeWithTag(date).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString()
        val day = Calendar.getInstance().get(Calendar.DAY_OF_MONTH).toString()
        assertTrue("“$description” names day $day", day in description)
        store(SearchBarItems.DEFAULT.turned(SearchBarItem.VOICE, false))
        rule.waitUntil(5_000) { !shows(date) }
    }
}
