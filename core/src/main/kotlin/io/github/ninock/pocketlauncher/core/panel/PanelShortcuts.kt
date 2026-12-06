package io.github.ninock.pocketlauncher.core.panel

import io.github.ninock.pocketlauncher.core.apps.AppKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/*
 * The shortcuts card (L14): a small grid of apps and app shortcuts the user picked, kept in the card's extras under
 * [SHORTCUTS_LIST_KEY]. It holds what the picks are (an app's key, a shortcut's package, id and profile, and the
 * shortcut's label, which the launcher can't ask for once the app is gone); icons and app labels come from the same
 * places as on home.
 */

/** The shortcuts card's key in [PanelCard.extras]: its entries as a JSON array. */
const val SHORTCUTS_LIST_KEY = "shortcuts.list"

/** The most entries one card holds: a grid of four columns and three rows. */
const val MAX_PANEL_SHORTCUTS = 12

/** One entry of a shortcuts card. [id] is its identity on the card; [packageName] and [userSerial] say which app it belongs to. */
sealed interface PanelShortcut {
    val id: String
    val packageName: String
    val userSerial: Long

    /** An app, opened as from home. */
    data class App(val key: AppKey) : PanelShortcut {
        override val id: String get() = "app:" + key.flatten()
        override val packageName: String get() = key.packageName
        override val userSerial: Long get() = key.userSerial
    }

    /** A pinned or published app shortcut; [label] is its name as the picker showed it. */
    data class Shortcut(
        override val packageName: String,
        val shortcutId: String,
        override val userSerial: Long,
        val label: String,
    ) : PanelShortcut {
        override val id: String get() = "shortcut:$packageName/$shortcutId#$userSerial"
    }
}

@Serializable
private class StoredShortcut(
    val t: String = "",
    val k: String = "",
    val p: String = "",
    val i: String = "",
    val u: Long = 0,
    val l: String = "",
)

private val json = Json { ignoreUnknownKeys = true }

/**
 * The entries stored in [raw] (a card's [SHORTCUTS_LIST_KEY] value): an unreadable value reads as none, an entry that
 * can't be read is skipped, a repeated entry is kept once, and at most [MAX_PANEL_SHORTCUTS] are kept.
 */
fun decodePanelShortcuts(raw: String?): List<PanelShortcut> {
    if (raw.isNullOrBlank()) return emptyList()
    val array = try {
        json.parseToJsonElement(raw) as? JsonArray
    } catch (_: Exception) {
        null
    } ?: return emptyList()
    val seen = HashSet<String>()
    return array.mapNotNull(::entry).filter { seen.add(it.id) }.take(MAX_PANEL_SHORTCUTS)
}

private fun entry(element: JsonElement): PanelShortcut? {
    val stored = try {
        json.decodeFromJsonElement(StoredShortcut.serializer(), element)
    } catch (_: Exception) {
        return null
    }
    return when (stored.t) {
        "app" -> AppKey.parse(stored.k)?.let { PanelShortcut.App(it) }
        "shortcut" -> if (stored.p.isBlank() || stored.i.isBlank()) null else PanelShortcut.Shortcut(stored.p, stored.i, stored.u, stored.l.ifBlank { stored.i })
        else -> null
    }
}

/** [entries] as the text kept in a card's [SHORTCUTS_LIST_KEY]. */
fun encodePanelShortcuts(entries: List<PanelShortcut>): String = json.encodeToString(
    ListSerializer(StoredShortcut.serializer()),
    entries.map {
        when (it) {
            is PanelShortcut.App -> StoredShortcut(t = "app", k = it.key.flatten())
            is PanelShortcut.Shortcut -> StoredShortcut(t = "shortcut", p = it.packageName, i = it.shortcutId, u = it.userSerial, l = it.label)
        }
    },
)

/** The entries on [card] (none for a card of another kind, or one with no readable list). */
fun shortcutsOf(card: PanelCard): List<PanelShortcut> =
    if (card.kind == PanelCardKind.SHORTCUTS) decodePanelShortcuts(card.extras[SHORTCUTS_LIST_KEY]) else emptyList()

/**
 * [entries] without those whose app is gone: [installed] says whether an app (a package in a profile) is still there.
 * Apps that were uninstalled drop out of the card; what they were stays stored until the card is next edited.
 */
fun stillInstalled(entries: List<PanelShortcut>, installed: (packageName: String, userSerial: Long) -> Boolean): List<PanelShortcut> =
    entries.filter { installed(it.packageName, it.userSerial) }

/** The outcome of [addPanelShortcut]. */
sealed interface ShortcutAdded {
    /** The entry is on the card, last; this is the card's new list. */
    data class Added(val entries: List<PanelShortcut>) : ShortcutAdded

    /** The card holds [MAX_PANEL_SHORTCUTS] already. */
    data object Full : ShortcutAdded

    /** The card has this entry already. */
    data object Duplicate : ShortcutAdded
}

/** [entries] with [entry] added at the end, unless the card is full or has it already. */
fun addPanelShortcut(entries: List<PanelShortcut>, entry: PanelShortcut): ShortcutAdded = when {
    entries.any { it.id == entry.id } -> ShortcutAdded.Duplicate
    entries.size >= MAX_PANEL_SHORTCUTS -> ShortcutAdded.Full
    else -> ShortcutAdded.Added(entries + entry)
}

/** [entries] without the entry [id]. */
fun removePanelShortcut(entries: List<PanelShortcut>, id: String): List<PanelShortcut> = entries.filter { it.id != id }

/** [entries] in the order [ids] gives; entries it leaves out keep their places at the end, ids that aren't there are ignored. */
fun orderPanelShortcuts(entries: List<PanelShortcut>, ids: List<String>): List<PanelShortcut> {
    val byId = entries.associateBy { it.id }
    val ordered = ids.distinct().mapNotNull { byId[it] }
    return ordered + entries.filter { it !in ordered }
}

/**
 * [cards] with the shortcuts card [id]'s entries changed by [transform] (given the entries as stored, null to decline);
 * null when there is no such shortcuts card or [transform] declined. Every other extras key of the card is kept; an
 * empty list removes the key.
 */
fun editPanelShortcuts(cards: List<PanelCard>, id: String, transform: (List<PanelShortcut>) -> List<PanelShortcut>?): List<PanelCard>? {
    val card = cards.firstOrNull { it.id == id && it.kind == PanelCardKind.SHORTCUTS } ?: return null
    val next = transform(shortcutsOf(card)) ?: return null
    val extras = if (next.isEmpty()) card.extras - SHORTCUTS_LIST_KEY else card.extras + (SHORTCUTS_LIST_KEY to encodePanelShortcuts(next))
    return cards.map { if (it === card) it.copy(extras = extras) else it }
}

/**
 * The shortcuts card an "Add to panel" lands on: the card [cardId] when it is one, else (for null) the first shortcuts
 * card in the panel's order; null when there is none.
 */
fun shortcutsCardFor(cards: List<PanelCard>, cardId: String?): PanelCard? =
    if (cardId != null) {
        cards.firstOrNull { it.id == cardId && it.kind == PanelCardKind.SHORTCUTS }
    } else {
        cards.sortedBy { it.position }.firstOrNull { it.kind == PanelCardKind.SHORTCUTS }
    }
