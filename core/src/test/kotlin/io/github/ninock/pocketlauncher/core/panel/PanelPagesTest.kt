package io.github.ninock.pocketlauncher.core.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelPagesTest {
    private val cards = PanelPage.CARDS
    private val news = PanelPage.NEWS
    private val google = PanelPage.GOOGLE

    @Test fun nothingStored_isCardsThenNews() {
        assertEquals(PanelPages.DEFAULT, PanelPages.decode(null))
        assertEquals(PanelPages.DEFAULT, PanelPages.decode(""))
        assertEquals(listOf(cards, news), PanelPages.DEFAULT.shown)
    }

    @Test fun theOldModeSetting_becomesItsPages_untilPagesAreStored() {
        assertEquals(listOf(cards), PanelPages.decode(null, PanelMode.CARDS).shown)
        assertEquals(listOf(news), PanelPages.decode(null, PanelMode.NEWS).shown)
        assertEquals(listOf(cards, news), PanelPages.decode(null, PanelMode.BOTH).shown)
        assertEquals(listOf(google), PanelPages.decode(null, PanelMode.GOOGLE).shown)
        // Stored pages win over the old setting.
        assertEquals(listOf(news, google), PanelPages.decode("+NEWS,-CARDS,+GOOGLE", PanelMode.CARDS).shown)
    }

    @Test fun encode_decode_roundTrips() {
        val pages = PanelPages.DEFAULT.moved(news, -1).turned(google, true).turned(cards, false)
        assertEquals("+NEWS,-CARDS,+GOOGLE", pages.encode())
        assertEquals(pages, PanelPages.decode(pages.encode()))
    }

    @Test fun decode_isForgiving_andKeepsGoogleLast_andAPageOn() {
        // Unknown names and repeats dropped, missing pages added in their default state.
        assertEquals(PanelPages(listOf(news, cards, google), setOf(news, cards)), PanelPages.decode("+NEWS,+NEWS,+SOMETHING,x"))
        // Google written first (by hand, or a future version) is moved to the end.
        assertEquals(listOf(cards, news, google), PanelPages.decode("+GOOGLE,+CARDS,-NEWS").order)
        // Nothing on: the Cards come back.
        assertEquals(listOf(cards), PanelPages.decode("-CARDS,-NEWS,-GOOGLE").shown)
    }

    @Test fun theOnlyPageOn_cantBeTurnedOff() {
        val one = PanelPages.decode("+CARDS,-NEWS,-GOOGLE")
        assertEquals(one, one.turned(cards, false))
        assertEquals(listOf(news), one.turned(news, true).turned(cards, false).shown)
    }

    @Test fun googleNeverMoves_andNothingMovesPastIt() {
        val pages = PanelPages.DEFAULT
        assertFalse(pages.canMove(google, -1))
        assertFalse(pages.canMove(news, 1))
        assertFalse(pages.canMove(cards, -1))
        assertTrue(pages.canMove(cards, 1))
        assertTrue(pages.canMove(news, -1))
        assertEquals(pages, pages.moved(news, 1))
        assertEquals(listOf(news, cards, google), pages.moved(cards, 1).order)
    }

    @Test fun stack_ourPagesInOrder_thenGoogleWhileReady() {
        val all = PanelPages.decode("+NEWS,+CARDS,+GOOGLE")
        assertEquals(PanelStack(listOf(news, cards), google = true), panelStack(all, FeedStatus.READY, googleReady = true))
        assertEquals(PanelStack(listOf(news, cards), google = false), panelStack(all, FeedStatus.READY, googleReady = false))
    }

    @Test fun stack_dropsNewsWithoutPocketNews_unlessItIsAlone() {
        val both = PanelPages.DEFAULT
        assertEquals(listOf(cards), panelStack(both, FeedStatus.MISSING, false).pages)
        assertEquals("too old: the page says Update", listOf(cards, news), panelStack(both, FeedStatus.TOO_OLD, false).pages)
        assertEquals(listOf(cards, news), panelStack(both, FeedStatus.NO_PERMISSION, false).pages)
        assertEquals("not checked yet: as installed", listOf(cards, news), panelStack(both, null, false).pages)
        val newsOnly = PanelPages.decode("-CARDS,+NEWS,-GOOGLE")
        assertEquals("alone, it stays and explains", listOf(news), panelStack(newsOnly, FeedStatus.MISSING, false).pages)
        // News alone with Google after it: News is still our only page, so it stays.
        val newsGoogle = PanelPages.decode("-CARDS,+NEWS,+GOOGLE")
        assertEquals(PanelStack(listOf(news), google = true), panelStack(newsGoogle, FeedStatus.MISSING, true))
    }

    @Test fun stack_googleAlone_isTheWholePanel_orTheCardsWhileUnreachable() {
        val googleOnly = PanelPages.decode(null, PanelMode.GOOGLE)
        val ready = panelStack(googleOnly, FeedStatus.READY, googleReady = true)
        assertTrue(ready.googleAlone)
        assertEquals(PanelStack(listOf(cards), google = false), panelStack(googleOnly, FeedStatus.READY, googleReady = false))
        assertFalse(panelStack(PanelPages.decode("+CARDS,-NEWS,+GOOGLE"), null, true).googleAlone)
    }

    @Test fun choices_newsNeedsPocketNews_googleNeedsItsPanel() {
        val ready = panelPageChoices(FeedStatus.READY, GoogleFeedStatus.AVAILABLE)
        assertEquals(PanelPage.entries, ready.map { it.page })
        assertTrue(ready.all { it.canTurnOn && it.blockedBy == null })
        val expectedNews = mapOf(
            FeedStatus.MISSING to ModeBlock.INSTALL_POCKETNEWS,
            FeedStatus.TOO_OLD to ModeBlock.UPDATE_POCKETNEWS,
            FeedStatus.NO_PERMISSION to ModeBlock.REINSTALL_LAUNCHER,
            null to ModeBlock.CHECKING,
        )
        for ((feed, block) in expectedNews) {
            val choices = panelPageChoices(feed, GoogleFeedStatus.AVAILABLE).associateBy { it.page }
            assertEquals("$feed", PageChoice(cards, true), choices.getValue(cards))
            assertEquals("$feed", PageChoice(news, false, block), choices.getValue(news))
            assertEquals("$feed", PageChoice(google, true), choices.getValue(google))
        }
        val expectedGoogle = mapOf(
            GoogleFeedStatus.NO_GOOGLE_APP to ModeBlock.INSTALL_GOOGLE_APP,
            GoogleFeedStatus.NO_BRIDGE to ModeBlock.INSTALL_FEED_BRIDGE,
            null to ModeBlock.CHECKING,
        )
        for ((status, block) in expectedGoogle) {
            assertEquals("$status", PageChoice(google, false, block), panelPageChoices(FeedStatus.READY, status).single { it.page == google })
        }
    }

    @Test fun decode_readsThePagesOf240To242_asTheThreePages() {
        // Two Cards pages, News, Google on: the first Cards and News stay where they were, Google last.
        assertEquals(
            PanelPages(listOf(cards, news, google), setOf(cards, news, google)),
            PanelPages.decode("+CARDS:cards,+CARDS:3f9a2b,+NEWS:news,+GOOGLE"),
        )
        // News removed then: not mentioned, so back in its default state (on), after Cards.
        assertEquals(listOf(cards, news, google), PanelPages.decode("+CARDS:a1,+CARDS:b2,+GOOGLE").shown)
        assertEquals(listOf(news, cards), PanelPages.decode("+NEWS:n1,+CARDS:c1,-GOOGLE").shown)
        assertEquals("Google alone", listOf(cards, news, google), PanelPages.decode("+GOOGLE").order)
    }

    @Test fun pageChoices_googleRefusedByTheGoogleApp() {
        assertEquals(
            PageChoice(google, false, ModeBlock.GOOGLE_REFUSED),
            panelPageChoices(FeedStatus.READY, GoogleFeedStatus.AVAILABLE, googleRefused = true).single { it.page == google },
        )
        assertEquals(PageChoice(google, false, ModeBlock.INSTALL_FEED_BRIDGE), panelPageChoices(FeedStatus.READY, GoogleFeedStatus.NO_BRIDGE, googleRefused = true).single { it.page == google })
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
