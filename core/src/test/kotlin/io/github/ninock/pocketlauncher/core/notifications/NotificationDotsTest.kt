package io.github.ninock.pocketlauncher.core.notifications

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.PackageUser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** L1: which notifications count, how an app's and a folder's dots add up, and what the menu lists. */
class NotificationDotsTest {
    private val mail = PackageUser("com.example.mail", 0)
    private val workMail = PackageUser("com.example.mail", 10)
    private val chat = PackageUser("com.example.chat", 0)

    private val mailApp = AppKey("com.example.mail", "com.example.mail.Inbox", 0)
    private val mailCompose = AppKey("com.example.mail", "com.example.mail.Compose", 0)
    private val workMailApp = AppKey("com.example.mail", "com.example.mail.Inbox", 10)
    private val chatApp = AppKey("com.example.chat", "com.example.chat.Main", 0)

    private fun notification(key: String, app: PackageUser, postedAt: Long = 0, number: Int = 0, badged: Boolean = true) =
        ActiveNotification(key, app, title = "Title $key", text = "Text $key", postedAt = postedAt, number = number, badged = badged)

    @Test fun countsForDots_onlyWaitingNotificationsWithSomethingToShow() {
        assertTrue(countsForDots(ongoing = false, foregroundService = false, groupSummary = false, title = "Anna", text = ""))
        assertTrue(countsForDots(ongoing = false, foregroundService = false, groupSummary = false, title = "", text = "See you"))
        assertFalse(countsForDots(ongoing = true, foregroundService = false, groupSummary = false, title = "Anna", text = "Hi"))
        assertFalse(countsForDots(ongoing = false, foregroundService = true, groupSummary = false, title = "Anna", text = "Hi"))
        assertFalse(countsForDots(ongoing = false, foregroundService = false, groupSummary = true, title = "Anna", text = "Hi"))
        assertFalse(countsForDots(ongoing = false, foregroundService = false, groupSummary = false, title = " ", text = ""))
    }

    @Test fun count_isEachNotificationsOwnNumber_orOne() {
        val board = NotificationBoard.of(listOf(notification("a", mail), notification("b", mail, number = 5), notification("c", chat)))
        assertEquals(6, board.count(mail))
        assertEquals(2, board.size(mail))
        assertEquals(1, board.count(chat))
        assertEquals(0, board.count(PackageUser("com.example.other", 0)))
    }

    @Test fun count_keepsProfilesApart() {
        val board = NotificationBoard.of(listOf(notification("a", mail), notification("b", workMail), notification("c", workMail)))
        assertEquals(1, board.count(mail))
        assertEquals(2, board.count(workMail))
    }

    @Test fun notBadged_isNeitherCountedNorListed() {
        val board = NotificationBoard.of(listOf(notification("a", mail), notification("b", mail, badged = false)))
        assertEquals(1, board.count(mail))
        assertEquals(listOf("a"), board.newest(mail, 3).map { it.key })
    }

    @Test fun newest_isNewestFirst_upToTheLimit() {
        val board = NotificationBoard.of((1..5).map { notification("n$it", mail, postedAt = it * 1000L) })
        assertEquals(listOf("n5", "n4", "n3"), board.newest(mail, 3).map { it.key })
        assertEquals(5, board.size(mail))
    }

    @Test fun with_addsOrReplacesByKey_without_removes() {
        val first = notification("a", mail, postedAt = 1)
        val board = NotificationBoard.EMPTY.with(first)
        assertEquals(1, board.count(mail))
        val updated = board.with(first.copy(number = 3, postedAt = 2))
        assertEquals(3, updated.count(mail))
        assertEquals(1, updated.size(mail))
        assertEquals(0, updated.without("a").count(mail))
        assertEquals(NotificationBoard.EMPTY, updated.without("a"))
    }

    @Test fun unchangedBoards_areTheSameBoard() {
        val first = notification("a", mail)
        val board = NotificationBoard.of(listOf(first))
        assertSame(board, board.with(first))
        assertSame(board, board.without("missing"))
        assertSame(board, board.withBadges { true })
        assertSame(board, board.withBadges { null })
        assertEquals(board, NotificationBoard.EMPTY.with(first))
        assertNotEquals(board, NotificationBoard.EMPTY)
    }

    @Test fun withBadges_followsTheRanking_andKeepsWhatItDoesntKnow() {
        val board = NotificationBoard.of(listOf(notification("a", mail), notification("b", mail), notification("c", chat, badged = false)))
        val ranked = board.withBadges { key ->
            when (key) {
                "a" -> false
                "c" -> true
                else -> null
            }
        }
        assertEquals(1, ranked.count(mail))
        assertEquals(listOf("b"), ranked.newest(mail, 3).map { it.key })
        assertEquals(1, ranked.count(chat))
    }

    @Test fun iconDot_followsTheMode() {
        assertEquals(IconDot.None, iconDot(DotMode.OFF, 4))
        assertEquals(IconDot.None, iconDot(DotMode.DOT, 0))
        assertEquals(IconDot.None, iconDot(DotMode.COUNT, 0))
        assertEquals(IconDot.Plain, iconDot(DotMode.DOT, 4))
        assertEquals(IconDot.Count(4), iconDot(DotMode.COUNT, 4))
    }

    @Test fun countLabel_staysShort() {
        assertEquals("1", IconDot.Count(1).label)
        assertEquals("99", IconDot.Count(99).label)
        assertEquals("99+", IconDot.Count(100).label)
        assertEquals("99+", IconDot.Count(2400).label)
    }

    @Test fun dotOf_addsAFoldersApps_eachPackageOnce() {
        val board = NotificationBoard.of(
            listOf(notification("a", mail, number = 2), notification("b", chat), notification("c", workMail)),
        )
        val dots = NotificationDots(DotMode.COUNT, board)
        assertEquals(IconDot.Count(2), dots.dotOf(listOf(mailApp)))
        // Two activities of one package are one app's notifications, counted once.
        assertEquals(IconDot.Count(2), dots.dotOf(listOf(mailApp, mailCompose)))
        assertEquals(IconDot.Count(3), dots.dotOf(listOf(mailApp, chatApp)))
        assertEquals(IconDot.Count(1), dots.dotOf(listOf(workMailApp)))
        assertEquals(IconDot.None, dots.dotOf(emptyList()))
        assertEquals(IconDot.Plain, dots.copy(mode = DotMode.DOT).dotOf(listOf(mailApp, chatApp)))
    }

    @Test fun dotsOff_showNothing_whateverTheBoardHolds() {
        val board = NotificationBoard.of(listOf(notification("a", mail)))
        val off = NotificationDots(DotMode.OFF, board)
        assertEquals(IconDot.None, off.dotOf(listOf(mailApp)))
        assertTrue(off.newest(mailApp, 3).isEmpty())
        assertEquals(0, off.size(mailApp))
        assertEquals(IconDot.None, NotificationDots.OFF.dotOf(listOf(mailApp)))
    }

    @Test fun menu_listsTheAppsOwnProfileOnly() {
        val board = NotificationBoard.of(listOf(notification("a", mail, postedAt = 1), notification("b", workMail, postedAt = 2)))
        val dots = NotificationDots(DotMode.DOT, board)
        assertEquals(listOf("a"), dots.newest(mailCompose, 3).map { it.key })
        assertEquals(listOf("b"), dots.newest(workMailApp, 3).map { it.key })
        assertEquals(1, dots.size(mailApp))
    }

    @Test fun size_ofAnAppWithNoNotifications_isZero_andItsMenuIsEmpty() {
        val board = NotificationBoard.of(listOf(notification("a", mail)))
        assertEquals(0, board.size(chat))
        assertEquals(emptyList<ActiveNotification>(), board.newest(chat, 3))
        assertEquals(0, NotificationBoard.EMPTY.size(mail))
        assertEquals(emptyList<ActiveNotification>(), board.newest(mail, 0))
    }

    @Test fun anApp_whoseOnlyNotificationsAreNotBadged_hasNoneAtAll() {
        val board = NotificationBoard.of(listOf(notification("a", mail, badged = false)))
        assertEquals(0, board.count(mail))
        assertEquals(0, board.size(mail))
        assertEquals(IconDot.None, NotificationDots(DotMode.COUNT, board).dotOf(listOf(mailApp)))
    }

    @Test fun aNumberBelowOne_countsAsOne() {
        assertEquals(1, notification("a", mail, number = 0).count)
        assertEquals(1, notification("a", mail, number = -3).count)
        assertEquals(1, notification("a", mail, number = 1).count)
        assertEquals(7, notification("a", mail, number = 7).count)
    }

    @Test fun twoBoardsWithTheSameNotifications_areEqual_howeverTheyWereBuilt_andNothingElseEqualsABoard() {
        val a = notification("a", mail)
        val b = notification("b", chat)
        val built = NotificationBoard.of(listOf(a, b))
        val posted = NotificationBoard.EMPTY.with(b).with(a)
        assertEquals(built, posted)
        assertEquals(built.hashCode(), posted.hashCode())
        assertNotEquals(built, NotificationBoard.of(listOf(a)))
        assertNotEquals(built, "board")
        assertNotEquals(built, null)
    }

    @Test fun repostingAKey_withADifferentBadge_replacesIt() {
        val first = notification("a", mail)
        val board = NotificationBoard.of(listOf(first)).with(first.copy(badged = false))
        assertEquals(0, board.count(mail))
        assertNotEquals(NotificationBoard.of(listOf(first)), board)
    }

    @Test fun withBadges_changesOnlyWhatTheRankingSaysDiffers() {
        val board = NotificationBoard.of(listOf(notification("a", mail), notification("b", mail, badged = false)))
        val same = board.withBadges { key -> key == "a" }
        assertSame(board, same)
        val flipped = board.withBadges { key -> key == "b" }
        assertEquals(listOf("b"), flipped.newest(mail, 5).map { it.key })
    }

    @Test fun countsForDots_aNotificationWithTextAloneOrTitleAlone_countsAndOngoingOneNeverDoes() {
        assertTrue(countsForDots(ongoing = false, foregroundService = false, groupSummary = false, title = "  ", text = "x"))
        assertFalse(countsForDots(ongoing = false, foregroundService = false, groupSummary = false, title = "", text = ""))
        assertFalse(countsForDots(ongoing = true, foregroundService = true, groupSummary = true, title = "t", text = "x"))
    }

    @Test fun theMenu_ofADotsCountMode_isTheSameAsOfDotMode() {
        val board = NotificationBoard.of(listOf(notification("a", mail, postedAt = 2), notification("b", mail, postedAt = 5)))
        listOf(DotMode.DOT, DotMode.COUNT).forEach { mode ->
            val dots = NotificationDots(mode, board)
            assertEquals(listOf("b", "a"), dots.newest(mailApp, 5).map { it.key })
            assertEquals(2, dots.size(mailApp))
        }
    }

    @Test fun aDotOfAnAppWithNothing_isNone_inEveryMode() {
        val dots = NotificationDots(DotMode.COUNT, NotificationBoard.of(listOf(notification("a", chat))))
        assertEquals(IconDot.None, dots.dotOf(listOf(mailApp)))
        assertEquals(IconDot.None, dots.copy(mode = DotMode.DOT).dotOf(listOf(mailApp)))
        assertEquals(IconDot.None, iconDot(DotMode.COUNT, -1))
    }
}
