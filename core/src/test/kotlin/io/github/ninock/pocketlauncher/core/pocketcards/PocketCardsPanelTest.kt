package io.github.ninock.pocketlauncher.core.pocketcards

import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PocketCardsPanelTest {
    private val news = "com.pocketnews.app.pocketcards"
    private val connect = "io.github.ninock.pocketconnect.pocketcards"
    private val saved = PocketCardRef(news, "saved")

    private val media = PanelCard("m", PanelCardKind.MEDIA, position = 0)
    private val pocket = PanelCard(
        "p",
        PanelCardKind.POCKET,
        position = 1,
        extras = mapOf("pocket.authority" to news, "pocket.card" to "saved", "other.key" to "kept"),
    )

    private fun cards(vararg ids: String) = ids.map { PocketCard<FakeIcon, FakeIntent>(it, "Title $it") }

    @Test fun aPocketCard_readsItsProviderAndCardFromItsExtras() {
        assertEquals(saved, pocketCardRef(pocket))
        assertNull("another kind", pocketCardRef(media.copy(extras = pocket.extras)))
        assertNull("no card id", pocketCardRef(pocket.copy(extras = mapOf("pocket.authority" to news))))
        assertNull("no authority", pocketCardRef(pocket.copy(extras = mapOf("pocket.card" to "saved"))))
        assertNull("blank", pocketCardRef(pocket.copy(extras = mapOf("pocket.authority" to " ", "pocket.card" to "saved"))))
    }

    @Test fun addingACard_putsItLast_withItsExtras_once() {
        var n = 0
        val added = addPocketCard(listOf(media), saved) { "new${n++}" }!!
        assertEquals(listOf("m", "new0"), added.map { it.id })
        assertEquals(listOf(0, 1), added.map { it.position })
        val card = added.last()
        assertEquals(PanelCardKind.POCKET, card.kind)
        assertEquals(mapOf("pocket.authority" to news, "pocket.card" to "saved"), card.extras)
        assertEquals(saved, pocketCardRef(card))
        assertNull("already there", addPocketCard(listOf(media, pocket), saved) { "x" })
        assertTrue(hasPocketCard(listOf(media, pocket), saved))
        assertFalse("another card of the same provider", hasPocketCard(listOf(pocket), PocketCardRef(news, "other")))
        assertEquals(3, addPocketCard(listOf(media, pocket), PocketCardRef(connect, "device:1")) { "y" }!!.size)
    }

    @Test fun aFailedCall_keepsTheLastGoodAnswer() {
        val good = ProviderCards.Answered(cards("saved"))
        val reply = PocketCardsReply(1, cards("saved", "other"))
        assertEquals(ProviderCards.Loading, whileAsking<FakeIcon, FakeIntent>(null))
        assertEquals("shown while asking again", good, whileAsking(good))
        assertEquals(ProviderCards.Unreadable, whileAsking<FakeIcon, FakeIntent>(ProviderCards.Unreadable))
        assertEquals(ProviderCards.Answered(reply.cards), afterCall(good, reply))
        assertEquals(ProviderCards.Answered(reply.cards), afterCall(ProviderCards.Unreadable, reply))
        assertEquals(good, afterCall(good, null))
        assertEquals(ProviderCards.Unreadable, afterCall<FakeIcon, FakeIntent>(ProviderCards.Loading, null))
        assertEquals(ProviderCards.Unreadable, afterCall<FakeIcon, FakeIntent>(null, null))
        assertEquals("switched off is an answer", ProviderCards.Answered(cards()), afterCall(good, PocketCardsReply(1, cards())))
    }

    @Test fun aPanelCard_showsWhatItsProviderSays() {
        val found = setOf(news, connect)
        val answered = ProviderCards.Answered(cards("saved", "other"))
        assertEquals(PocketCardStatus.Shown(answered.cards.first()), pocketCardStatus(saved, found, answered))
        assertEquals("not looked for yet", PocketCardStatus.Loading, pocketCardStatus(saved, null, answered))
        assertEquals("not asked yet", PocketCardStatus.Loading, pocketCardStatus<FakeIcon, FakeIntent>(saved, found, null))
        assertEquals(PocketCardStatus.Loading, pocketCardStatus<FakeIcon, FakeIntent>(saved, found, ProviderCards.Loading))
        assertEquals(PocketCardStatus.Unreadable, pocketCardStatus<FakeIcon, FakeIntent>(saved, found, ProviderCards.Unreadable))
        assertEquals(PocketCardStatus.SwitchedOff, pocketCardStatus(saved, found, ProviderCards.Answered(cards())))
        assertEquals("no longer offered", PocketCardStatus.Gone, pocketCardStatus(saved, found, ProviderCards.Answered(cards("other"))))
        assertEquals("its app is gone", PocketCardStatus.Gone, pocketCardStatus(saved, setOf(connect), answered))
        assertEquals("unreadable extras", PocketCardStatus.Gone, pocketCardStatus(null, found, answered))
    }

    @Test fun addCard_listsAProvidersCards_markingThoseShown() {
        val choices = pocketCardChoices(news, cards("saved", "later"), listOf(media, pocket))
        assertEquals(listOf(saved, PocketCardRef(news, "later")), choices.map { it.ref })
        assertEquals(listOf(true, false), choices.map { it.added })
        assertEquals(listOf("Title saved", "Title later"), choices.map { it.card.title })
        assertEquals("the same id from another provider", listOf(false), pocketCardChoices(connect, cards("saved"), listOf(pocket)).map { it.added })
    }

    @Test fun aPocketCard_withABlankCardIdOrAuthority_orEitherMissing_isNoLongerAvailable() {
        assertNull("blank card id", pocketCardRef(pocket.copy(extras = mapOf("pocket.authority" to news, "pocket.card" to "  "))))
        assertNull("empty card id", pocketCardRef(pocket.copy(extras = mapOf("pocket.authority" to news, "pocket.card" to ""))))
        assertNull("empty authority", pocketCardRef(pocket.copy(extras = mapOf("pocket.authority" to "", "pocket.card" to "saved"))))
        assertNull("no extras", pocketCardRef(pocket.copy(extras = emptyMap())))
        assertEquals(saved, pocketCardRef(pocket.copy(extras = pocket.extras + ("unknown.future" to "x"))))
    }

    @Test fun aRefIsKeptAsStored_withoutTrimming() {
        val padded = pocket.copy(extras = mapOf("pocket.authority" to " $news", "pocket.card" to "saved "))
        assertEquals(PocketCardRef(" $news", "saved "), pocketCardRef(padded))
    }

    @Test fun addingACard_toAnEmptyPanel_makesItTheFirst() {
        val added = addPocketCard(emptyList(), saved) { "only" }!!
        assertEquals(listOf("only"), added.map { it.id })
        assertEquals(listOf(0), added.map { it.position })
    }

    @Test fun addingACard_thatAnotherProviderAlsoOffers_isAllowed_onlyTheSameRefIsRefused() {
        val withNews = listOf(media, pocket)
        assertNull(addPocketCard(withNews, saved) { "x" })
        assertEquals(3, addPocketCard(withNews, PocketCardRef(connect, "saved")) { "x" }!!.size)
        assertEquals(3, addPocketCard(withNews, PocketCardRef(news, "Saved")) { "x" }!!.size)
    }

    @Test fun theIdGenerator_isAskedOnlyWhenACardIsActuallyAdded() {
        var asked = 0
        addPocketCard(listOf(media, pocket), saved) { asked++; "x" }
        assertEquals(0, asked)
        addPocketCard(listOf(media), saved) { asked++; "x" }
        assertEquals(1, asked)
    }

    @Test fun aProviderAmongTheFoundOnes_withNoCardsAsked_isLoading_andANullRefIsGoneWhateverElse() {
        val found = setOf(news)
        assertEquals(PocketCardStatus.Loading, pocketCardStatus<FakeIcon, FakeIntent>(saved, found, null))
        assertEquals(PocketCardStatus.Gone, pocketCardStatus<FakeIcon, FakeIntent>(null, null, null))
        assertEquals("providers not looked for outrank a gone one", PocketCardStatus.Loading, pocketCardStatus<FakeIcon, FakeIntent>(saved, null, ProviderCards.Unreadable))
        assertEquals("the provider is gone before its answer matters", PocketCardStatus.Gone, pocketCardStatus(saved, emptySet(), ProviderCards.Answered(cards("saved"))))
    }

    @Test fun aCardOfferedTwice_showsTheFirst() {
        val twice = ProviderCards.Answered(listOf(PocketCard<FakeIcon, FakeIntent>("saved", "First"), PocketCard<FakeIcon, FakeIntent>("saved", "Second")))
        assertEquals("First", (pocketCardStatus(saved, setOf(news), twice) as PocketCardStatus.Shown<*, *>).card.title)
    }

    @Test fun addCard_withNothingOffered_listsNothing_andACardIsMarkedPerAuthority() {
        assertEquals(emptyList<PocketCardChoice<FakeIcon, FakeIntent>>(), pocketCardChoices(news, emptyList<PocketCard<FakeIcon, FakeIntent>>(), listOf(pocket)))
        assertEquals(listOf(false), pocketCardChoices(news, cards("saved"), emptyList()).map { it.added })
        assertEquals(listOf(false), pocketCardChoices(news, cards("saved"), listOf(media)).map { it.added })
    }
}
