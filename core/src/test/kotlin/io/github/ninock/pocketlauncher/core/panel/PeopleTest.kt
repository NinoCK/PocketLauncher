package io.github.ninock.pocketlauncher.core.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeopleTest {
    private val ada = Person("a", "Ada Lovelace", "+44 20 7946 0001", "content://lookup/ada", hasPhoto = true)
    private val bob = Person("b", "Bob", "0123456789")
    private val card = PanelCard("p", PanelCardKind.PEOPLE)

    @Test fun codec_roundTripsEveryField() {
        assertEquals(listOf(ada, bob), decodePeople(encodePeople(listOf(ada, bob))))
    }

    @Test fun decode_readsDamageAsNobody_andSkipsBadEntries() {
        assertEquals(emptyList<Person>(), decodePeople(null))
        assertEquals(emptyList<Person>(), decodePeople(""))
        assertEquals(emptyList<Person>(), decodePeople("not json"))
        assertEquals(emptyList<Person>(), decodePeople("{\"a\":1}"))
        val raw = """[{"id":"a","name":"Ada","number":"1"},{"id":"","name":"No id","number":"2"},{"id":"c","name":"No number"},42,{"id":"a","name":"Again","number":"3"}]"""
        assertEquals(listOf(Person("a", "Ada", "1")), decodePeople(raw))
    }

    @Test fun decode_aMissingNameShowsTheNumber_unknownKeysAreIgnored() {
        assertEquals(listOf(Person("a", "555", "555")), decodePeople("""[{"id":"a","number":"555","future":true}]"""))
    }

    @Test fun decode_keepsAtMostEight() {
        val many = (1..12).map { Person("id$it", "P$it", "$it") }
        assertEquals(many.take(MAX_PEOPLE), decodePeople(encodePeople(many)))
    }

    @Test fun add_appendsUntilFull_andRefusesTheSameNumberOrContact() {
        val one = (addPerson(emptyList(), ada) as PersonAdded.Added).people
        assertEquals(listOf(ada), one)
        assertEquals(PersonAdded.Duplicate, addPerson(one, ada.copy(id = "x", lookupUri = null)))
        assertEquals(PersonAdded.Duplicate, addPerson(one, Person("y", "Ada L", "+442079460001")))
        assertEquals(PersonAdded.Duplicate, addPerson(one, Person("z", "Ada", "999", lookupUri = ada.lookupUri)))
        val full = (1..MAX_PEOPLE).map { Person("id$it", "P$it", "$it$it$it") }
        assertEquals(PersonAdded.Full, addPerson(full, bob))
    }

    @Test fun remove_andOrder() {
        val people = listOf(ada, bob, Person("c", "Cy", "3"))
        assertEquals(listOf("a", "c"), removePerson(people, "b").map { it.id })
        assertEquals(people, removePerson(people, "gone"))
        assertEquals(listOf("c", "a", "b"), orderPeople(people, listOf("c", "a", "b")).map { it.id })
        // Left-out people go last, unknown and repeated ids are ignored.
        assertEquals(listOf("b", "a", "c"), orderPeople(people, listOf("b", "zzz", "b")).map { it.id })
    }

    @Test fun names_firstNameAndInitial() {
        assertEquals("Ada", firstName("Ada Lovelace"))
        assertEquals("Ada", firstName("  Ada  "))
        assertEquals("555", firstName("555"))
        assertEquals("A", initialOf("ada"))
        assertEquals("Ε", initialOf("έλενα"))
        assertEquals("J", initialOf("\"Jo\""))
        assertEquals("?", initialOf("  "))
    }

    @Test fun editPeople_changesOnlyThatCard_andKeepsOtherKeys() {
        val other = PanelCard("q", PanelCardKind.PEOPLE)
        val withKey = card.copy(extras = mapOf("future.key" to "kept"))
        val cards = listOf(withKey, other, PanelCard("m", PanelCardKind.MEDIA))
        val edited = editPeople(cards, "p") { (addPerson(it, ada) as PersonAdded.Added).people }!!
        assertEquals(listOf(ada), peopleOf(edited[0]))
        assertEquals("kept", edited[0].extras["future.key"])
        assertEquals(other, edited[1])
        // The last person going takes the key with it, and nothing else.
        val emptied = editPeople(edited, "p") { removePerson(it, "a") }!!
        assertEquals(mapOf("future.key" to "kept"), emptied[0].extras)
    }

    @Test fun editPeople_declinesAMissingOrOtherCard_andADeclinedChange() {
        assertNull(editPeople(listOf(card), "gone") { it })
        assertNull(editPeople(listOf(PanelCard("m", PanelCardKind.MEDIA)), "m") { it })
        assertNull(editPeople(listOf(card), "p") { null })
        assertEquals(emptyList<Person>(), peopleOf(PanelCard("m", PanelCardKind.MEDIA, extras = mapOf(PEOPLE_LIST_KEY to encodePeople(listOf(ada))))))
    }

    @Test fun unusedPhotos_areTheOnesAnEditLetGo() {
        val noPhoto = card.copy(id = "q", extras = mapOf(PEOPLE_LIST_KEY to encodePeople(listOf(bob))))
        val before = listOf(card.copy(extras = mapOf(PEOPLE_LIST_KEY to encodePeople(listOf(ada, bob)))), noPhoto)
        assertEquals(setOf(peoplePhotoName("a")), unusedPhotos(before, listOf(before[1])))
        assertTrue(unusedPhotos(before, before).isEmpty())
        assertTrue(unusedPhotos(listOf(noPhoto), emptyList()).isEmpty())
    }

    @Test fun contentCards_canBeAddedMoreThanOnce_theOthersCant() {
        val ids = generateSequence(0) { it + 1 }.map { "n$it" }.iterator()
        val once = addContentCard(emptyList(), PanelCardKind.PEOPLE) { ids.next() }!!
        val twice = addContentCard(once, PanelCardKind.PEOPLE) { ids.next() }!!
        assertEquals(listOf("n0", "n1"), twice.map { it.id })
        assertEquals(listOf(0, 1), twice.map { it.position })
        assertNull(addContentCard(twice, PanelCardKind.MEDIA) { "x" })
        assertNull(addContentCard(twice, PanelCardKind.WIDGET) { "x" })
    }

    @Test fun decode_aPersonNeedsAnIdAndANumber_eachAlone() {
        val raw = """
            [{"id":"","name":"No id","number":"1"},
             {"id":"  ","name":"Blank id","number":"1"},
             {"id":"b","name":"No number","number":""},
             {"id":"c","name":"Blank number","number":"   "},
             {"id":"d","name":"Kept","number":"4"}]
        """.trimIndent()
        assertEquals(listOf(Person("d", "Kept", "4")), decodePeople(raw))
    }

    @Test fun decode_aBlankNameShowsTheNumber_aBlankLookupIsNone() {
        val raw = """[{"id":"a","name":"   ","number":"555 0100","lookup":"  "},{"id":"b","name":"Bo","number":"2","lookup":"content://lookup/bo","photo":true}]"""
        assertEquals(
            listOf(Person("a", "555 0100", "555 0100", null), Person("b", "Bo", "2", "content://lookup/bo", true)),
            decodePeople(raw),
        )
    }

    @Test fun decode_aNullLookup_isNone_andEntriesOfTheWrongShapeAreSkipped() {
        val raw = """[{"id":"a","name":"Ada","number":"1","lookup":null},{"id":"b","number":"2","photo":"yes"},[],"x",{"id":"c","number":"3"}]"""
        assertEquals(listOf(Person("a", "Ada", "1"), Person("c", "3", "3")), decodePeople(raw))
    }

    @Test fun decode_aBlankValueIsNobody_andSoIsAnyOtherKindOfJson() {
        for (raw in listOf("   ", "\n", "7", "null", "\"people\"", "[", "[{")) assertEquals(raw, emptyList<Person>(), decodePeople(raw))
        assertEquals(emptyList<Person>(), decodePeople("[]"))
    }

    @Test fun decode_atTheLimit_andPastIt_afterRepeatsAreDropped() {
        fun people(n: Int) = (1..n).map { Person("id$it", "P$it", "$it") }
        assertEquals(7, decodePeople(encodePeople(people(7))).size)
        assertEquals(8, decodePeople(encodePeople(people(8))).size)
        assertEquals(people(8), decodePeople(encodePeople(people(9))))
        // Repeated ids don't use up room: the first entry of an id wins and eight different people still come out.
        val noisy = people(3) + people(3).map { it.copy(name = "again") } + people(10).drop(3)
        assertEquals(people(8), decodePeople(encodePeople(noisy)))
    }

    @Test fun codec_roundTripsAwkwardTextExactly() {
        val awkward = listOf(
            Person("a", "O'Brien \"Bo\" \\ \u00e9\u03a9\uD83D\uDE00", "+1 (555) 010-0100", "content://com.android.contacts/contacts/lookup/0r1-2A%2F3B/1", true),
            Person("b", "two\nlines\ttab", "112"),
            Person("c", " padded ", "  7  "),
        )
        assertEquals(awkward, decodePeople(encodePeople(awkward)))
        assertEquals("[]", encodePeople(emptyList()))
    }

    @Test fun add_atSevenAdds_atEightIsFull_andADuplicateIsNamedBeforeFull() {
        fun people(n: Int) = (1..n).map { Person("id$it", "P$it", "${it}00$it") }
        assertEquals(MAX_PEOPLE, (addPerson(people(MAX_PEOPLE - 1), bob) as PersonAdded.Added).people.size)
        val full = people(MAX_PEOPLE)
        assertEquals(PersonAdded.Full, addPerson(full, bob))
        assertEquals(PersonAdded.Duplicate, addPerson(full, Person("z", "Same number", full.first().number)))
    }

    @Test fun add_numbersAreComparedWithoutSpacesDashesDotsAndBrackets_butNotWithoutThePlus() {
        val one = listOf(Person("a", "Ada", "+44 (20) 7946-0001"))
        assertEquals(PersonAdded.Duplicate, addPerson(one, Person("b", "Ada", "+442079460001")))
        assertEquals(PersonAdded.Duplicate, addPerson(one, Person("b", "Ada", "+44.20.7946.0001")))
        // The same digits without the country code's plus are another number.
        assertTrue(addPerson(one, Person("b", "Ada", "442079460001")) is PersonAdded.Added)
        assertTrue(addPerson(one, Person("b", "Ada", "020 7946 0001")) is PersonAdded.Added)
    }

    @Test fun add_twoPeopleWithoutALookup_areNotTheSameContact() {
        val noLookup = Person("a", "Ada", "111")
        val result = addPerson(listOf(noLookup), Person("b", "Bob", "222"))
        assertEquals(listOf("a", "b"), (result as PersonAdded.Added).people.map { it.id })
        // A person without a lookup is never matched by the lookup of another.
        assertTrue(addPerson(listOf(ada), Person("c", "Cy", "333", lookupUri = null)) is PersonAdded.Added)
        assertTrue(addPerson(listOf(ada), Person("c", "Cy", "333", lookupUri = "content://lookup/cy")) is PersonAdded.Added)
    }

    @Test fun add_toAnEmptyCard_adds() {
        assertEquals(listOf(bob), (addPerson(emptyList(), bob) as PersonAdded.Added).people)
    }

    @Test fun firstName_ofAnEmptyOrBlankName_isEmpty() {
        assertEquals("", firstName(""))
        assertEquals("", firstName("    "))
        assertEquals("Ada", firstName("Ada"))
        assertEquals("Ada", firstName("\tAda Lovelace King"))
    }

    @Test fun initialOf_skipsLeadingSymbols_dropsAccents_andFallsBackToAQuestionMark() {
        assertEquals("A", initialOf("  -ada"))
        assertEquals("7", initialOf("(7) Seven"))
        assertEquals("E", initialOf("\u00e9cole"))
        assertEquals("?", initialOf(""))
        assertEquals("?", initialOf("--- !!!"))
        assertEquals("?", initialOf("\uD83D\uDE00"))
    }

    @Test fun order_peopleLeftOutKeepTheirOrderAtTheEnd() {
        val people = listOf(ada, bob, Person("c", "Cy", "3"))
        assertEquals(people, orderPeople(people, emptyList()))
        assertEquals(emptyList<Person>(), orderPeople(emptyList(), listOf("a")))
        assertEquals(listOf("c", "a", "b"), orderPeople(people, listOf("c")).map { it.id })
    }

    @Test fun peoplePhotos_areNamedByTheirId() {
        assertEquals("abc-1.png", peoplePhotoName("abc-1"))
    }

    @Test fun unusedPhotos_areFoundForARemovedCard_aRemovedPerson_andAMovedPhotoIsKept() {
        val withPhotos = card.copy(extras = mapOf(PEOPLE_LIST_KEY to encodePeople(listOf(ada, ada.copy(id = "a2")))))
        // A removed card lets both photos go.
        assertEquals(setOf("a.png", "a2.png"), unusedPhotos(listOf(withPhotos), emptyList()))
        // A removed person lets only theirs go.
        val one = withPhotos.copy(extras = mapOf(PEOPLE_LIST_KEY to encodePeople(listOf(ada))))
        assertEquals(setOf("a2.png"), unusedPhotos(listOf(withPhotos), listOf(one)))
        // A person who moves to another people card keeps their photo.
        val other = PanelCard("q", PanelCardKind.PEOPLE, extras = mapOf(PEOPLE_LIST_KEY to encodePeople(listOf(ada.copy(id = "a2")))))
        assertEquals(emptySet<String>(), unusedPhotos(listOf(withPhotos), listOf(other, one)))
        // A card of another kind uses no photos, whatever its extras say.
        val notPeople = PanelCard("m", PanelCardKind.MEDIA, extras = withPhotos.extras)
        assertEquals(emptySet<String>(), unusedPhotos(listOf(notPeople), emptyList()))
        assertEquals(emptySet<String>(), unusedPhotos(emptyList(), listOf(withPhotos)))
    }

    @Test fun editPeople_changesTheRightCard_whenSeveralArePeopleCards() {
        val first = PanelCard("p1", PanelCardKind.PEOPLE, extras = mapOf(PEOPLE_LIST_KEY to encodePeople(listOf(bob))))
        val second = PanelCard("p2", PanelCardKind.PEOPLE)
        val edited = editPeople(listOf(first, second), "p2") { (addPerson(it, ada) as PersonAdded.Added).people }!!
        assertEquals(first, edited[0])
        assertEquals(listOf(ada), peopleOf(edited[1]))
        // A change that leaves an empty card without a list is still a change the caller can store.
        assertEquals(listOf(first, second), editPeople(listOf(first, second), "p2") { emptyList() })
    }
}
