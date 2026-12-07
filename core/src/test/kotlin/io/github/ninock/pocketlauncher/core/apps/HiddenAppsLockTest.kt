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

    @Test fun hiddenApps_aBlankOverrideKeepsTheAppsOwnLabel_anotherAppsOverrideIsNotUsed() {
        val hidden = setOf(mail.key.flatten(), maps.key.flatten(), bank.key.flatten(), workMail.key.flatten())
        val labels = mapOf(
            mail.key.flatten() to "   ",
            maps.key.flatten() to "",
            bank.key.flatten() to "\t Vault \n",
            "com.other/com.other.Main#0" to "Not here",
        )
        assertEquals(listOf(mail, maps, bank.copy(label = "Vault"), workMail), hiddenApps(apps, hidden, labels))
    }

    @Test fun hiddenApps_keepTheOrderOfTheApps_andIgnoreHiddenKeysThatAreNotInstalled() {
        val hidden = setOf(bank.key.flatten(), mail.key.flatten(), "com.gone/com.gone.Main#0")
        assertEquals(listOf(mail, bank), hiddenApps(apps, hidden, emptyMap()))
        assertEquals(emptyList<AppEntry>(), hiddenApps(emptyList(), hidden, emptyMap()))
        assertEquals("the same package in the other profile isn't hidden", listOf(mail), hiddenApps(apps, setOf(mail.key.flatten()), emptyMap()))
    }

    @Test fun unlocked_sortsByTheLabelOverride_thenByKeyForTheSameLabel() {
        val hidden = setOf(mail.key.flatten(), maps.key.flatten(), workMail.key.flatten())
        // "Mail" in both profiles: the personal one (serial 0) comes first; the override moves Maps to the front.
        val labels = mapOf(maps.key.flatten() to "Atlas")
        val place = hiddenPlace(lockOn = true, unlocked = true, apps, hidden, labels, order) as HiddenPlace.Open
        assertEquals(listOf("Atlas", "Mail", "Mail"), place.apps.map { it.label })
        assertEquals(listOf(0L, 10L), place.apps.filter { it.label == "Mail" }.map { it.key.userSerial })
    }

    @Test fun lockOff_isAbsent_whetherOrNotUnlocked() {
        assertEquals(HiddenPlace.Absent, hiddenPlace(lockOn = false, unlocked = false, apps, emptySet(), emptyMap(), order))
        assertEquals(HiddenPlace.Absent, hiddenPlace(lockOn = false, unlocked = true, apps, emptySet(), emptyMap(), order))
    }

    @Test fun byLabel_ordersByLabel_thenPackage_thenActivity_thenProfile() {
        fun entry(label: String, pkg: String, activity: String, serial: Long) =
            AppEntry(AppKey(pkg, activity, serial), label, ProfileKind.PERSONAL, suspended = false)
        val sorted = listOf(
            entry("B", "a", "x", 0),
            entry("A", "z", "x", 0),
            entry("A", "b", "y", 0),
            entry("A", "b", "x", 10),
            entry("A", "b", "x", 0),
        ).sortedWith(byLabel(order))
        assertEquals(
            listOf("A/b/x/0", "A/b/x/10", "A/b/y/0", "A/z/x/0", "B/a/x/0"),
            sorted.map { "${it.label}/${it.key.packageName}/${it.key.activityName}/${it.key.userSerial}" },
        )
    }

    @Test fun aFreshUnlockInViewHasNoRelockTime_andOneOutOfViewHasThatMinute() {
        assertNull(HiddenUnlock().unlocked(now = 500, inView = true).relocksAt())
        assertEquals(500 + RELOCK_AWAY_MS, HiddenUnlock().unlocked(now = 500, inView = false).relocksAt())
        assertEquals("a minute", 60_000L, RELOCK_AWAY_MS)
    }

    @Test fun relockingTime_isTheExactEdge_oneMillisecondBeforeIsOpen_atItIsLocked() {
        val away = HiddenUnlock().unlocked(now = 0, inView = true).left(now = 10_000)
        val relock = away.relocksAt()!!
        assertTrue(away.isOpenAt(relock - 1))
        assertFalse(away.isOpenAt(relock))
        assertFalse(away.isOpenAt(relock + 1))
        // Coming back at the edge finds it locked; one millisecond earlier it is still open, and counts as in view again.
        assertEquals(HiddenUnlock(), away.returned(relock))
        assertEquals(HiddenUnlock(open = true), away.returned(relock - 1))
        // A clock that stepped back (now before the time it left) leaves it open rather than locking by mistake.
        assertTrue(away.isOpenAt(5_000))
    }

    @Test fun lockingWhileAway_clearsTheTimerToo() {
        val locked = HiddenUnlock().unlocked(now = 0, inView = true).left(now = 1_000).locked()
        assertEquals(HiddenUnlock(), locked)
        assertNull(locked.relocksAt())
        assertFalse(locked.isOpenAt(1_001))
    }

    @Test fun anUnlockWhileLockedAndAway_thenReturning_restartsInView() {
        val session = HiddenUnlock().left(now = 100).unlocked(now = 200, inView = true)
        assertEquals(HiddenUnlock(open = true), session)
        assertTrue(session.isOpenAt(200 + 10 * RELOCK_AWAY_MS))
    }

    @Test fun leaving_whenAlreadyAway_keepsTheFirstTime_andLeavingWhileOpenInViewStartsIt() {
        val inView = HiddenUnlock(open = true)
        val gone = inView.left(now = 7)
        assertEquals(HiddenUnlock(open = true, awaySince = 7), gone)
        assertEquals(gone, gone.left(now = 9))
    }

    @Test fun returning_toAnOpenSessionThatWasNeverAway_changesNothing() {
        val inView = HiddenUnlock(open = true)
        assertEquals(inView, inView.returned(now = 1_000_000))
    }
}
