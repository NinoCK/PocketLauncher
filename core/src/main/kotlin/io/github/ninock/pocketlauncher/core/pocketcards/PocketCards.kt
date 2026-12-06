package io.github.ninock.pocketlauncher.core.pocketcards

/**
 * The launcher's constants for the Pocket cards contract, version 1 (`docs/contracts/pocket-cards.md`, L13): the names
 * the other Pocket apps (PocketNews, PocketConnect, PocketRemote, PocketSearch) use to offer small cards that the left
 * panel draws in its own style. Each app keeps its own copy of these names; there is no shared library.
 */
object PocketCardsContract {
    /** The contract version this launcher speaks: sent as [KEY_VERSION] with every `cards` call. */
    const val VERSION = 1

    /** The intent action of a provider's `<intent-filter>`, found with `queryIntentContentProviders` (and in `<queries>`). */
    const val ACTION_POCKET_CARDS = "io.github.ninock.pocket.action.POCKET_CARDS"

    /** A provider's authority is its application id plus this, so debug and release builds each have their own. */
    const val AUTHORITY_SUFFIX = ".pocketcards"

    /** The Pocket cards authority of the build whose application id is [applicationId]. */
    fun authority(applicationId: String): String = applicationId + AUTHORITY_SUFFIX

    /** The one call (`ContentResolver.call`), off the main thread. */
    const val METHOD_CARDS = "cards"

    /** The path a provider notifies (`content://<authority>/cards`) when what its cards show changes. */
    const val PATH_CARDS = "cards"

    /** An Int: the launcher's version in the call's extras, the provider's in its reply. */
    const val KEY_VERSION = "version"

    /** In the reply: every card offered now, an `ArrayList<Bundle>` in the provider's order. Empty: switched off. */
    const val KEY_CARDS = "cards"

    const val CARD_ID = "id"
    const val CARD_TITLE = "title"
    const val CARD_SUBTITLE = "subtitle"
    const val CARD_ICON = "icon"
    const val CARD_INTENT = "intent"
    const val CARD_LINES = "lines"
    const val CARD_ACTIONS = "actions"
    const val CARD_EMPTY = "empty"
    const val CARD_AVAILABLE = "available"

    const val LINE_TEXT = "text"
    const val LINE_SECONDARY = "secondary"
    const val LINE_ICON = "icon"
    const val LINE_IMAGE = "image"
    const val LINE_INTENT = "intent"

    const val ACTION_LABEL = "label"
    const val ACTION_ICON = "icon"
    const val ACTION_INTENT = "intent"

    /** The most cards a provider offers; more are left out, in its order. */
    const val MAX_CARDS = 4

    /** The most lines a card shows; more are left out. */
    const val MAX_LINES = 5

    /** The most action buttons a card shows; more are left out. */
    const val MAX_ACTIONS = 4

    /** The longest side of a line's thumbnail, in pixels: larger images are drawn from a copy scaled down to it. */
    const val MAX_IMAGE_PX = 256

    /** How long the launcher waits for a `cards` reply before it keeps what it had (the contract's 2-second limit). */
    const val CALL_TIMEOUT_MS = 2_000L

    /** A panel card of kind `POCKET` keeps its provider's authority under this key of `PanelCard.extras`. */
    const val EXTRA_AUTHORITY = "pocket.authority"

    /** A panel card of kind `POCKET` keeps its card's id under this key of `PanelCard.extras`. */
    const val EXTRA_CARD = "pocket.card"
}

/**
 * One line of a card: its [text], [secondary] smaller text, a leading glyph [icon] (tinted), a trailing thumbnail
 * [image], and what a tap on it sends ([intent]; none: the line isn't tappable). [I] is the drawable form of an icon
 * and [P] a `PendingIntent`: `:core` can't name Android's types, so the app chooses them.
 */
data class PocketCardLine<out I : Any, out P : Any>(
    val text: String,
    val secondary: String? = null,
    val icon: I? = null,
    val image: I? = null,
    val intent: P? = null,
)

/** One of a card's buttons: its [label], a glyph [icon] (tinted), and what a tap sends ([intent], always there). */
data class PocketCardAction<out I : Any, out P : Any>(val label: String, val icon: I? = null, val intent: P)

/**
 * A card a provider offers. [id] is stable within the provider (the panel stores it); [title] and [subtitle] head it,
 * with its [icon] (null: the provider app's own icon); a tap on the header sends [intent]. Then up to
 * [PocketCardsContract.MAX_LINES] [lines] (or the [empty] text without any) and up to
 * [PocketCardsContract.MAX_ACTIONS] [actions], which are dimmed and can't be tapped while not [available].
 */
data class PocketCard<out I : Any, out P : Any>(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val icon: I? = null,
    val intent: P? = null,
    val lines: List<PocketCardLine<I, P>> = emptyList(),
    val actions: List<PocketCardAction<I, P>> = emptyList(),
    val empty: String? = null,
    val available: Boolean = true,
)

/**
 * A provider's answer to `cards`: its contract [version] and the [cards] it offers now. No cards means the provider's
 * "Show cards in PocketLauncher" switch is off ([switchedOff]): the contract's only way to say so.
 */
data class PocketCardsReply<out I : Any, out P : Any>(val version: Int, val cards: List<PocketCard<I, P>>) {
    val switchedOff: Boolean get() = cards.isEmpty()
}

/** One Bundle of a reply as `:core` reads it: the value under [key] as it came, of any type; null when absent. */
fun interface ReplyBundle {
    fun value(key: String): Any?
}

/**
 * What the values of a reply are, for the types `:core` can't name. The app answers for Android's: a nested `Bundle`
 * (a card, a line, an action), an `Icon` (drawn, so [I] is what the panel draws) and a `PendingIntent` ([P]). Each
 * returns null for a value that isn't one, or that the launcher won't take.
 */
interface ReplyTypes<out I : Any, out P : Any> {
    fun bundle(value: Any): ReplyBundle?

    fun icon(value: Any): I?

    fun intent(value: Any): P?
}

/**
 * Reads a provider's reply to `cards` (the contract's tables), defensively, since it comes from another app:
 * - every value's type is checked, and a value of the wrong type reads as absent (strings may be any `CharSequence`);
 * - a card without an id or a title, a line without text, an action without a label or an intent is left out, and of
 *   cards with the same id only the first is kept;
 * - at most [PocketCardsContract.MAX_CARDS] cards, [PocketCardsContract.MAX_LINES] lines and
 *   [PocketCardsContract.MAX_ACTIONS] actions, the first ones in the provider's order;
 * - blank optional texts read as absent, `available` reads as true unless it is the Boolean false, and keys this
 *   version doesn't know are never read.
 *
 * Null when it isn't a reply the launcher can use: no reply, no `version` Int of at least 1, no `cards` list, or a list
 * that holds entries but not one usable card (an empty list is a real answer: the provider is switched off).
 */
fun <I : Any, P : Any> parseCardsReply(reply: ReplyBundle?, types: ReplyTypes<I, P>): PocketCardsReply<I, P>? {
    if (reply == null) return null
    val version = reply.value(PocketCardsContract.KEY_VERSION) as? Int ?: return null
    if (version < PocketCardsContract.VERSION) return null
    val entries = reply.value(PocketCardsContract.KEY_CARDS) as? List<*> ?: return null
    val cards = entries.asSequence()
        .mapNotNull { entry -> entry?.let(types::bundle)?.let { cardOf(it, types) } }
        .distinctBy { it.id }
        .take(PocketCardsContract.MAX_CARDS)
        .toList()
    if (cards.isEmpty() && entries.isNotEmpty()) return null
    return PocketCardsReply(version, cards)
}

private fun <I : Any, P : Any> cardOf(bundle: ReplyBundle, types: ReplyTypes<I, P>): PocketCard<I, P>? {
    val id = (bundle.value(PocketCardsContract.CARD_ID) as? CharSequence)?.toString()?.takeIf { it.isNotBlank() } ?: return null
    val title = textOf(bundle.value(PocketCardsContract.CARD_TITLE)) ?: return null
    return PocketCard(
        id = id,
        title = title,
        subtitle = textOf(bundle.value(PocketCardsContract.CARD_SUBTITLE)),
        icon = bundle.value(PocketCardsContract.CARD_ICON)?.let(types::icon),
        intent = bundle.value(PocketCardsContract.CARD_INTENT)?.let(types::intent),
        lines = entriesOf(bundle.value(PocketCardsContract.CARD_LINES), types, PocketCardsContract.MAX_LINES) { lineOf(it, types) },
        actions = entriesOf(bundle.value(PocketCardsContract.CARD_ACTIONS), types, PocketCardsContract.MAX_ACTIONS) { actionOf(it, types) },
        empty = textOf(bundle.value(PocketCardsContract.CARD_EMPTY)),
        available = bundle.value(PocketCardsContract.CARD_AVAILABLE) != false,
    )
}

private fun <I : Any, P : Any> lineOf(bundle: ReplyBundle, types: ReplyTypes<I, P>): PocketCardLine<I, P>? {
    val text = textOf(bundle.value(PocketCardsContract.LINE_TEXT)) ?: return null
    return PocketCardLine(
        text = text,
        secondary = textOf(bundle.value(PocketCardsContract.LINE_SECONDARY)),
        icon = bundle.value(PocketCardsContract.LINE_ICON)?.let(types::icon),
        image = bundle.value(PocketCardsContract.LINE_IMAGE)?.let(types::icon),
        intent = bundle.value(PocketCardsContract.LINE_INTENT)?.let(types::intent),
    )
}

private fun <I : Any, P : Any> actionOf(bundle: ReplyBundle, types: ReplyTypes<I, P>): PocketCardAction<I, P>? {
    val label = textOf(bundle.value(PocketCardsContract.ACTION_LABEL)) ?: return null
    val intent = bundle.value(PocketCardsContract.ACTION_INTENT)?.let(types::intent) ?: return null
    return PocketCardAction(label, bundle.value(PocketCardsContract.ACTION_ICON)?.let(types::icon), intent)
}

/** The usable entries of the list [value] (bundles [read] doesn't refuse), the first [max] of them; none when it isn't a list. */
private fun <I : Any, P : Any, T : Any> entriesOf(value: Any?, types: ReplyTypes<I, P>, max: Int, read: (ReplyBundle) -> T?): List<T> {
    val entries = value as? List<*> ?: return emptyList()
    return entries.asSequence().mapNotNull { entry -> entry?.let(types::bundle)?.let(read) }.take(max).toList()
}

/** A text value, trimmed; null when it is absent, not text, or blank. */
private fun textOf(value: Any?): String? = (value as? CharSequence)?.toString()?.trim()?.takeIf { it.isNotEmpty() }

/**
 * The size, in pixels, an icon of [width] × [height] is drawn at for the panel: its own, scaled down to keep its long
 * side within [PocketCardsContract.MAX_IMAGE_PX] (the contract's thumbnail limit, so a larger bitmap never costs more
 * memory than that), and a [fallback] square for a drawable without a size of its own.
 */
fun imageSize(width: Int, height: Int, fallback: Int): Pair<Int, Int> {
    val max = PocketCardsContract.MAX_IMAGE_PX
    if (width <= 0 || height <= 0) return fallback.coerceIn(1, max).let { it to it }
    val longest = maxOf(width, height)
    if (longest <= max) return width to height
    return (width.toLong() * max / longest).toInt().coerceAtLeast(1) to (height.toLong() * max / longest).toInt().coerceAtLeast(1)
}
