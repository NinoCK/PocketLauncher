package io.github.ninock.pocketlauncher.core.search

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutSearchTest {
    private fun shortcut(id: String, short: String, long: String? = null, pkg: String = "com.chat") = ShortcutEntry(
        packageName = pkg,
        id = id,
        userSerial = 0,
        shortLabel = short,
        longLabel = long,
        app = AppKey(pkg, "$pkg.Main", 0),
        profile = ProfileKind.PERSONAL,
    )

    private val index = ShortcutIndex(
        listOf(
            shortcut("new", "New message", "Write a new message"),
            shortcut("qr", "Scan QR code", pkg = "com.pay"),
            shortcut("home", "Home", "Navigate home", pkg = "com.maps"),
            shortcut("greek", "Νέο μήνυμα", pkg = "com.greek"),
        ),
    )

    private fun ids(query: String) = index.search(query).map { it.item.entry.id }

    @Test
    fun findsByShortLabelWithTheAppsMatching() {
        assertEquals(listOf("new"), ids("new mes"))
        assertEquals(listOf("qr"), ids("qr"))
        assertEquals(listOf("qr"), ids("SCAN"))
        assertEquals(listOf("new"), ids("nm"))
    }

    @Test
    fun findsByLongLabelAndShowsItAsTheTitle() {
        val hit = index.search("navigate").single()
        assertEquals("home", hit.item.entry.id)
        assertEquals("Navigate home", hit.item.text)
        assertEquals(listOf(0..7), hit.ranges)
    }

    @Test
    fun aShortcutIsListedOnceByItsBestMatch() {
        val hits = index.search("new")
        assertEquals(listOf("new"), hits.map { it.item.entry.id })
        assertEquals("New message", hits.single().item.text)
        assertEquals(MatchKind.PREFIX, hits.single().kind)
    }

    @Test
    fun ignoresAccentsAndFindsGreek() {
        assertEquals(listOf("greek"), ids("νεο"))
        assertEquals(listOf("greek"), ids("μηνυμα"))
    }

    @Test
    fun oneTypoFindsAShortcutWhenNothingMatchedBetter() {
        assertEquals(listOf("qr"), ids("scna"))
    }

    @Test
    fun aBlankQueryFindsNothing() {
        assertTrue(ids("").isEmpty())
        assertTrue(ids("  ").isEmpty())
    }

    @Test
    fun theLimitIsKept() {
        val many = ShortcutIndex((1..10).map { shortcut("s$it", "Scan $it") })
        assertEquals(SHORTCUT_RESULTS, many.search("scan").size)
        assertEquals(2, many.search("scan", limit = 2).size)
    }

    @Test
    fun aTypoShortcutIsDroppedWhenAnAppMatchedBetter() {
        val apps = AppIndex(listOf("Scanner"), { it }).search("scna", 5)
        // "scna" is a typo match for the app too: shortcuts keep theirs.
        assertEquals(listOf("qr"), matchShortcuts("scna", index, apps).map { it.item.entry.id })
        val exact = AppIndex(listOf("Scna"), { it }).search("scna", 5)
        assertTrue(matchShortcuts("scna", index, exact).isEmpty())
    }

    @Test
    fun searchAppsListsTheShortcutsUnderTheApps() {
        val apps = AppIndex(listOf("Scanner", "Camera"), { it })
        val results = searchApps("scan", apps, limit = 5, shortcuts = index)
        assertEquals(listOf("Scanner"), results.apps.map { it.item })
        assertEquals(listOf("qr"), results.shortcuts.map { it.item.entry.id })
        assertEquals(EnterAction.Launch("Scanner"), enterAction(results, webAvailable = true))
    }

    @Test
    fun withoutAnIndexThereAreNoShortcuts() {
        val results = searchApps("scan", AppIndex(listOf("Scanner"), { it }))
        assertTrue(results.shortcuts.isEmpty())
    }
}
