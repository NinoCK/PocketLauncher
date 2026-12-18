package io.github.ninock.pocketlauncher.core.panel

/*
 * The left panel's pages (L20): the panel is a stack of pages the user picks and puts in order in Settings › Panel ›
 * Pages, and swipes between. Page 1 is the one nearest home: a swipe right on home opens it, and each next page lies
 * further left. Google's Discover is drawn by the Google app in a window of its own, which takes every touch once it
 * shows and only says when it closes, so it can only be the last page: a swipe right on our last page slides it in,
 * and its own swipe left closes it onto that page again.
 */

/** A page of the left panel. [GOOGLE] is Google's own Discover panel (L19), always the last when it is on. */
enum class PanelPage(val onByDefault: Boolean) {
    /** The panel's cards. */
    CARDS(true),

    /** PocketNews's headlines. */
    NEWS(true),

    /** Google's Discover, drawn by the Google app. */
    GOOGLE(false),
}

/**
 * Every page, once each, in the order the user put them, each on or off; [PanelPage.GOOGLE] is always last. Stored as
 * one string ([encode]), each page `+NAME` when on and `-NAME` when off, in order. [decode] reads any string: unknown
 * names and repeats are dropped, pages it doesn't mention are added in their default state, Google is moved to the end,
 * and a stack with nothing on gets its Cards back, so the panel always has a page. A page's `:id` suffix (2.4.0 to
 * 2.4.2 stored `+CARDS:cards,+CARDS:3f9a…,+NEWS:news,-GOOGLE`, any number of each) is ignored: the first of each kind
 * counts, so those panels come back as the three pages, every card on the one Cards page.
 */
data class PanelPages(val order: List<PanelPage>, val on: Set<PanelPage>) {
    init {
        require(order.size == PanelPage.entries.size && order.toSet().size == order.size) { "every page exactly once: $order" }
        require(order.last() == PanelPage.GOOGLE) { "Google's Discover is the last page: $order" }
        require(on.isNotEmpty()) { "at least one page is on" }
    }

    fun isOn(page: PanelPage): Boolean = page in on

    /** The pages turned on, in order. */
    val shown: List<PanelPage> get() = order.filter { it in on }

    /** [page] turned on or off; turning off the only page on changes nothing. */
    fun turned(page: PanelPage, on: Boolean): PanelPages {
        val next = if (on) this.on + page else this.on - page
        return if (next.isEmpty()) this else copy(on = next)
    }

    /** Whether [page] can move [by] places: Google never moves, and nothing moves past it or past either end. */
    fun canMove(page: PanelPage, by: Int): Boolean {
        if (page == PanelPage.GOOGLE) return false
        val to = order.indexOf(page) + by
        return to in 0 until order.lastIndex && to != order.indexOf(page)
    }

    /** [page] moved [by] places (negative: towards page 1), when it [canMove]; otherwise unchanged. */
    fun moved(page: PanelPage, by: Int): PanelPages {
        if (!canMove(page, by)) return this
        val from = order.indexOf(page)
        val list = order.toMutableList()
        list.removeAt(from)
        list.add(from + by, page)
        return copy(order = list)
    }

    fun encode(): String = order.joinToString(",") { (if (it in on) "+" else "-") + it.name }

    companion object {
        /** Cards then News, both on: what the panel was before it had pages (Both, the default mode). */
        val DEFAULT: PanelPages = PanelPages(PanelPage.entries.toList(), PanelPage.entries.filter { it.onByDefault }.toSet())

        /** The pages that show what the old single setting [mode] showed (the setting the pages replace). */
        fun fromMode(mode: PanelMode): PanelPages = when (mode) {
            PanelMode.CARDS -> PanelPages(PanelPage.entries.toList(), setOf(PanelPage.CARDS))
            PanelMode.NEWS -> PanelPages(PanelPage.entries.toList(), setOf(PanelPage.NEWS))
            PanelMode.BOTH -> DEFAULT
            PanelMode.GOOGLE -> PanelPages(PanelPage.entries.toList(), setOf(PanelPage.GOOGLE))
        }

        /**
         * The pages [stored]; while nothing is stored (a version before pages), those of the old mode setting
         * [legacyMode] (null when that isn't set either: the default).
         */
        fun decode(stored: String?, legacyMode: PanelMode? = null): PanelPages {
            if (stored.isNullOrBlank()) return legacyMode?.let(::fromMode) ?: DEFAULT
            val order = ArrayList<PanelPage>()
            val on = HashSet<PanelPage>()
            for (token in stored.split(',')) {
                val text = token.trim()
                if (text.length < 2 || (text[0] != '+' && text[0] != '-')) continue
                val page = PanelPage.entries.firstOrNull { it.name == text.substring(1).substringBefore(':') } ?: continue
                if (page in order) continue
                order += page
                if (text[0] == '+') on += page
            }
            for (page in PanelPage.entries) {
                if (page !in order) {
                    order += page
                    if (page.onByDefault) on += page
                }
            }
            order.remove(PanelPage.GOOGLE)
            order += PanelPage.GOOGLE
            if (on.isEmpty()) on += PanelPage.CARDS
            return PanelPages(order, on)
        }
    }
}

/**
 * What the panel shows now: [pages], our own pages from page 1 on (empty only when Google's Discover is the whole
 * panel), and whether Google's Discover follows them ([google]), reached by a swipe right on the last of them.
 */
data class PanelStack(val pages: List<PanelPage>, val google: Boolean) {
    /** Google's Discover is the whole panel: home's swipe, Open panel and HOME go straight to it. */
    val googleAlone: Boolean get() = google && pages.isEmpty()
}

/**
 * The panel [pages] make while PocketNews is as [feed] says (null: not checked yet) and Google's Discover can be used
 * ([googleReady]):
 * - News is left out while PocketNews isn't installed at all ([FeedStatus.MISSING]) and another of our pages is on,
 *   rather than a page that can only ask for an app the user never installed. Too old or without the permission, it
 *   stays, and says what to do; the only page on, it stays whatever the feed says (it explains what changed);
 * - Google's Discover follows only while it can be used. When it can't, and it was the only page, the Cards show
 *   instead, so the panel's swipe never does nothing.
 */
fun panelStack(pages: PanelPages, feed: FeedStatus?, googleReady: Boolean): PanelStack {
    val ours = pages.shown.filter { it != PanelPage.GOOGLE }
    val kept = if (feed == FeedStatus.MISSING && ours.size > 1) ours - PanelPage.NEWS else ours
    val google = pages.isOn(PanelPage.GOOGLE) && googleReady
    return when {
        kept.isNotEmpty() -> PanelStack(kept, google)
        google -> PanelStack(emptyList(), google = true)
        else -> PanelStack(listOf(PanelPage.CARDS), google = false)
    }
}

/** One page's row in Settings › Panel › Pages: whether its switch can be turned on, and if not, why. */
data class PageChoice(val page: PanelPage, val canTurnOn: Boolean, val blockedBy: ModeBlock? = null)

/**
 * The pages' rows (L20): Cards can always be turned on; News only while PocketNews is [FeedStatus.READY]; Google only
 * while its panel is [GoogleFeedStatus.AVAILABLE] and the Google app hasn't refused it ([googleRefused]: Google app
 * 17.82 and later, L21). Otherwise they say what is missing. A page already on can always be turned off (unless it is
 * the only one). [feed] and [google] null mean not checked yet.
 */
fun panelPageChoices(feed: FeedStatus?, google: GoogleFeedStatus?, googleRefused: Boolean = false): List<PageChoice> {
    val newsBlock = when (feed) {
        FeedStatus.READY -> null
        FeedStatus.MISSING -> ModeBlock.INSTALL_POCKETNEWS
        FeedStatus.TOO_OLD -> ModeBlock.UPDATE_POCKETNEWS
        FeedStatus.NO_PERMISSION -> ModeBlock.REINSTALL_LAUNCHER
        null -> ModeBlock.CHECKING
    }
    val googleBlock = when (google) {
        GoogleFeedStatus.AVAILABLE -> if (googleRefused) ModeBlock.GOOGLE_REFUSED else null
        GoogleFeedStatus.NO_GOOGLE_APP -> ModeBlock.INSTALL_GOOGLE_APP
        GoogleFeedStatus.NO_BRIDGE -> ModeBlock.INSTALL_FEED_BRIDGE
        null -> ModeBlock.CHECKING
    }
    return PanelPage.entries.map { page ->
        val block = when (page) {
            PanelPage.CARDS -> null
            PanelPage.NEWS -> newsBlock
            PanelPage.GOOGLE -> googleBlock
        }
        PageChoice(page, canTurnOn = block == null, blockedBy = block)
    }
}

/**
 * Where a panel page swipe settles: from [position] (0 = page 1; fractional while between pages), flung at
 * [velocityPagesPerSec] (positive towards the later pages), among [count] pages. A fling past [FLING_PAGES_PER_SEC]
 * goes on to the next page in its direction, else the nearest page wins; never more than one page from [startPage],
 * where the swipe began.
 */
fun settlePage(position: Float, velocityPagesPerSec: Float, startPage: Int, count: Int): Int {
    val target = when {
        velocityPagesPerSec > FLING_PAGES_PER_SEC -> kotlin.math.floor(position).toInt() + 1
        velocityPagesPerSec < -FLING_PAGES_PER_SEC -> kotlin.math.ceil(position).toInt() - 1
        else -> kotlin.math.round(position).toInt()
    }
    return target.coerceIn(startPage - 1, startPage + 1).coerceIn(0, (count - 1).coerceAtLeast(0))
}

/** How fast a page swipe must be flung to go on to the next page, in pages (widths) per second. */
const val FLING_PAGES_PER_SEC = 0.6f
