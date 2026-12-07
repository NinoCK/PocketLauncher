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

    @Test
    fun aBlankShortLabelIsNeverMatched_theLongLabelStillIs() {
        val only = ShortcutIndex(listOf(shortcut("a", "  ", "Compose a letter"), shortcut("b", "", "Compose a note")))
        // Equal matches rank the shorter label first.
        assertEquals(listOf("b", "a"), only.search("compose").map { it.item.entry.id })
        assertEquals(listOf("Compose a note", "Compose a letter"), only.search("compose").map { it.item.text })
    }

    @Test
    fun aBlankLongLabelAddsNothing() {
        val blank = ShortcutIndex(listOf(shortcut("a", "Scan", "   "), shortcut("b", "Other", null)))
        assertEquals(listOf("a"), blank.search("scan").map { it.item.entry.id })
        assertEquals(emptyList<String>(), blank.search("   ").map { it.item.entry.id })
    }

    @Test
    fun aShortcutWithNoUsableLabelCannotBeFound() {
        val none = ShortcutIndex(listOf(shortcut("a", "", ""), shortcut("b", " ", " ")))
        assertTrue(none.search("a").isEmpty())
        assertTrue(none.search("b").isEmpty())
    }

    @Test
    fun aLongLabelThatRepeatsTheShortOne_isTheSameHitNotASecondOne() {
        val same = ShortcutIndex(listOf(shortcut("a", "Scan code", "Scan code")))
        assertEquals(listOf("Scan code"), same.search("scan").map { it.item.text })
    }

    @Test
    fun twoLabelsOfOneShortcut_useUpOnlyOneOfTheLimit() {
        val both = ShortcutIndex(
            listOf(
                shortcut("a", "Scan one", "Scan the first one"),
                shortcut("b", "Scan two", "Scan the second one"),
                shortcut("c", "Scan three"),
            ),
        )
        assertEquals(listOf("a", "b"), both.search("scan", limit = 2).map { it.item.entry.id })
        assertEquals(listOf("a", "b", "c"), both.search("scan").map { it.item.entry.id })
    }

    @Test
    fun shortcutsOfTheSameAppAndProfile_butAnotherId_areDifferentShortcuts() {
        val two = ShortcutIndex(listOf(shortcut("one", "Scan"), shortcut("two", "Scan")))
        assertEquals(setOf("one", "two"), two.search("scan").map { it.item.entry.id }.toSet())
    }

    @Test
    fun theSameIdInAnotherProfile_isAnotherShortcut() {
        val personal = shortcut("scan", "Scan")
        val work = personal.copy(userSerial = 10, app = personal.app.copy(userSerial = 10), profile = ProfileKind.WORK)
        val hits = ShortcutIndex(listOf(personal, work)).search("scan")
        assertEquals(listOf(0L, 10L), hits.map { it.item.entry.userSerial }.sorted())
    }

    @Test
    fun anEmptyIndexFindsNothing() {
        assertTrue(ShortcutIndex(emptyList()).search("anything").isEmpty())
    }

    @Test
    fun withoutAnIndex_orWithoutAMatch_thereAreNoShortcutsToList() {
        assertTrue(matchShortcuts("scan", null, emptyList()).isEmpty())
        assertTrue(matchShortcuts("zzz", index, emptyList()).isEmpty())
    }

    @Test
    fun withNoAppMatching_aTypoShortcutIsKept() {
        assertEquals(listOf("qr"), matchShortcuts("scna", index, emptyList()).map { it.item.entry.id })
    }

    @Test
    fun aShortcutMatchedWell_isKeptWhetherTheAppsMatchedWellOrOnlyByATypo() {
        val betterApp = AppIndex(listOf("Scanner"), { it }).search("scan", 5)
        val typoApp = AppIndex(listOf("Sacn"), { it }).search("scan", 5)
        assertEquals(listOf(MatchKind.TYPO), typoApp.map { it.kind })
        assertEquals(listOf("qr"), matchShortcuts("scan", index, betterApp).map { it.item.entry.id })
        assertEquals(listOf("qr"), matchShortcuts("scan", index, typoApp).map { it.item.entry.id })
    }

    @Test
    fun theLimitOfMatchShortcuts_isTheIndexLimit() {
        val many = ShortcutIndex((1..10).map { shortcut("s$it", "Scan $it") })
        assertEquals(SHORTCUT_RESULTS, matchShortcuts("scan", many, emptyList()).size)
        assertEquals(3, matchShortcuts("scan", many, emptyList(), limit = 3).size)
    }
}
