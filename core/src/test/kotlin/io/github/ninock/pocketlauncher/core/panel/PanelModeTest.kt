package io.github.ninock.pocketlauncher.core.panel

import org.junit.Assert.assertEquals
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
}
