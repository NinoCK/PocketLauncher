package io.github.ninock.pocketlauncher.core.pocketcards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stand-ins for Android's types: a Bundle (a map that remembers which keys were read), an Icon and a PendingIntent. */
internal class FakeBundle(private val values: Map<String, Any?>) : ReplyBundle {
    val read = mutableSetOf<String>()

    override fun value(key: String): Any? {
        read += key
        return values[key]
    }
}

internal data class FakeIcon(val name: String)

internal data class FakeIntent(val name: String)

internal object FakeTypes : ReplyTypes<FakeIcon, FakeIntent> {
    override fun bundle(value: Any): ReplyBundle? = value as? FakeBundle

    override fun icon(value: Any): FakeIcon? = value as? FakeIcon

    override fun intent(value: Any): FakeIntent? = value as? FakeIntent
}

internal fun bundle(vararg values: Pair<String, Any?>) = FakeBundle(mapOf(*values))

internal fun reply(vararg cards: Any?, version: Any? = 1) = bundle("version" to version, "cards" to arrayListOf(*cards))

internal fun card(id: Any?, title: Any? = "Title $id", vararg more: Pair<String, Any?>) = bundle("id" to id, "title" to title, *more)

class PocketCardsTest {
    private fun parse(reply: ReplyBundle?) = parseCardsReply(reply, FakeTypes)

    /** The names of the contract (docs/contracts/pocket-cards.md, version 1): a rename there must fail here. */
    @Test fun contractNames_matchTheContractDoc() {
        assertEquals(1, PocketCardsContract.VERSION)
        assertEquals("io.github.ninock.pocket.action.POCKET_CARDS", PocketCardsContract.ACTION_POCKET_CARDS)
        assertEquals("com.pocketnews.app.pocketcards", PocketCardsContract.authority("com.pocketnews.app"))
        assertEquals("com.pocketnews.app.debug.pocketcards", PocketCardsContract.authority("com.pocketnews.app.debug"))
        assertEquals(listOf("cards", "cards"), listOf(PocketCardsContract.METHOD_CARDS, PocketCardsContract.PATH_CARDS))
        assertEquals(listOf("version", "cards"), listOf(PocketCardsContract.KEY_VERSION, PocketCardsContract.KEY_CARDS))
        assertEquals(
            listOf("id", "title", "subtitle", "icon", "intent", "lines", "actions", "empty", "available"),
            listOf(
                PocketCardsContract.CARD_ID,
                PocketCardsContract.CARD_TITLE,
                PocketCardsContract.CARD_SUBTITLE,
                PocketCardsContract.CARD_ICON,
                PocketCardsContract.CARD_INTENT,
                PocketCardsContract.CARD_LINES,
                PocketCardsContract.CARD_ACTIONS,
                PocketCardsContract.CARD_EMPTY,
                PocketCardsContract.CARD_AVAILABLE,
            ),
        )
        assertEquals(
            listOf("text", "secondary", "icon", "image", "intent"),
            listOf(
                PocketCardsContract.LINE_TEXT,
                PocketCardsContract.LINE_SECONDARY,
                PocketCardsContract.LINE_ICON,
                PocketCardsContract.LINE_IMAGE,
                PocketCardsContract.LINE_INTENT,
            ),
        )
        assertEquals(
            listOf("label", "icon", "intent"),
            listOf(PocketCardsContract.ACTION_LABEL, PocketCardsContract.ACTION_ICON, PocketCardsContract.ACTION_INTENT),
        )
        assertEquals(listOf(4, 5, 4), listOf(PocketCardsContract.MAX_CARDS, PocketCardsContract.MAX_LINES, PocketCardsContract.MAX_ACTIONS))
        assertEquals(256, PocketCardsContract.MAX_IMAGE_PX)
        assertEquals(2_000L, PocketCardsContract.CALL_TIMEOUT_MS)
        assertEquals(listOf("pocket.authority", "pocket.card"), listOf(PocketCardsContract.EXTRA_AUTHORITY, PocketCardsContract.EXTRA_CARD))
    }

    @Test fun aFullCard_isReadAsSent() {
        val parsed = parse(
            reply(
                card(
                    "device:1",
                    "Desk PC",
                    "subtitle" to "Connected · 82 %",
                    "icon" to FakeIcon("pc"),
                    "intent" to FakeIntent("open"),
                    "lines" to arrayListOf(
                        bundle("text" to "Battery", "secondary" to "82 %", "icon" to FakeIcon("battery"), "image" to FakeIcon("thumb"), "intent" to FakeIntent("line")),
                    ),
                    "actions" to arrayListOf(bundle("label" to "Lock", "icon" to FakeIcon("lock"), "intent" to FakeIntent("lock"))),
                    "empty" to "Nothing yet",
                    "available" to false,
                ),
            ),
        )!!
        assertEquals(1, parsed.version)
        assertFalse(parsed.switchedOff)
        assertEquals(
            PocketCard(
                id = "device:1",
                title = "Desk PC",
                subtitle = "Connected · 82 %",
                icon = FakeIcon("pc"),
                intent = FakeIntent("open"),
                lines = listOf(PocketCardLine("Battery", "82 %", FakeIcon("battery"), FakeIcon("thumb"), FakeIntent("line"))),
                actions = listOf(PocketCardAction("Lock", FakeIcon("lock"), FakeIntent("lock"))),
                empty = "Nothing yet",
                available = false,
            ),
            parsed.cards.single(),
        )
    }

    @Test fun aBareCard_takesTheDefaults() {
        val parsed = parse(reply(card("saved", "Saved stories")))!!
        assertEquals(PocketCard<FakeIcon, FakeIntent>("saved", "Saved stories"), parsed.cards.single())
        assertTrue("available unless false", parsed.cards.single().available)
    }

    @Test fun anEmptyList_isTheProviderSwitchedOff() {
        val parsed = parse(reply())!!
        assertTrue(parsed.switchedOff)
        assertEquals(emptyList<PocketCard<FakeIcon, FakeIntent>>(), parsed.cards)
    }

    @Test fun whatIsntAReply_readsAsNone() {
        assertNull("no reply", parse(null))
        assertNull("no version", parse(bundle("cards" to arrayListOf(card("a")))))
        assertNull("version 0", parse(reply(card("a"), version = 0)))
        assertNull("a Long is not the Int asked for", parse(reply(card("a"), version = 1L)))
        assertNull("a String is not a version", parse(reply(card("a"), version = "1")))
        assertNull("no cards", parse(bundle("version" to 1)))
        assertNull("cards that aren't a list", parse(bundle("version" to 1, "cards" to card("a"))))
        // Entries, but not one card the launcher can use: a broken reply, not a switched-off provider.
        assertNull(parse(reply(card(null), "not a bundle", null)))
    }

    @Test fun aLaterVersion_isReadAsVersionOne() {
        val parsed = parse(reply(card("a"), version = 2))!!
        assertEquals(2, parsed.version)
        assertEquals(listOf("a"), parsed.cards.map { it.id })
    }

    @Test fun cardsWithoutAnIdOrATitle_areLeftOut() {
        val parsed = parse(
            reply(
                card(null),
                card("", "Blank id"),
                card("   ", "Blank id"),
                card("no-title", null),
                card("blank-title", "  "),
                card(7, "An Int id"),
                card("ok", "Kept"),
            ),
        )!!
        assertEquals(listOf("ok"), parsed.cards.map { it.id })
    }

    @Test fun valuesOfTheWrongType_readAsAbsent() {
        val parsed = parse(
            reply(
                card(
                    "a",
                    "Title",
                    "subtitle" to 42,
                    "icon" to "an icon's name",
                    "intent" to FakeIcon("not an intent"),
                    "lines" to bundle("text" to "not in a list"),
                    "actions" to "not a list",
                    "empty" to listOf("no"),
                    "available" to "false",
                ),
                card("b", 12),
            ),
        )!!
        assertEquals(PocketCard<FakeIcon, FakeIntent>("a", "Title"), parsed.cards.single())
    }

    @Test fun linesAndActions_needTheirRequiredValues() {
        val card = parse(
            reply(
                card(
                    "a",
                    "Title",
                    "lines" to arrayListOf(
                        bundle("secondary" to "no text"),
                        bundle("text" to " "),
                        bundle("text" to 3),
                        "not a bundle",
                        null,
                        bundle("text" to " Kept ", "secondary" to " ", "icon" to "wrong", "image" to FakeIcon("img"), "intent" to "wrong"),
                    ),
                    "actions" to arrayListOf(
                        bundle("label" to "No intent"),
                        bundle("intent" to FakeIntent("no label")),
                        bundle("label" to "Wrong intent", "intent" to "x"),
                        bundle("label" to "Kept", "icon" to 1, "intent" to FakeIntent("go")),
                    ),
                ),
            ),
        )!!.cards.single()
        assertEquals(listOf(PocketCardLine<FakeIcon, FakeIntent>("Kept", image = FakeIcon("img"))), card.lines)
        assertEquals(listOf(PocketCardAction<FakeIcon, FakeIntent>("Kept", intent = FakeIntent("go"))), card.actions)
    }

    @Test fun limits_areClamped_toTheFirstUsableOnes() {
        val lines = arrayListOf<Any?>(bundle("secondary" to "unusable")) + (1..7).map { bundle("text" to "line $it") }
        val actions = (1..6).map { bundle("label" to "action $it", "intent" to FakeIntent("$it")) }
        val cards = listOf(card(null)) + (1..6).map { n ->
            if (n == 1) card("c1", "One", "lines" to ArrayList(lines), "actions" to ArrayList(actions)) else card("c$n")
        }
        val parsed = parse(reply(*cards.toTypedArray()))!!
        assertEquals(listOf("c1", "c2", "c3", "c4"), parsed.cards.map { it.id })
        assertEquals((1..5).map { "line $it" }, parsed.cards.first().lines.map { it.text })
        assertEquals((1..4).map { "action $it" }, parsed.cards.first().actions.map { it.label })
    }

    @Test fun sameIds_keepTheFirstCard() {
        val parsed = parse(reply(card("a", "First"), card("b"), card("a", "Second")))!!
        assertEquals(listOf("First", "Title b"), parsed.cards.map { it.title })
    }

    @Test fun texts_areTrimmed_andMayBeAnyCharSequence() {
        val parsed = parse(reply(card(StringBuilder("sb"), StringBuilder("  Built  "), "subtitle" to "  Sub ", "empty" to "")))!!
        val card = parsed.cards.single()
        assertEquals(listOf("sb", "Built", "Sub"), listOf(card.id, card.title, card.subtitle))
        assertNull("blank reads as absent", card.empty)
    }

    @Test fun keysItDoesntKnow_areNeverRead() {
        val line = bundle("text" to "t", "future" to "x")
        val action = bundle("label" to "l", "intent" to FakeIntent("i"), "future" to "x")
        val first = card("a", "A", "lines" to arrayListOf(line), "actions" to arrayListOf(action), "colour" to 0xFF0000, "priority" to 3)
        val top = bundle("version" to 1, "cards" to arrayListOf(first), "next_poll" to 60)
        assertEquals(listOf("a"), parse(top)!!.cards.map { it.id })
        assertEquals(setOf("version", "cards"), top.read)
        assertEquals(setOf("id", "title", "subtitle", "icon", "intent", "lines", "actions", "empty", "available"), first.read)
        assertEquals(setOf("text", "secondary", "icon", "image", "intent"), line.read)
        assertEquals(setOf("label", "icon", "intent"), action.read)
    }

    @Test fun icons_areDrawnAtTheirSize_atMost256OnTheirLongSide() {
        assertEquals(66 to 66, imageSize(66, 66, fallback = 132))
        assertEquals(256 to 128, imageSize(256, 128, fallback = 132))
        assertEquals("scaled down, its shape kept", 256 to 144, imageSize(1920, 1080, fallback = 132))
        assertEquals(1 to 256, imageSize(2, 1000, fallback = 132))
        assertEquals("no size of its own", 132 to 132, imageSize(-1, -1, fallback = 132))
        assertEquals(256 to 256, imageSize(0, 40, fallback = 400))
    }

    @Test fun anImageWithOneSideMissing_orNegative_isDrawnAsTheFallbackSquare() {
        assertEquals(132 to 132, imageSize(100, 0, fallback = 132))
        assertEquals(132 to 132, imageSize(100, -1, fallback = 132))
        assertEquals(132 to 132, imageSize(0, 0, fallback = 132))
        assertEquals("a fallback past the limit is held to it", 256 to 256, imageSize(100, 0, fallback = 1000))
        assertEquals("a fallback that is no size is one pixel", 1 to 1, imageSize(0, 100, fallback = 0))
        assertEquals(1 to 1, imageSize(-5, -5, fallback = -20))
    }

    @Test fun imageSizes_atTheLimit_andOnePast_areScaledWithoutLosingTheShortSide() {
        assertEquals(256 to 256, imageSize(256, 256, fallback = 10))
        assertEquals(256 to 1, imageSize(257, 1, fallback = 10))
        assertEquals(1 to 256, imageSize(1, 5000, fallback = 10))
        assertEquals(255 to 256, imageSize(255, 256, fallback = 10))
        assertEquals(256 to 255, imageSize(257, 256, fallback = 10))
    }

    @Test fun anImageOfAbsurdSize_isScaledWithoutOverflow() {
        assertEquals(256 to 256, imageSize(Int.MAX_VALUE, Int.MAX_VALUE, fallback = 10))
        assertEquals("the shorter side is rounded down", 256 to 127, imageSize(Int.MAX_VALUE, Int.MAX_VALUE / 2, fallback = 10))
        assertEquals(1 to 256, imageSize(1, Int.MAX_VALUE, fallback = 10))
    }

    @Test fun availableIsTrue_unlessItIsExactlyTheBooleanFalse() {
        fun availability(value: Any?) = parse(reply(card("a", "T", "available" to value)))!!.cards.single().available
        assertFalse(availability(false))
        assertTrue(availability(true))
        assertTrue("missing", availability(null))
        assertTrue("a zero is no false", availability(0))
        assertTrue("the text false is no false", availability("false"))
    }

    @Test fun versions_ofAtLeastOne_areAnswered_zeroNegativeAndNonIntsAreNot() {
        assertEquals(1, parse(reply(card("a"), version = 1))!!.version)
        assertEquals(Int.MAX_VALUE, parse(reply(card("a"), version = Int.MAX_VALUE))!!.version)
        assertNull(parse(reply(card("a"), version = -1)))
        assertNull(parse(reply(card("a"), version = Int.MIN_VALUE)))
        assertNull(parse(reply(card("a"), version = 1.0)))
        assertNull(parse(reply(card("a"), version = null)))
    }

    @Test fun cardsThatArentAListOfBundles_areBrokenRepliesNotSwitchedOffOnes() {
        assertNull("an array is not a list", parse(bundle("version" to 1, "cards" to arrayOf(card("a")))))
        assertNull("a string", parse(bundle("version" to 1, "cards" to "none")))
        assertNull("only nulls", parse(reply(null, null)))
        assertNull("one broken card", parse(reply(card("a", ""))))
        assertEquals("an empty list is the switch", true, parse(reply())!!.switchedOff)
    }

    @Test fun cards_atTheLimit_andPastIt_keepTheFirstFour_afterRepeatsAreDropped() {
        val four = parse(reply(card("a"), card("b"), card("c"), card("d")))!!
        assertEquals(listOf("a", "b", "c", "d"), four.cards.map { it.id })
        val five = parse(reply(card("a"), card("a"), card("b"), card("c"), card("d"), card("e")))!!
        assertEquals("the repeat doesn't use up a place", listOf("a", "b", "c", "d"), five.cards.map { it.id })
    }

    @Test fun lines_andActions_atTheLimit_keepEveryOne_onePastDropsTheLast() {
        fun lines(n: Int) = ArrayList<Any?>((1..n).map { bundle("text" to "line $it") })
        fun actions(n: Int) = ArrayList<Any?>((1..n).map { bundle("label" to "action $it", "intent" to FakeIntent("$it")) })
        val exact = parse(reply(card("a", "T", "lines" to lines(5), "actions" to actions(4))))!!.cards.single()
        assertEquals(5, exact.lines.size)
        assertEquals(4, exact.actions.size)
        val over = parse(reply(card("a", "T", "lines" to lines(6), "actions" to actions(5))))!!.cards.single()
        assertEquals((1..5).map { "line $it" }, over.lines.map { it.text })
        assertEquals((1..4).map { "action $it" }, over.actions.map { it.label })
        val none = parse(reply(card("a", "T", "lines" to ArrayList<Any?>(), "actions" to ArrayList<Any?>())))!!.cards.single()
        assertEquals(emptyList<PocketCardLine<FakeIcon, FakeIntent>>(), none.lines)
        assertEquals(emptyList<PocketCardAction<FakeIcon, FakeIntent>>(), none.actions)
    }

    @Test fun anIdIsKeptAsSent_whileTextsAreTrimmed() {
        // The panel stores the id and asks for it again: it must come back exactly as the provider wrote it.
        val parsed = parse(reply(card(" a ", " Title ", "subtitle" to "  ")))!!.cards.single()
        assertEquals(" a ", parsed.id)
        assertEquals("Title", parsed.title)
        assertNull(parsed.subtitle)
    }

    @Test fun anActionNeedsItsIntent_aLineDoesNot_andTheIconsOfBothAreOptional() {
        val card = parse(
            reply(
                card(
                    "a",
                    "T",
                    "lines" to arrayListOf(bundle("text" to "plain")),
                    "actions" to arrayListOf(bundle("label" to "Tap", "intent" to FakeIntent("go"))),
                ),
            ),
        )!!.cards.single()
        assertEquals(PocketCardLine<FakeIcon, FakeIntent>("plain"), card.lines.single())
        assertEquals(PocketCardAction<FakeIcon, FakeIntent>("Tap", intent = FakeIntent("go")), card.actions.single())
    }
}
