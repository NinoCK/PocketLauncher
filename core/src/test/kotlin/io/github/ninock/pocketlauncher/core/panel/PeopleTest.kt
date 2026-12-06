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
}
