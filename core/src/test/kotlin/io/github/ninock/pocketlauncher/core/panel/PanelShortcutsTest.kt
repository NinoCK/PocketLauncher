package io.github.ninock.pocketlauncher.core.panel

import io.github.ninock.pocketlauncher.core.apps.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PanelShortcutsTest {
    private val mail = PanelShortcut.App(AppKey("com.mail", "com.mail.Main", 0))
    private val workMail = PanelShortcut.App(AppKey("com.mail", "com.mail.Main", 10))
    private val compose = PanelShortcut.Shortcut("com.mail", "compose", 0, "Compose")
    private val card = PanelCard("s", PanelCardKind.SHORTCUTS)

    @Test fun codec_roundTripsAppsAndShortcuts() {
        val list = listOf(mail, compose, workMail)
        assertEquals(list, decodePanelShortcuts(encodePanelShortcuts(list)))
    }

    @Test fun decode_readsDamageAsNone_andSkipsBadEntries() {
        assertEquals(emptyList<PanelShortcut>(), decodePanelShortcuts(null))
        assertEquals(emptyList<PanelShortcut>(), decodePanelShortcuts("[["))
        val raw = """[{"t":"app","k":"nonsense"},{"t":"other"},{"t":"shortcut","p":"x"},{"t":"shortcut","p":"com.a","i":"go","u":3},7,{"t":"app","k":"com.mail/com.mail.Main#0"}]"""
        assertEquals(listOf(PanelShortcut.Shortcut("com.a", "go", 3, "go"), mail), decodePanelShortcuts(raw))
    }

    @Test fun decode_keepsEachEntryOnce_andAtMostTwelve() {
        assertEquals(listOf(mail), decodePanelShortcuts(encodePanelShortcuts(listOf(mail, mail))))
        val many = (1..20).map { PanelShortcut.Shortcut("com.a", "s$it", 0, "S$it") }
        assertEquals(many.take(MAX_PANEL_SHORTCUTS), decodePanelShortcuts(encodePanelShortcuts(many)))
    }

    @Test fun uninstalledApps_dropOut_ofEveryEntryOfTheirs() {
        val list = listOf(mail, compose, workMail, PanelShortcut.Shortcut("com.gone", "x", 0, "X"))
        val shown = stillInstalled(list) { pkg, serial -> pkg == "com.mail" && serial == 0L }
        assertEquals(listOf(mail, compose), shown)
    }

    @Test fun add_appendsUntilFull_andRefusesARepeat() {
        val one = (addPanelShortcut(emptyList(), mail) as ShortcutAdded.Added).entries
        assertEquals(ShortcutAdded.Duplicate, addPanelShortcut(one, mail))
        // The same app in the work profile is another entry.
        assertEquals(listOf(mail, workMail), (addPanelShortcut(one, workMail) as ShortcutAdded.Added).entries)
        val full = (1..MAX_PANEL_SHORTCUTS).map { PanelShortcut.Shortcut("com.a", "s$it", 0, "S$it") }
        assertEquals(ShortcutAdded.Full, addPanelShortcut(full, mail))
    }

    @Test fun remove_andOrder() {
        val list = listOf(mail, compose, workMail)
        assertEquals(listOf(mail, workMail), removePanelShortcut(list, compose.id))
        assertEquals(listOf(workMail, mail, compose), orderPanelShortcuts(list, listOf(workMail.id, mail.id, compose.id)))
        assertEquals(listOf(compose, mail, workMail), orderPanelShortcuts(list, listOf(compose.id, "nope", compose.id)))
    }

    @Test fun editPanelShortcuts_keepsOtherKeys_andTheKeyGoesWithTheLastEntry() {
        val cards = listOf(card.copy(extras = mapOf("future.key" to "kept")), PanelCard("p", PanelCardKind.PEOPLE))
        val edited = editPanelShortcuts(cards, "s") { (addPanelShortcut(it, mail) as ShortcutAdded.Added).entries }!!
        assertEquals(listOf(mail), shortcutsOf(edited[0]))
        assertEquals("kept", edited[0].extras["future.key"])
        assertEquals(mapOf("future.key" to "kept"), editPanelShortcuts(edited, "s") { removePanelShortcut(it, mail.id) }!![0].extras)
        assertNull(editPanelShortcuts(cards, "p") { it })
        assertNull(editPanelShortcuts(cards, "gone") { it })
        assertNull(editPanelShortcuts(cards, "s") { null })
    }

    @Test fun decode_readsAnythingButAListAsNone() {
        for (raw in listOf("", "   ", "\n", "{}", """{"t":"app","k":"com.mail/com.mail.Main#0"}""", "7", "\"text\"", "null", "[", "[1,")) {
            assertEquals(raw, emptyList<PanelShortcut>(), decodePanelShortcuts(raw))
        }
        assertEquals("an empty list", emptyList<PanelShortcut>(), decodePanelShortcuts("[]"))
    }

    @Test fun decode_aShortcutNeedsItsPackageAndItsId_andNamesItselfByTheIdWithoutALabel() {
        val raw = """
            [{"t":"shortcut","p":"","i":"a"},
             {"t":"shortcut","p":"  ","i":"a"},
             {"t":"shortcut","p":"com.a","i":""},
             {"t":"shortcut","p":"com.a","i":" "},
             {"t":"shortcut","p":"com.a","i":"go","u":3,"l":"  "},
             {"t":"shortcut","p":"com.a","i":"stop","u":3,"l":"Stop it"}]
        """.trimIndent()
        assertEquals(
            listOf(PanelShortcut.Shortcut("com.a", "go", 3, "go"), PanelShortcut.Shortcut("com.a", "stop", 3, "Stop it")),
            decodePanelShortcuts(raw),
        )
    }

    @Test fun decode_anEntryOfTheWrongShape_isSkipped_theOthersStay() {
        val raw = """[{"t":"shortcut","p":"com.a","i":"x","u":"three"},{"t":"app","k":5},[],"app",{"t":"APP","k":"com.mail/com.mail.Main#0"},{"t":"app","k":"com.mail/com.mail.Main#0"}]"""
        assertEquals(listOf(mail), decodePanelShortcuts(raw))
    }

    @Test fun decode_aRepeatedEntry_countsOnce_beforeTheLimitIsApplied() {
        val distinct = (1..MAX_PANEL_SHORTCUTS + 3).map { PanelShortcut.Shortcut("com.a", "s$it", 0, "S$it") }
        // Five repeats among the first twelve: the limit counts what is kept, so twelve different ones still come out.
        val noisy = distinct.take(7) + distinct.take(5) + distinct.drop(7)
        assertEquals(distinct.take(MAX_PANEL_SHORTCUTS), decodePanelShortcuts(encodePanelShortcuts(noisy)))
    }

    @Test fun decode_exactlyTwelveStayTwelve_elevenStayEleven_thirteenLoseTheLast() {
        fun shortcuts(n: Int) = (1..n).map { PanelShortcut.Shortcut("com.a", "s$it", 0, "S$it") }
        assertEquals(11, decodePanelShortcuts(encodePanelShortcuts(shortcuts(11))).size)
        assertEquals(12, decodePanelShortcuts(encodePanelShortcuts(shortcuts(12))).size)
        assertEquals(shortcuts(12), decodePanelShortcuts(encodePanelShortcuts(shortcuts(13))))
    }

    @Test fun codec_keepsLabelsWithQuotesBackslashesAndUnicodeApart() {
        val awkward = listOf(
            PanelShortcut.Shortcut("com.a", "id/with%odd#chars", 0, "Say \"hi\" \\ bye"),
            PanelShortcut.Shortcut("com.a", "line", 10, "two\nlines \u00e9 \u03a9 \uD83D\uDE00"),
            PanelShortcut.App(AppKey("com.b", "com.b.Main\$Inner", 11)),
        )
        assertEquals(awkward, decodePanelShortcuts(encodePanelShortcuts(awkward)))
        assertEquals("[]", encodePanelShortcuts(emptyList()))
    }

    @Test fun ids_tellAppsShortcutsAndProfilesApart() {
        val ids = listOf(mail, workMail, compose, compose.copy(userSerial = 10), compose.copy(shortcutId = "other")).map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        // The same shortcut with another label is the same entry.
        assertEquals(compose.id, compose.copy(label = "Write").id)
        assertEquals(ShortcutAdded.Duplicate, addPanelShortcut(listOf(compose), compose.copy(label = "Write")))
    }

    @Test fun add_atElevenAdds_atTwelveIsFull_andARepeatIsADuplicateEvenWhenFull() {
        fun shortcuts(n: Int) = (1..n).map { PanelShortcut.Shortcut("com.a", "s$it", 0, "S$it") }
        val eleven = shortcuts(MAX_PANEL_SHORTCUTS - 1)
        assertEquals(MAX_PANEL_SHORTCUTS, (addPanelShortcut(eleven, mail) as ShortcutAdded.Added).entries.size)
        val full = shortcuts(MAX_PANEL_SHORTCUTS)
        assertEquals(ShortcutAdded.Full, addPanelShortcut(full, mail))
        assertEquals("the repeat is named first", ShortcutAdded.Duplicate, addPanelShortcut(full, full.first()))
    }

    @Test fun order_leftOutEntriesKeepTheirOrderAtTheEnd() {
        val list = listOf(mail, compose, workMail)
        assertEquals(list, orderPanelShortcuts(list, emptyList()))
        assertEquals(list, orderPanelShortcuts(list, listOf("nope")))
        assertEquals(listOf(workMail, mail, compose), orderPanelShortcuts(list, listOf(workMail.id)))
        assertEquals(emptyList<PanelShortcut>(), orderPanelShortcuts(emptyList(), listOf(mail.id)))
    }

    @Test fun remove_anEntryThatIsntThere_changesNothing() {
        val list = listOf(mail, compose)
        assertEquals(list, removePanelShortcut(list, "app:gone"))
        assertEquals(emptyList<PanelShortcut>(), removePanelShortcut(emptyList(), mail.id))
    }

    @Test fun shortcutsOf_aCardOfAnotherKind_hasNone_evenWithAList() {
        val extras = mapOf(SHORTCUTS_LIST_KEY to encodePanelShortcuts(listOf(mail)))
        assertEquals(listOf(mail), shortcutsOf(card.copy(extras = extras)))
        assertEquals(emptyList<PanelShortcut>(), shortcutsOf(PanelCard("p", PanelCardKind.PEOPLE, extras = extras)))
        assertEquals("no list", emptyList<PanelShortcut>(), shortcutsOf(card))
    }

    @Test fun editPanelShortcuts_findsTheCardAmongOthers_andLeavesTheirsAlone() {
        val first = PanelCard("s1", PanelCardKind.SHORTCUTS, position = 0)
        val second = PanelCard("s2", PanelCardKind.SHORTCUTS, position = 1)
        val cards = listOf(PanelCard("m", PanelCardKind.MEDIA), first, second)
        val edited = editPanelShortcuts(cards, "s2") { (addPanelShortcut(it, mail) as ShortcutAdded.Added).entries }!!
        assertEquals(cards[0], edited[0])
        assertEquals(first, edited[1])
        assertEquals(listOf(mail), shortcutsOf(edited[2]))
        // Emptying a card that had no list changes nothing but still succeeds.
        assertEquals(cards, editPanelShortcuts(cards, "s1") { emptyList() })
    }

    @Test fun editPanelShortcuts_handsTheTransformWhatIsStored_unreadableEntriesAlreadyLeftOut() {
        val stored = card.copy(extras = mapOf(SHORTCUTS_LIST_KEY to """[{"t":"app","k":"nonsense"},{"t":"app","k":"com.mail/com.mail.Main#0"}]"""))
        var seen: List<PanelShortcut>? = null
        editPanelShortcuts(listOf(stored), "s") { seen = it; null }
        assertEquals(listOf(mail), seen)
    }

    @Test fun addToPanel_landsOnTheNamedCard_orTheFirstShortcutsCardByPosition() {
        val late = PanelCard("late", PanelCardKind.SHORTCUTS, position = 3)
        val early = PanelCard("early", PanelCardKind.SHORTCUTS, position = 1)
        val cards = listOf(PanelCard("m", PanelCardKind.MEDIA, position = 0), late, early)
        assertEquals(early, shortcutsCardFor(cards, null))
        assertEquals(late, shortcutsCardFor(cards, "late"))
        assertEquals(early, shortcutsCardFor(cards, "early"))
    }

    @Test fun addToPanel_hasNoCard_whenTheNamedOneIsMissingOrOfAnotherKind_orThereIsNone() {
        val cards = listOf(PanelCard("m", PanelCardKind.MEDIA), PanelCard("p", PanelCardKind.PEOPLE), card)
        assertNull("missing", shortcutsCardFor(cards, "gone"))
        assertNull("another kind: no fallback to a shortcuts card", shortcutsCardFor(cards, "p"))
        assertNull("none in the panel", shortcutsCardFor(cards.take(2), null))
        assertNull("an empty panel", shortcutsCardFor(emptyList(), null))
        assertEquals(card, shortcutsCardFor(cards, "s"))
    }
}
