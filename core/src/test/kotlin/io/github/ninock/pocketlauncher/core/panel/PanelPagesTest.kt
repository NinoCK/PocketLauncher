package io.github.ninock.pocketlauncher.core.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelPagesTest {
    private val cards = PanelPageEntry(DEFAULT_CARDS_PAGE_ID, PanelPage.CARDS)
    private val news = PanelPageEntry(DEFAULT_NEWS_PAGE_ID, PanelPage.NEWS)
    private val cards2 = PanelPageEntry("c2", PanelPage.CARDS)

    @Test fun decode_nothingStored_isTheDefaultOrTheOldMode() {
        assertEquals(PanelPages.DEFAULT, PanelPages.decode(null))
        assertEquals(PanelPages.DEFAULT, PanelPages.decode(""))
        assertEquals(listOf(cards, news), PanelPages.DEFAULT.pages)
        assertFalse(PanelPages.DEFAULT.google)
        assertEquals(listOf(cards), PanelPages.decode(null, PanelMode.CARDS).pages)
        assertEquals(listOf(news), PanelPages.decode(null, PanelMode.NEWS).pages)
        assertEquals(listOf(cards, news), PanelPages.decode(null, PanelMode.BOTH).pages)
        assertEquals(PanelPages(emptyList(), google = true), PanelPages.decode(null, PanelMode.GOOGLE))
        // Something stored wins over the old mode.
        assertEquals(PanelPages(listOf(news), google = true), PanelPages.decode("+NEWS,-CARDS,+GOOGLE", PanelMode.CARDS))
    }

    @Test fun decode_readsTheOldPagesString_offPagesDropped() {
        assertEquals(PanelPages(listOf(news, cards), google = false), PanelPages.decode("+NEWS,+CARDS,-GOOGLE"))
        assertEquals(PanelPages(listOf(cards), google = true), PanelPages.decode("+CARDS,-NEWS,+GOOGLE"))
        assertEquals("nothing on: the Cards come back", PanelPages(listOf(cards), google = false), PanelPages.decode("-CARDS,-NEWS,-GOOGLE"))
        assertEquals("Google anywhere is still last", PanelPages(listOf(cards), google = true), PanelPages.decode("+GOOGLE,+CARDS,-NEWS"))
    }

    @Test fun encode_roundTrips_manyPagesOfAKind() {
        val pages = PanelPages.DEFAULT.added(PanelPage.CARDS, "c2").added(PanelPage.NEWS, "n2").withGoogle(true).moved("c2", -2)
        assertEquals(listOf("c2", "cards", "news", "n2"), pages.pages.map { it.id })
        assertEquals("+CARDS:c2,+CARDS:cards,+NEWS:news,+NEWS:n2,+GOOGLE", pages.encode())
        assertEquals(pages, PanelPages.decode(pages.encode()))
    }

    @Test fun decode_dropsWhatItCantUse() {
        assertEquals(
            PanelPages(listOf(news, cards), google = false),
            PanelPages.decode("+NEWS,+NEWS:news,+SOMETHING:x,x,+CARDS:cards,+CARDS:bad id,+CARDS:,+CARDS:google"),
        )
        val many = (1..20).joinToString(",") { "+CARDS:p$it" }
        assertEquals(MAX_PANEL_PAGES, PanelPages.decode(many).pages.size)
    }

    @Test fun added_afterTheOthers_neverATakenIdNorPastTheLimit() {
        val two = PanelPages.DEFAULT.added(PanelPage.CARDS, "c2")
        assertEquals(listOf(cards, news, cards2), two.pages)
        assertSame(two, two.added(PanelPage.NEWS, "c2"))
        assertSame(two, two.added(PanelPage.NEWS, GOOGLE_PAGE_ID))
        assertSame(two, two.added(PanelPage.NEWS, "no spaces"))
        var full = PanelPages.DEFAULT
        for (i in 1..20) full = full.added(PanelPage.CARDS, "p$i")
        assertEquals(MAX_PANEL_PAGES, full.pages.size)
        assertFalse(full.canAdd)
    }

    @Test fun removed_neverTheOnlyPage() {
        val one = PanelPages(listOf(cards), google = false)
        assertFalse(one.canRemove(DEFAULT_CARDS_PAGE_ID))
        assertSame(one, one.removed(DEFAULT_CARDS_PAGE_ID))
        val withGoogle = one.withGoogle(true)
        assertTrue("Google's Discover is a page too", withGoogle.canRemove(DEFAULT_CARDS_PAGE_ID))
        assertEquals(PanelPages(emptyList(), google = true), withGoogle.removed(DEFAULT_CARDS_PAGE_ID))
        assertFalse(PanelPages.DEFAULT.canRemove("nope"))
        assertEquals(listOf(news), PanelPages.DEFAULT.removed(DEFAULT_CARDS_PAGE_ID).pages)
    }

    @Test fun withGoogle_offOnlyWhileAnotherPageIsThere() {
        val alone = PanelPages(emptyList(), google = true)
        assertSame(alone, alone.withGoogle(false))
        assertTrue(PanelPages.DEFAULT.withGoogle(true).isOn(PanelPage.GOOGLE))
        assertFalse(PanelPages.DEFAULT.withGoogle(true).withGoogle(false).isOn(PanelPage.GOOGLE))
    }

    @Test fun moved_withinOurPages() {
        val pages = PanelPages.DEFAULT.added(PanelPage.CARDS, "c2")
        assertFalse(pages.canMove(DEFAULT_CARDS_PAGE_ID, -1))
        assertFalse(pages.canMove("c2", 1))
        assertFalse(pages.canMove("c2", 0))
        assertFalse(pages.canMove("nope", 1))
        assertEquals(listOf(cards, cards2, news), pages.moved("c2", -1).pages)
        assertEquals(listOf(news, cards2, cards), pages.moved(DEFAULT_CARDS_PAGE_ID, 2).pages)
        assertSame(pages, pages.moved(DEFAULT_CARDS_PAGE_ID, -1))
    }

    @Test fun numberOf_onlyWhenSeveralShareAKind() {
        val pages = PanelPages.DEFAULT.added(PanelPage.CARDS, "c2")
        assertEquals(1, pages.numberOf(DEFAULT_CARDS_PAGE_ID))
        assertEquals(2, pages.numberOf("c2"))
        assertNull(pages.numberOf(DEFAULT_NEWS_PAGE_ID))
        assertNull(pages.numberOf("nope"))
        assertEquals(listOf(DEFAULT_CARDS_PAGE_ID, "c2"), pages.cardPageIds)
    }

    @Test fun panelStack_googleAsOverlayOrAsItsOwnPage() {
        val all = PanelPages(listOf(news, cards), google = true)
        assertEquals(PanelStack(listOf(news, cards), google = true), panelStack(all, FeedStatus.READY, GoogleReach.OVERLAY))
        assertEquals(PanelStack(listOf(news, cards, GOOGLE_PAGE), google = false), panelStack(all, FeedStatus.READY, GoogleReach.SCREEN))
        assertEquals(PanelStack(listOf(news, cards), google = false), panelStack(all, FeedStatus.READY, GoogleReach.NONE))
        val off = PanelPages(listOf(cards), google = false)
        assertEquals("not asked for", PanelStack(listOf(cards), google = false), panelStack(off, null, GoogleReach.OVERLAY))
    }

    @Test fun panelStack_newsLeftOutWhilePocketNewsIsMissing_andACardsPageIsThere() {
        val pages = PanelPages.DEFAULT.added(PanelPage.NEWS, "n2")
        assertEquals(listOf(cards), panelStack(pages, FeedStatus.MISSING, GoogleReach.NONE).pages)
        assertEquals("too old: the page says Update", pages.pages, panelStack(pages, FeedStatus.TOO_OLD, GoogleReach.NONE).pages)
        assertEquals(pages.pages, panelStack(pages, FeedStatus.NO_PERMISSION, GoogleReach.NONE).pages)
        assertEquals("not checked yet: as installed", pages.pages, panelStack(pages, null, GoogleReach.NONE).pages)
        val newsOnly = PanelPages(listOf(news), google = false)
        assertEquals("alone, it stays and explains", listOf(news), panelStack(newsOnly, FeedStatus.MISSING, GoogleReach.NONE).pages)
        val newsGoogle = PanelPages(listOf(news), google = true)
        assertEquals(PanelStack(listOf(news), google = true), panelStack(newsGoogle, FeedStatus.MISSING, GoogleReach.OVERLAY))
    }

    @Test fun panelStack_googleAlone() {
        val googleOnly = PanelPages.decode(null, PanelMode.GOOGLE)
        val ready = panelStack(googleOnly, FeedStatus.READY, GoogleReach.OVERLAY)
        assertTrue(ready.googleAlone)
        assertEquals(PanelStack(listOf(GOOGLE_PAGE), google = false), panelStack(googleOnly, FeedStatus.READY, GoogleReach.SCREEN))
        assertEquals("unreachable: the Cards", PanelStack(listOf(cards), google = false), panelStack(googleOnly, FeedStatus.READY, GoogleReach.NONE))
        assertFalse(panelStack(PanelPages(listOf(cards), google = true), null, GoogleReach.OVERLAY).googleAlone)
        assertEquals(listOf(DEFAULT_CARDS_PAGE_ID), panelStack(googleOnly, null, GoogleReach.NONE).cardPageIds)
    }

    @Test fun pageChoices_newsNeedsPocketNews_googleItsOverlayOrScreen() {
        val ready = panelPageChoices(FeedStatus.READY, GoogleFeedStatus.AVAILABLE)
        assertEquals(PanelPage.entries, ready.map { it.page })
        assertTrue(ready.all { it.canTurnOn && it.blockedBy == null })
        for ((feed, block) in listOf(
            FeedStatus.MISSING to ModeBlock.INSTALL_POCKETNEWS,
            FeedStatus.TOO_OLD to ModeBlock.UPDATE_POCKETNEWS,
            FeedStatus.NO_PERMISSION to ModeBlock.REINSTALL_LAUNCHER,
            null to ModeBlock.CHECKING,
        )) {
            val choices = panelPageChoices(feed, GoogleFeedStatus.AVAILABLE).associateBy { it.page }
            assertEquals("$feed", PageChoice(PanelPage.NEWS, false, block), choices.getValue(PanelPage.NEWS))
            assertTrue(choices.getValue(PanelPage.CARDS).canTurnOn)
        }
        val google = PanelPage.GOOGLE
        assertEquals(PageChoice(google, false, ModeBlock.CHECKING), panelPageChoices(FeedStatus.READY, null).single { it.page == google })
        for (status in listOf(GoogleFeedStatus.NO_GOOGLE_APP, GoogleFeedStatus.NO_BRIDGE)) {
            assertEquals("$status", PageChoice(google, false, ModeBlock.INSTALL_GOOGLE_APP), panelPageChoices(FeedStatus.READY, status).single { it.page == google })
            assertEquals("$status, screen", PageChoice(google, true), panelPageChoices(FeedStatus.READY, status, googleScreen = true).single { it.page == google })
        }
    }

    @Test fun validPageId_shortPlainText() {
        assertTrue(validPageId("a1-B_2"))
        assertFalse(validPageId(""))
        assertFalse(validPageId("a,b"))
        assertFalse(validPageId("a:b"))
        assertFalse(validPageId("x".repeat(33)))
    }

    @Test fun settlePage_nearestOrFlung_neverMoreThanOnePage() {
        assertEquals(0, settlePage(0.3f, 0f, startPage = 0, count = 2))
        assertEquals(1, settlePage(0.6f, 0f, startPage = 0, count = 2))
        assertEquals("flung on", 1, settlePage(0.2f, 1f, startPage = 0, count = 2))
        assertEquals("flung back", 0, settlePage(0.8f, -1f, startPage = 0, count = 2))
        assertEquals("never past the last", 1, settlePage(1f, 5f, startPage = 1, count = 2))
        assertEquals("never before the first", 0, settlePage(0f, -5f, startPage = 0, count = 2))
        assertEquals("one page at most", 1, settlePage(1.9f, 0f, startPage = 0, count = 3))
    }
}
