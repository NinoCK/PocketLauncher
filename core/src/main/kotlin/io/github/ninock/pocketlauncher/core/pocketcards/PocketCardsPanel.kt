package io.github.ninock.pocketlauncher.core.pocketcards

import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.panel.addPanelCard

/** The Pocket card a panel card of kind `POCKET` shows: its provider's [authority] and the card's [cardId] there. */
data class PocketCardRef(val authority: String, val cardId: String)

/**
 * [card]'s Pocket card, read from its extras ([PocketCardsContract.EXTRA_AUTHORITY], [PocketCardsContract.EXTRA_CARD]);
 * null for another kind of card, or when either is missing or blank (the card then shows as no longer available).
 */
fun pocketCardRef(card: PanelCard): PocketCardRef? {
    if (card.kind != PanelCardKind.POCKET) return null
    val authority = card.extras[PocketCardsContract.EXTRA_AUTHORITY]?.takeIf { it.isNotBlank() } ?: return null
    val cardId = card.extras[PocketCardsContract.EXTRA_CARD]?.takeIf { it.isNotBlank() } ?: return null
    return PocketCardRef(authority, cardId)
}

/** Whether the panel's [cards] show [ref] already. */
fun hasPocketCard(cards: List<PanelCard>, ref: PocketCardRef): Boolean = cards.any { pocketCardRef(it) == ref }

/** [cards] with a new card showing [ref] at the end ("Add card"); null when the panel shows it already. */
fun addPocketCard(cards: List<PanelCard>, ref: PocketCardRef, newId: () -> String): List<PanelCard>? {
    if (hasPocketCard(cards, ref)) return null
    val extras = mapOf(PocketCardsContract.EXTRA_AUTHORITY to ref.authority, PocketCardsContract.EXTRA_CARD to ref.cardId)
    return addPanelCard(cards, PanelCard(newId(), PanelCardKind.POCKET, extras = extras))
}

/** What the launcher has of one provider's cards, kept between calls. */
sealed interface ProviderCards<out I : Any, out P : Any> {
    /** Asked, not answered yet, with nothing earlier to show. */
    data object Loading : ProviderCards<Nothing, Nothing>

    /** The last good answer: the [cards] offered then (none: the provider is switched off). */
    data class Answered<out I : Any, out P : Any>(val cards: List<PocketCard<I, P>>) : ProviderCards<I, P>

    /**
     * The provider couldn't be read (the call threw, was refused, took longer than [PocketCardsContract.CALL_TIMEOUT_MS],
     * or the reply was unusable), and there is no earlier answer to keep showing.
     */
    data object Unreadable : ProviderCards<Nothing, Nothing>
}

/** As a call starts: what was there stays shown; with nothing yet, [ProviderCards.Loading]. */
fun <I : Any, P : Any> whileAsking(previous: ProviderCards<I, P>?): ProviderCards<I, P> = previous ?: ProviderCards.Loading

/**
 * After a call that got [reply] (null: it failed): the new answer; on a failure the last good answer is kept (the
 * contract's rule), and only without one is the provider [ProviderCards.Unreadable].
 */
fun <I : Any, P : Any> afterCall(previous: ProviderCards<I, P>?, reply: PocketCardsReply<I, P>?): ProviderCards<I, P> = when {
    reply != null -> ProviderCards.Answered(reply.cards)
    previous is ProviderCards.Answered -> previous
    else -> ProviderCards.Unreadable
}

/** What a panel card of kind `POCKET` shows. */
sealed interface PocketCardStatus<out I : Any, out P : Any> {
    /** Its provider hasn't been found or answered yet: a calm placeholder. */
    data object Loading : PocketCardStatus<Nothing, Nothing>

    /** The [card] itself. */
    data class Shown<out I : Any, out P : Any>(val card: PocketCard<I, P>) : PocketCardStatus<I, P>

    /** Its provider offers no cards: its "Show cards in PocketLauncher" switch is off. */
    data object SwitchedOff : PocketCardStatus<Nothing, Nothing>

    /** Its provider (or its app) is gone, or no longer offers this card: "No longer available", with Remove. */
    data object Gone : PocketCardStatus<Nothing, Nothing>

    /** Its provider couldn't be read and there is no earlier answer: a quiet "Couldn't load". */
    data object Unreadable : PocketCardStatus<Nothing, Nothing>
}

/**
 * What the panel card showing [ref] shows (null [ref]: its extras are unreadable), given the authorities of the
 * providers found on the phone ([providers]; null until they have been looked for) and what the launcher has of the
 * provider's cards ([cards]; null when it hasn't asked yet).
 */
fun <I : Any, P : Any> pocketCardStatus(ref: PocketCardRef?, providers: Set<String>?, cards: ProviderCards<I, P>?): PocketCardStatus<I, P> {
    if (ref == null) return PocketCardStatus.Gone
    if (providers == null) return PocketCardStatus.Loading
    if (ref.authority !in providers) return PocketCardStatus.Gone
    return when (cards) {
        null, ProviderCards.Loading -> PocketCardStatus.Loading
        ProviderCards.Unreadable -> PocketCardStatus.Unreadable
        is ProviderCards.Answered -> if (cards.cards.isEmpty()) {
            PocketCardStatus.SwitchedOff
        } else {
            cards.cards.firstOrNull { it.id == ref.cardId }?.let { PocketCardStatus.Shown(it) } ?: PocketCardStatus.Gone
        }
    }
}

/** A card "Add card" offers: [card] as [ref], and whether the panel shows it already ([added]). */
data class PocketCardChoice<out I : Any, out P : Any>(val ref: PocketCardRef, val card: PocketCard<I, P>, val added: Boolean)

/** The cards of the provider [authority] that "Add card" lists, in the provider's order, each marked when [panel] shows it. */
fun <I : Any, P : Any> pocketCardChoices(authority: String, cards: List<PocketCard<I, P>>, panel: List<PanelCard>): List<PocketCardChoice<I, P>> =
    cards.map { card ->
        val ref = PocketCardRef(authority, card.id)
        PocketCardChoice(ref, card, hasPocketCard(panel, ref))
    }
