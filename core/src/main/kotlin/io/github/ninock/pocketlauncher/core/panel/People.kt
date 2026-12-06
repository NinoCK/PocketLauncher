package io.github.ninock.pocketlauncher.core.panel

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import java.text.Normalizer

/*
 * The people card (L14): up to [MAX_PEOPLE] people, each copied out of the contact the system's picker handed over,
 * kept in the card's extras under [PEOPLE_LIST_KEY]. The launcher holds no contacts permission, so it keeps only what
 * the card shows and runs: the name, the number to dial, the contact's lookup URI (to open the contact) and, when the
 * contact had one, a small photo saved in the app's own files.
 */

/** The people card's key in [PanelCard.extras]: its people as a JSON array. */
const val PEOPLE_LIST_KEY = "people.list"

/** The most people one card holds. */
const val MAX_PEOPLE = 8

/**
 * One person on a people card. [id] names the saved photo ([peoplePhotoName]) and is this person's identity on the card;
 * [number] is what Call and Message use; [lookupUri] is the contact's lookup URI, null when the picker gave none;
 * [hasPhoto] is true when a photo was saved for [id].
 */
data class Person(
    val id: String,
    val name: String,
    val number: String,
    val lookupUri: String? = null,
    val hasPhoto: Boolean = false,
)

@Serializable
private class StoredPerson(
    val id: String = "",
    val name: String = "",
    val number: String = "",
    val lookup: String? = null,
    val photo: Boolean = false,
)

private val json = Json { ignoreUnknownKeys = true }

/** The saved photo's file name (in the app's `people` folder) for the person [id]. */
fun peoplePhotoName(id: String): String = "$id.png"

/**
 * The people stored in [raw] (a card's [PEOPLE_LIST_KEY] value): an unreadable value reads as nobody, an entry without
 * an id, a name or a number is skipped (a person's id is unique on the card: its first entry wins), and at most
 * [MAX_PEOPLE] are kept.
 */
fun decodePeople(raw: String?): List<Person> {
    if (raw.isNullOrBlank()) return emptyList()
    val array = try {
        json.parseToJsonElement(raw) as? JsonArray
    } catch (_: Exception) {
        null
    } ?: return emptyList()
    val seen = HashSet<String>()
    return array.mapNotNull(::person)
        .filter { seen.add(it.id) }
        .take(MAX_PEOPLE)
}

private fun person(element: JsonElement): Person? {
    val stored = try {
        json.decodeFromJsonElement(StoredPerson.serializer(), element)
    } catch (_: Exception) {
        return null
    }
    if (stored.id.isBlank() || stored.number.isBlank()) return null
    return Person(stored.id, stored.name.ifBlank { stored.number }, stored.number, stored.lookup?.takeIf { it.isNotBlank() }, stored.photo)
}

/** [people] as the text kept in a card's [PEOPLE_LIST_KEY]. */
fun encodePeople(people: List<Person>): String = json.encodeToString(
    ListSerializer(StoredPerson.serializer()),
    people.map { StoredPerson(it.id, it.name, it.number, it.lookupUri, it.hasPhoto) },
)

/** The people on [card] (nobody for a card of another kind, or one with no readable list). */
fun peopleOf(card: PanelCard): List<Person> =
    if (card.kind == PanelCardKind.PEOPLE) decodePeople(card.extras[PEOPLE_LIST_KEY]) else emptyList()

/** The outcome of [addPerson]. */
sealed interface PersonAdded {
    /** The person is on the card, last; this is the card's new list. */
    data class Added(val people: List<Person>) : PersonAdded

    /** The card holds [MAX_PEOPLE] already. */
    data object Full : PersonAdded

    /** Someone with the same number, or the same contact, is on the card. */
    data object Duplicate : PersonAdded
}

/** [people] with [person] added at the end, unless the card is full or already has that number or contact. */
fun addPerson(people: List<Person>, person: Person): PersonAdded = when {
    people.any { it.number.sameNumberAs(person.number) || (person.lookupUri != null && it.lookupUri == person.lookupUri) } -> PersonAdded.Duplicate
    people.size >= MAX_PEOPLE -> PersonAdded.Full
    else -> PersonAdded.Added(people + person)
}

/** [people] without the person [id]. */
fun removePerson(people: List<Person>, id: String): List<Person> = people.filter { it.id != id }

/** [people] in the order [ids] gives; people it leaves out keep their places at the end, ids that aren't there are ignored. */
fun orderPeople(people: List<Person>, ids: List<String>): List<Person> {
    val byId = people.associateBy { it.id }
    val ordered = ids.distinct().mapNotNull { byId[it] }
    return ordered + people.filter { it !in ordered }
}

/** The first name shown under a person's avatar: the name up to its first space. */
fun firstName(name: String): String = name.trim().substringBefore(' ').ifEmpty { name.trim() }

/** The letter on a person's avatar without a photo: the first letter or digit of the name, upper case and without an accent; "?" for none. */
fun initialOf(name: String): String {
    val first = name.firstOrNull { it.isLetterOrDigit() } ?: return "?"
    return Normalizer.normalize(first.toString(), Normalizer.Form.NFD).first().uppercaseChar().toString()
}

/** True when both are the same phone number once spaces, dashes, dots and brackets are ignored. */
private fun String.sameNumberAs(other: String): Boolean = digitsAndPlus() == other.digitsAndPlus()

private fun String.digitsAndPlus(): String = filter { it.isDigit() || it == '+' }

/**
 * [cards] with the people card [id]'s list changed by [transform] (given its current people, null to decline); null when
 * there is no such people card or [transform] declined. Every other extras key of the card is kept; an empty list
 * removes the key.
 */
fun editPeople(cards: List<PanelCard>, id: String, transform: (List<Person>) -> List<Person>?): List<PanelCard>? {
    val card = cards.firstOrNull { it.id == id && it.kind == PanelCardKind.PEOPLE } ?: return null
    val next = transform(peopleOf(card)) ?: return null
    val extras = if (next.isEmpty()) card.extras - PEOPLE_LIST_KEY else card.extras + (PEOPLE_LIST_KEY to encodePeople(next))
    return cards.map { if (it === card) it.copy(extras = extras) else it }
}

/** The photo file names the people cards in [cards] use. */
private fun photosUsedBy(cards: List<PanelCard>): Set<String> =
    cards.flatMapTo(HashSet()) { card -> peopleOf(card).filter { it.hasPhoto }.map { peoplePhotoName(it.id) } }

/**
 * The saved photos an edit of the panel from [before] to [after] no longer needs: those the people cards of [before]
 * used and the ones of [after] don't. A removed card's, or a removed person's, to be deleted.
 */
fun unusedPhotos(before: List<PanelCard>, after: List<PanelCard>): Set<String> = photosUsedBy(before) - photosUsedBy(after)
