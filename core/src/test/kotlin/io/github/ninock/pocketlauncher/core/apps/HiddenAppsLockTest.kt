package io.github.ninock.pocketlauncher.core.apps

import io.github.ninock.pocketlauncher.core.apps.HiddenUnlock.Companion.RELOCK_AWAY_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenAppsLockTest {
    private val mail = AppEntry(AppKey("com.mail", "com.mail.Main", 0), "Mail", ProfileKind.PERSONAL, suspended = false)
    private val maps = AppEntry(AppKey("com.maps", "com.maps.Main", 0), "Maps", ProfileKind.PERSONAL, suspended = false)
    private val bank = AppEntry(AppKey("com.bank", "com.bank.Main", 0), "Bank", ProfileKind.PERSONAL, suspended = false)
    private val workMail = AppEntry(AppKey("com.mail", "com.mail.Main", 10), "Mail", ProfileKind.WORK, suspended = false)
    private val apps = listOf(mail, maps, bank, workMail)
    private val order = Comparator<String> { a, b -> a.compareTo(b, ignoreCase = true) }

    @Test fun hiddenApps_areTheOtherSideOfTheDrawer_withTheirLabels() {
        val hidden = setOf(mail.key.flatten(), workMail.key.flatten())
        val labels = mapOf(mail.key.flatten() to "  Post  ")
        assertEquals(listOf(mail.copy(label = "Post"), workMail), hiddenApps(apps, hidden, labels))
        assertEquals(listOf(maps, bank), drawerApps(apps, hidden, labels))
        assertEquals(emptyList<AppEntry>(), hiddenApps(apps, emptySet(), labels))
    }

    @Test fun lockOff_noContainer_whateverIsHidden() {
        val place = hiddenPlace(lockOn = false, unlocked = true, apps, setOf(mail.key.flatten()), emptyMap(), order)
        assertEquals(HiddenPlace.Absent, place)
    }

    @Test fun lockOn_closedUntilUnlocked_evenWithNothingHidden() {
        assertEquals(HiddenPlace.Locked, hiddenPlace(lockOn = true, unlocked = false, apps, setOf(mail.key.flatten()), emptyMap(), order))
        assertEquals(HiddenPlace.Locked, hiddenPlace(lockOn = true, unlocked = false, apps, emptySet(), emptyMap(), order))
    }

    @Test fun unlocked_listsTheHiddenApps_byLabel() {
        val hidden = setOf(mail.key.flatten(), bank.key.flatten(), workMail.key.flatten())
        val place = hiddenPlace(lockOn = true, unlocked = true, apps, hidden, emptyMap(), order)
        assertEquals(HiddenPlace.Open(listOf(bank, mail, workMail)), place)
        assertEquals(HiddenPlace.Open(emptyList()), hiddenPlace(lockOn = true, unlocked = true, apps, emptySet(), emptyMap(), order))
    }

    @Test fun withAScreenLock_everythingAsksFirst() {
        for (action in LockAction.entries) assertEquals(AuthRoute.AUTHENTICATE, authRoute(action, deviceSecure = true))
    }

    @Test fun withoutAScreenLock_onlyTurningOffGoesThrough() {
        assertEquals(AuthRoute.NEEDS_SCREEN_LOCK, authRoute(LockAction.TURN_ON, deviceSecure = false))
        assertEquals(AuthRoute.NEEDS_SCREEN_LOCK, authRoute(LockAction.UNLOCK, deviceSecure = false))
        assertEquals(AuthRoute.DIRECT, authRoute(LockAction.TURN_OFF, deviceSecure = false))
    }

    @Test fun startsLocked() {
        val session = HiddenUnlock()
        assertFalse(session.isOpenAt(0))
        assertNull(session.relocksAt())
    }

    @Test fun unlockedInView_staysOpen_untilLocked() {
        val session = HiddenUnlock().unlocked(now = 1_000, inView = true)
        assertTrue(session.isOpenAt(1_000 + 10 * RELOCK_AWAY_MS))
        assertNull(session.relocksAt())
        assertFalse(session.locked().isOpenAt(1_000))
    }

    @Test fun awayForLessThanAMinute_stillOpenOnReturn() {
        val away = HiddenUnlock().unlocked(now = 0, inView = true).left(now = 5_000)
        assertEquals(5_000 + RELOCK_AWAY_MS, away.relocksAt())
        assertTrue(away.isOpenAt(5_000 + RELOCK_AWAY_MS - 1))
        val back = away.returned(now = 5_000 + RELOCK_AWAY_MS - 1)
        assertEquals(HiddenUnlock(open = true), back)
        assertNull(back.relocksAt())
    }

    @Test fun awayForAMinute_locksBeforeTheReturn() {
        val away = HiddenUnlock().unlocked(now = 0, inView = true).left(now = 5_000)
        assertFalse(away.isOpenAt(5_000 + RELOCK_AWAY_MS))
        assertEquals(HiddenUnlock(), away.returned(now = 5_000 + RELOCK_AWAY_MS))
    }

    @Test fun timeAwayCountsFromTheFirstLeave() {
        val away = HiddenUnlock().unlocked(now = 0, inView = true).left(now = 5_000).left(now = 50_000)
        assertEquals(5_000 + RELOCK_AWAY_MS, away.relocksAt())
    }

    @Test fun unlockedWhileOutOfView_countsAsAwayAlready() {
        val session = HiddenUnlock().unlocked(now = 2_000, inView = false)
        assertEquals(2_000 + RELOCK_AWAY_MS, session.relocksAt())
        assertTrue(session.returned(now = 3_000).isOpenAt(3_000 + 10 * RELOCK_AWAY_MS))
    }

    @Test fun leavingOrReturningWhileLocked_changesNothing() {
        assertEquals(HiddenUnlock(), HiddenUnlock().left(now = 1_000))
        assertEquals(HiddenUnlock(), HiddenUnlock().returned(now = 1_000))
    }
}
