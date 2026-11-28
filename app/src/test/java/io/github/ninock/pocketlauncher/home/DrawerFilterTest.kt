package io.github.ninock.pocketlauncher.home

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.apps.drawerApps
import io.github.ninock.pocketlauncher.core.drawer.DrawerTab
import io.github.ninock.pocketlauncher.core.drawer.drawerModel
import io.github.ninock.pocketlauncher.core.search.EnterAction
import io.github.ninock.pocketlauncher.core.search.enterAction
import io.github.ninock.pocketlauncher.core.search.searchApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The drawer's own filter (H1, spec §5.2), as the drawer runs it whatever "Search with" says: the tab showing, never a
 * hidden app, label overrides as the drawer shows them, and Enter's top match.
 */
class DrawerFilterTest {
    private fun app(pkg: String, label: String, work: Boolean = false) =
        AppEntry(AppKey(pkg, "$pkg.Main", if (work) 10L else 0L), label, if (work) ProfileKind.WORK else ProfileKind.PERSONAL, suspended = false)

    private val mail = app("com.example.mail", "Mail")
    private val maps = app("com.example.maps", "Maps")
    private val workMail = app("com.example.mail", "Mail", work = true)
    private val hiddenMail = app("com.example.mailbox", "Mailbox")
    private val renamed = app("com.example.post", "Post")

    private fun index(hidden: Set<String> = emptySet(), labels: Map<String, String> = emptyMap()) = SearchIndex(
        drawerModel(
            apps = drawerApps(listOf(mail, maps, workMail, hiddenMail, renamed), hidden, labels),
            hasWorkProfile = true,
            workPaused = false,
            labelOrder = naturalOrder(),
        ),
    )

    private fun SearchIndex.matches(query: String, tab: DrawerTab) = searchApps(query, forTab(tab), scope = tab).apps.map { it.item.key }

    @Test fun theFilter_searchesTheTabShowing_only() {
        val index = index()
        assertEquals(listOf(mail.key, hiddenMail.key), index.matches("mail", DrawerTab.ALL))
        assertEquals(listOf(workMail.key), index.matches("mail", DrawerTab.WORK))
        assertTrue("a work app isn't in the personal tab", workMail.key !in index.matches("mail", DrawerTab.ALL))
    }

    @Test fun aHiddenApp_isNeverFound_andALabelOverrideIs() {
        val index = index(hidden = setOf(hiddenMail.key.flatten()), labels = mapOf(renamed.key.flatten() to "Letters"))
        assertEquals(listOf(mail.key), index.matches("mail", DrawerTab.ALL))
        assertEquals(listOf(renamed.key), index.matches("letters", DrawerTab.ALL))
        assertTrue(index.matches("post", DrawerTab.ALL).isEmpty())
    }

    @Test fun enter_launchesTheTabsTopMatch_andNothingMatchingLaunchesNothing() {
        val index = index()
        val top = enterAction(searchApps("ma", index.forTab(DrawerTab.ALL), limit = 1), webAvailable = false)
        assertEquals(mail, (top as EnterAction.Launch).item)
        assertEquals(workMail, (enterAction(searchApps("ma", index.forTab(DrawerTab.WORK), limit = 1), webAvailable = false) as EnterAction.Launch).item)
        assertEquals(null, enterAction(searchApps("zzz", index.forTab(DrawerTab.ALL), limit = 1), webAvailable = false))
    }
}
