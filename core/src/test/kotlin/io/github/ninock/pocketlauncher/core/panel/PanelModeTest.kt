package io.github.ninock.pocketlauncher.core.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelModeTest {
    @Test fun feedStatus_fromWhatTheLauncherCouldSee() {
        assertEquals(FeedStatus.MISSING, feedStatus(providerFound = false, permissionGranted = true, info = null))
        assertEquals(FeedStatus.MISSING, feedStatus(providerFound = false, permissionGranted = false, info = FeedInfo.Answered(1)))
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
        val ready = panelModeChoices(FeedStatus.READY)
        assertEquals(PanelMode.entries, ready.map { it.mode })
        assertTrue(ready.all { it.enabled && it.blockedBy == null })

        val expected = mapOf(
            FeedStatus.MISSING to ModeBlock.INSTALL_POCKETNEWS,
            FeedStatus.TOO_OLD to ModeBlock.UPDATE_POCKETNEWS,
            FeedStatus.NO_PERMISSION to ModeBlock.REINSTALL_LAUNCHER,
            null to ModeBlock.CHECKING,
        )
        for ((feed, block) in expected) {
            val choices = panelModeChoices(feed).associateBy { it.mode }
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

    @Test fun theLastTabUsed_isShownWhenItIsThere() {
        val both = listOf(PanelTab.CARDS, PanelTab.NEWS)
        assertEquals(PanelTab.NEWS, shownTab(both, PanelTab.NEWS))
        assertEquals(PanelTab.CARDS, shownTab(both, PanelTab.CARDS))
        assertEquals(PanelTab.CARDS, shownTab(listOf(PanelTab.CARDS), PanelTab.NEWS))
        assertEquals(PanelTab.NEWS, shownTab(listOf(PanelTab.NEWS), PanelTab.CARDS))
    }
}
