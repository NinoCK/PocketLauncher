package io.github.ninock.pocketlauncher.core.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelModeTest {
    @Test fun feedStatus_fromWhatTheLauncherCouldSee() {
        assertEquals(FeedStatus.MISSING, feedStatus(providerFound = false, permissionGranted = true, info = null))
        assertEquals(FeedStatus.MISSING, feedStatus(providerFound = false, permissionGranted = false, info = FeedInfo.Answered(1)))
        // Installed, but without the feed provider (a PocketNews before 1.3.0): too old, not missing.
        assertEquals(FeedStatus.TOO_OLD, feedStatus(providerFound = false, permissionGranted = false, info = null, packageInstalled = true))
        assertEquals(FeedStatus.TOO_OLD, feedStatus(providerFound = false, permissionGranted = true, info = null, packageInstalled = true))
        // With a provider, being installed changes nothing.
        assertEquals(FeedStatus.READY, feedStatus(providerFound = true, permissionGranted = true, info = FeedInfo.Answered(1), packageInstalled = true))
        // Found, but installed after the launcher: no permission, so `info` isn't even asked.
        assertEquals(FeedStatus.NO_PERMISSION, feedStatus(providerFound = true, permissionGranted = false, info = null))
        // Granted, yet the provider still refuses (a SecurityException): the same state, never a crash.
        assertEquals(FeedStatus.NO_PERMISSION, feedStatus(providerFound = true, permissionGranted = true, info = FeedInfo.Refused))
        // A provider that throws any other way reads as missing.
        assertEquals(FeedStatus.MISSING, feedStatus(providerFound = true, permissionGranted = true, info = FeedInfo.Failed))
        assertEquals(FeedStatus.MISSING, feedStatus(providerFound = true, permissionGranted = true, info = null))
        // No `info` (a null bundle reads as version 0), or a version below 1: too old.
        assertEquals(FeedStatus.TOO_OLD, feedStatus(providerFound = true, permissionGranted = true, info = FeedInfo.Answered(0)))
        assertEquals(FeedStatus.TOO_OLD, feedStatus(providerFound = true, permissionGranted = true, info = FeedInfo.Answered(-3)))
        assertEquals(FeedStatus.READY, feedStatus(providerFound = true, permissionGranted = true, info = FeedInfo.Answered(1)))
        // A later version only adds things.
        assertEquals(FeedStatus.READY, feedStatus(providerFound = true, permissionGranted = true, info = FeedInfo.Answered(4)))
        assertEquals(FeedStatus.TOO_OLD, feedStatus(providerFound = true, permissionGranted = true, info = FeedInfo.Answered(1), minVersion = 2))
    }

    @Test fun cards_canAlwaysBeChosen_newsModesOnlyWithAWorkingPocketNews() {
        val ready = panelModeChoices(FeedStatus.READY, GoogleFeedStatus.AVAILABLE)
        assertEquals(PanelMode.entries, ready.map { it.mode })
        assertTrue(ready.all { it.enabled && it.blockedBy == null })

        val expected = mapOf(
            FeedStatus.MISSING to ModeBlock.INSTALL_POCKETNEWS,
            FeedStatus.TOO_OLD to ModeBlock.UPDATE_POCKETNEWS,
            FeedStatus.NO_PERMISSION to ModeBlock.REINSTALL_LAUNCHER,
            null to ModeBlock.CHECKING,
        )
        for ((feed, block) in expected) {
            val choices = panelModeChoices(feed, GoogleFeedStatus.AVAILABLE).associateBy { it.mode }
            assertEquals("$feed: cards", ModeChoice(PanelMode.CARDS, enabled = true), choices.getValue(PanelMode.CARDS))
            assertEquals("$feed: news", ModeChoice(PanelMode.NEWS, enabled = false, blockedBy = block), choices.getValue(PanelMode.NEWS))
            assertEquals("$feed: both", ModeChoice(PanelMode.BOTH, enabled = false, blockedBy = block), choices.getValue(PanelMode.BOTH))
        }
    }

    @Test fun tabs_followTheMode_andBothWithoutPocketNewsIsJustTheCards() {
        FeedStatus.entries.forEach { feed ->
            assertEquals(listOf(PanelTab.CARDS), panelTabs(PanelMode.CARDS, feed))
            assertEquals("news only keeps its tab, which explains", listOf(PanelTab.NEWS), panelTabs(PanelMode.NEWS, feed))
        }
        assertEquals(listOf(PanelTab.CARDS, PanelTab.NEWS), panelTabs(PanelMode.BOTH, FeedStatus.READY))
        assertEquals(listOf(PanelTab.CARDS, PanelTab.NEWS), panelTabs(PanelMode.BOTH, FeedStatus.TOO_OLD))
        assertEquals(listOf(PanelTab.CARDS, PanelTab.NEWS), panelTabs(PanelMode.BOTH, FeedStatus.NO_PERMISSION))
        assertEquals("not checked yet: as installed", listOf(PanelTab.CARDS, PanelTab.NEWS), panelTabs(PanelMode.BOTH, null))
        assertEquals(listOf(PanelTab.CARDS), panelTabs(PanelMode.BOTH, FeedStatus.MISSING))
    }

    @Test fun google_canBeChosenOnlyWhenReachable_andSaysWhatIsMissing() {
        val expected = mapOf(
            GoogleFeedStatus.AVAILABLE to ModeChoice(PanelMode.GOOGLE, enabled = true),
            GoogleFeedStatus.NO_GOOGLE_APP to ModeChoice(PanelMode.GOOGLE, enabled = false, blockedBy = ModeBlock.INSTALL_GOOGLE_APP),
            GoogleFeedStatus.NO_BRIDGE to ModeChoice(PanelMode.GOOGLE, enabled = false, blockedBy = ModeBlock.INSTALL_FEED_BRIDGE),
            null to ModeChoice(PanelMode.GOOGLE, enabled = false, blockedBy = ModeBlock.CHECKING),
        )
        for ((google, choice) in expected) {
            assertEquals("$google", choice, panelModeChoices(FeedStatus.READY, google).single { it.mode == PanelMode.GOOGLE })
        }
        // Google's state never blocks the News modes, nor PocketNews's the Google one.
        val noNews = panelModeChoices(FeedStatus.MISSING, GoogleFeedStatus.NO_BRIDGE).associateBy { it.mode }
        assertEquals(ModeBlock.INSTALL_POCKETNEWS, noNews.getValue(PanelMode.NEWS).blockedBy)
        assertEquals(ModeBlock.INSTALL_FEED_BRIDGE, noNews.getValue(PanelMode.GOOGLE).blockedBy)
        assertTrue(panelModeChoices(FeedStatus.MISSING, GoogleFeedStatus.AVAILABLE).single { it.mode == PanelMode.GOOGLE }.enabled)
    }

    @Test fun panelTabs_google_fallsBackToCards() {
        (FeedStatus.entries + listOf(null)).forEach { feed ->
            assertEquals("$feed", listOf(PanelTab.CARDS), panelTabs(PanelMode.GOOGLE, feed))
        }
    }

    @Test fun anOldPocketNews_saysUpdate_andKeepsItsTabInBoth() {
        val old = feedStatus(providerFound = false, permissionGranted = false, info = null, packageInstalled = true)
        val choices = panelModeChoices(old, GoogleFeedStatus.AVAILABLE).associateBy { it.mode }
        assertEquals(ModeBlock.UPDATE_POCKETNEWS, choices.getValue(PanelMode.NEWS).blockedBy)
        assertEquals(ModeBlock.UPDATE_POCKETNEWS, choices.getValue(PanelMode.BOTH).blockedBy)
        assertEquals("the tab says Update PocketNews", listOf(PanelTab.CARDS, PanelTab.NEWS), panelTabs(PanelMode.BOTH, old))
    }

    private val release = "com.pocketnews.app"
    private val debug = "com.pocketnews.app.debug"

    @Test fun presence_keepsTheSameBuildsOwnVerdict() {
        val found = FeedSeen(FeedStatus.READY, release)
        // What its last info said holds: ready, or too old.
        val ready = FeedSeen(FeedStatus.READY, release, fromInfo = true)
        val tooOld = FeedSeen(FeedStatus.TOO_OLD, release, fromInfo = true)
        assertEquals(ready, mergePresence(ready, found, connected = false))
        assertEquals(tooOld, mergePresence(tooOld, found, connected = false))
        // While connected, the session's check counts, even "missing" (its provider threw).
        assertEquals(FeedSeen(FeedStatus.MISSING, release), mergePresence(FeedSeen(FeedStatus.MISSING, release), found, connected = true))
        assertEquals(FeedSeen(null, release), mergePresence(FeedSeen(null, release), found, connected = true))
    }

    @Test fun presence_resetsATooOldThatNoInfoGave_onceTheProviderIsThere() {
        // Too old because the installed build had no provider (presence's own verdict): now a permitted provider
        // resolves for that build, so the version is checked afresh, not kept.
        val noProviderThen = FeedSeen(FeedStatus.TOO_OLD, release, fromInfo = false)
        assertEquals(FeedSeen(null, release), mergePresence(noProviderThen, FeedSeen(FeedStatus.READY, release), connected = false))
        // Still no provider: it stays too old.
        assertEquals(noProviderThen, mergePresence(noProviderThen, FeedSeen(FeedStatus.TOO_OLD, release), connected = false))
    }

    @Test fun presence_makesTheVersionUnknown_forAnotherBuildOrAStaleVerdict() {
        val found = FeedSeen(FeedStatus.READY, debug)
        val unknown = FeedSeen(null, debug)
        // Another build than the one known.
        assertEquals(unknown, mergePresence(FeedSeen(FeedStatus.READY, release, fromInfo = true), found, connected = true))
        // Nothing known yet.
        assertEquals(unknown, mergePresence(FeedSeen(null, null), found, connected = false))
        // Missing or without permission before, found and permitted now (installed, or the launcher reinstalled).
        assertEquals(unknown, mergePresence(FeedSeen(FeedStatus.MISSING, debug), found, connected = false))
        assertEquals(unknown, mergePresence(FeedSeen(FeedStatus.NO_PERMISSION, debug), found, connected = false))
    }

    @Test fun presence_appliesWhatItFound_whenThatIsntReady() {
        val ready = FeedSeen(FeedStatus.READY, release, fromInfo = true)
        listOf(
            FeedSeen(FeedStatus.MISSING, null),
            FeedSeen(FeedStatus.TOO_OLD, release),
            FeedSeen(FeedStatus.NO_PERMISSION, release),
        ).forEach { found ->
            assertEquals(found, mergePresence(ready, found, connected = false))
            assertEquals("uninstalled while shown, too", found, mergePresence(ready, found, connected = true))
        }
    }

    @Test fun theLastTabUsed_isShownWhenItIsThere() {
        val both = listOf(PanelTab.CARDS, PanelTab.NEWS)
        assertEquals(PanelTab.NEWS, shownTab(both, PanelTab.NEWS))
        assertEquals(PanelTab.CARDS, shownTab(both, PanelTab.CARDS))
        assertEquals(PanelTab.CARDS, shownTab(listOf(PanelTab.CARDS), PanelTab.NEWS))
        assertEquals(PanelTab.NEWS, shownTab(listOf(PanelTab.NEWS), PanelTab.CARDS))
    }
}
