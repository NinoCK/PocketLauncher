package io.github.ninock.pocketlauncher.core.panel

/*
 * The left panel's pages (L20, L21): the panel is a stack of pages the user adds, removes and puts in order in
 * Settings › Panel › Pages, and swipes between. There can be any number of Cards and News pages (up to
 * [MAX_PANEL_PAGES]); each Cards page shows its own cards. Page 1 is the one nearest home: a swipe right on home opens
 * it, and each next page lies further left.
 *
 * Google's Discover can follow as the last page. The Google app draws it, either as an overlay window over home
 * (Google's launcher overlay, L19: it takes every touch once it shows and only says when it closes) or, where the
 * Google app no longer serves that overlay to PocketLauncher (Google app 17.82 and later refuses apps that aren't
 * system apps), as its own Discover screen, opened when the panel arrives on that page. Either way it is the last page.
 */

/** What a page of the left panel shows. [GOOGLE] is Google's own Discover (L19), always the last when it is on. */
enum class PanelPage {
    /** Cards: the page's own cards. */
    CARDS,

    /** PocketNews's headlines. */
    NEWS,

    /** Google's Discover, drawn by the Google app. */
    GOOGLE,
}

/**
 * One of the panel's own pages: what it shows ([kind], [PanelPage.CARDS] or [PanelPage.NEWS]) and its [id], unique
 * among the pages. A Cards page's id is what its cards name ([CARD_PAGE_KEY]).
 */
data class PanelPageEntry(val id: String, val kind: PanelPage)

/** The id of the first Cards page of a panel from before pages could be added: cards that name no page stay on it. */
const val DEFAULT_CARDS_PAGE_ID = "cards"

/** The id of the first News page of a panel from before pages could be added. */
const val DEFAULT_NEWS_PAGE_ID = "news"

/** The id of the page that stands for Google's Discover screen in a [PanelStack]. */
const val GOOGLE_PAGE_ID = "google"

/** Google's Discover as a page of [PanelStack.pages], when it opens as Google's own screen ([GoogleReach.SCREEN]). */
val GOOGLE_PAGE: PanelPageEntry = PanelPageEntry(GOOGLE_PAGE_ID, PanelPage.GOOGLE)

/** The most pages of our own a panel can have. */
const val MAX_PANEL_PAGES = 12

/**
 * The panel's own pages in order ([pages], Cards and News, any number of each), and whether Google's Discover follows
 * them ([google]). At least one page: our own, or Google's alone. Stored as one string ([encode]): each page
 * `+KIND:id` in order, then `+GOOGLE` or `-GOOGLE`. [decode] reads that and 2.3.0's `+CARDS,-NEWS,-GOOGLE`.
 */
data class PanelPages(val pages: List<PanelPageEntry>, val google: Boolean) {
    init {
        require(pages.none { it.kind == PanelPage.GOOGLE }) { "Google's Discover isn't one of our pages: $pages" }
        require(pages.map { it.id }.toSet().size == pages.size) { "page ids are unique: $pages" }
        require(pages.all { validPageId(it.id) }) { "page ids are short, plain text: $pages" }
        require(pages.isNotEmpty() || google) { "at least one page" }
    }

    /** Whether a page of [kind] is in the panel (for [PanelPage.GOOGLE]: whether Google's Discover follows). */
    fun isOn(kind: PanelPage): Boolean = if (kind == PanelPage.GOOGLE) google else pages.any { it.kind == kind }

    /** The Cards pages' ids, in order: each card is on one of them ([cardPageOf]). */
    val cardPageIds: List<String> get() = pages.filter { it.kind == PanelPage.CARDS }.map { it.id }

    fun page(id: String): PanelPageEntry? = pages.firstOrNull { it.id == id }

    /** Whether another page can be added (fewer than [MAX_PANEL_PAGES]). */
    val canAdd: Boolean get() = pages.size < MAX_PANEL_PAGES

    /**
     * A new page of [kind] (Cards or News) with the id [id], after our other pages (before Google's Discover);
     * unchanged when there are [MAX_PANEL_PAGES] already, or [id] is taken or unusable.
     */
    fun added(kind: PanelPage, id: String): PanelPages {
        require(kind != PanelPage.GOOGLE) { "Google's Discover is turned on, not added" }
        if (!canAdd || !validPageId(id) || id == GOOGLE_PAGE_ID || page(id) != null) return this
        return copy(pages = pages + PanelPageEntry(id, kind))
    }

    /** Whether the page [id] can be removed: it is there, and it isn't the only page (Google's Discover counts). */
    fun canRemove(id: String): Boolean = page(id) != null && (pages.size > 1 || google)

    /** The page [id] removed, when it [canRemove]; otherwise unchanged. A Cards page's cards go to the first left. */
    fun removed(id: String): PanelPages = if (canRemove(id)) copy(pages = pages.filter { it.id != id }) else this

    /** Whether the page [id] can move [by] places without passing either end (nothing passes Google's Discover). */
    fun canMove(id: String, by: Int): Boolean {
        val from = pages.indexOfFirst { it.id == id }
        return from >= 0 && by != 0 && from + by in pages.indices
    }

    /** The page [id] moved [by] places (negative: towards page 1), when it [canMove]; otherwise unchanged. */
    fun moved(id: String, by: Int): PanelPages {
        if (!canMove(id, by)) return this
        val list = pages.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        val page = list.removeAt(from)
        list.add(from + by, page)
        return copy(pages = list)
    }

    /** Google's Discover turned on or off as the last page; turning it off when it is the only page changes nothing. */
    fun withGoogle(on: Boolean): PanelPages = if (!on && pages.isEmpty()) this else copy(google = on)

    /**
     * The number the page [id]'s name carries when the panel has several pages of its kind ("Cards 2"): its place
     * among them from 1; null when it is the only one of its kind (or not a page).
     */
    fun numberOf(id: String): Int? {
        val page = page(id) ?: return null
        val same = pages.filter { it.kind == page.kind }
        return if (same.size > 1) same.indexOf(page) + 1 else null
    }

    fun encode(): String =
        (pages.map { "+${it.kind.name}:${it.id}" } + ((if (google) "+" else "-") + PanelPage.GOOGLE.name)).joinToString(",")

    companion object {
        /** Cards then News: what the panel was before it had pages (Both, the default mode). */
        val DEFAULT: PanelPages = PanelPages(
            listOf(PanelPageEntry(DEFAULT_CARDS_PAGE_ID, PanelPage.CARDS), PanelPageEntry(DEFAULT_NEWS_PAGE_ID, PanelPage.NEWS)),
            google = false,
        )

        private val CARDS_ONLY = PanelPages(listOf(PanelPageEntry(DEFAULT_CARDS_PAGE_ID, PanelPage.CARDS)), google = false)

        /** The pages that show what the old single setting [mode] showed (2.2.0's Settings › Panel). */
        fun fromMode(mode: PanelMode): PanelPages = when (mode) {
            PanelMode.CARDS -> CARDS_ONLY
            PanelMode.NEWS -> PanelPages(listOf(PanelPageEntry(DEFAULT_NEWS_PAGE_ID, PanelPage.NEWS)), google = false)
            PanelMode.BOTH -> DEFAULT
            PanelMode.GOOGLE -> PanelPages(emptyList(), google = true)
        }

        /**
         * The pages [stored]; while nothing is stored (a version before pages), those of the old mode setting
         * [legacyMode] (null when that isn't set either: the default). Any string reads: unknown kinds, unusable or
         * repeated ids and pages marked off (2.3.0 kept them, off) are dropped; a page without an id (2.3.0) gets its
         * kind's first id; a panel left with no page gets its Cards back.
         */
        fun decode(stored: String?, legacyMode: PanelMode? = null): PanelPages {
            if (stored.isNullOrBlank()) return legacyMode?.let(::fromMode) ?: DEFAULT
            val pages = ArrayList<PanelPageEntry>()
            var google: Boolean? = null
            for (token in stored.split(',')) {
                val text = token.trim()
                if (text.length < 2 || (text[0] != '+' && text[0] != '-')) continue
                val on = text[0] == '+'
                val name = text.substring(1).substringBefore(':')
                val kind = PanelPage.entries.firstOrNull { it.name == name } ?: continue
                if (kind == PanelPage.GOOGLE) {
                    if (google == null) google = on
                    continue
                }
                if (!on) continue
                val id = if (':' in text) text.substringAfter(':') else defaultId(kind)
                if (!validPageId(id) || id == GOOGLE_PAGE_ID || pages.any { it.id == id }) continue
                if (pages.size >= MAX_PANEL_PAGES) continue
                pages += PanelPageEntry(id, kind)
            }
            val withGoogle = google == true
            if (pages.isEmpty() && !withGoogle) return CARDS_ONLY
            return PanelPages(pages, withGoogle)
        }

        private fun defaultId(kind: PanelPage): String = when (kind) {
            PanelPage.CARDS -> DEFAULT_CARDS_PAGE_ID
            PanelPage.NEWS -> DEFAULT_NEWS_PAGE_ID
            PanelPage.GOOGLE -> GOOGLE_PAGE_ID
        }
    }
}

/** A page id that can be stored: 1 to 32 letters, digits, `-` and `_`. */
fun validPageId(id: String): Boolean = id.length in 1..32 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

/** How Google's Discover can be reached now. */
enum class GoogleReach {
    /** Not at all (no Google app), or not asked for. */
    NONE,

    /** As Google's overlay over home, which follows the finger (L19). */
    OVERLAY,

    /** As Google's own Discover screen, opened when the panel arrives on its page (the Google app refuses the overlay). */
    SCREEN,
}

/**
 * What the panel shows now: [pages], from page 1 on (empty only when Google's Discover overlay is the whole panel), and
 * whether Google's Discover overlay follows them ([google]), reached by a swipe right on the last of them. Google's
 * Discover screen is a page of its own, [GOOGLE_PAGE], the last.
 */
data class PanelStack(val pages: List<PanelPageEntry>, val google: Boolean) {
    /** Google's Discover overlay is the whole panel: home's swipe, Open panel and HOME go straight to it. */
    val googleAlone: Boolean get() = google && pages.isEmpty()

    /** The Cards pages' ids in the order shown: each card is on one of them ([cardPageOf]). */
    val cardPageIds: List<String> get() = pages.filter { it.kind == PanelPage.CARDS }.map { it.id }
}

/**
 * The panel [pages] make while PocketNews is as [feed] says (null: not checked yet) and Google's Discover can be
 * reached as [google] says:
 * - News pages are left out while PocketNews isn't installed at all ([FeedStatus.MISSING]) and a Cards page is there,
 *   rather than pages that can only ask for an app the user never installed. Too old or without the permission, they
 *   stay, and say what to do; with no Cards page they stay whatever the feed says (they explain what changed);
 * - Google's Discover follows only while it can be reached: as the overlay after our pages, or as its own page, last.
 *   When it can't, and it was the only page, a Cards page shows instead, so the panel's swipe never does nothing.
 */
fun panelStack(pages: PanelPages, feed: FeedStatus?, google: GoogleReach): PanelStack {
    val ours = pages.pages
    val kept = if (feed == FeedStatus.MISSING && ours.any { it.kind != PanelPage.NEWS }) ours.filter { it.kind != PanelPage.NEWS } else ours
    val reach = if (pages.google) google else GoogleReach.NONE
    return when {
        reach == GoogleReach.OVERLAY -> PanelStack(kept, google = true)
        reach == GoogleReach.SCREEN -> PanelStack(kept + GOOGLE_PAGE, google = false)
        kept.isNotEmpty() -> PanelStack(kept, google = false)
        else -> PanelStack(listOf(PanelPageEntry(DEFAULT_CARDS_PAGE_ID, PanelPage.CARDS)), google = false)
    }
}

/** Whether a page of [page]'s kind can be added (or Google's Discover turned on) now, and if not, why. */
data class PageChoice(val page: PanelPage, val canTurnOn: Boolean, val blockedBy: ModeBlock? = null)

/**
 * The page kinds' rows (L20, L21): Cards pages can always be added; News pages only while PocketNews is
 * [FeedStatus.READY]; Google's Discover can be turned on while the Google app can show it, as its overlay
 * ([GoogleFeedStatus.AVAILABLE]) or as its own screen ([googleScreen]). Otherwise they say what is missing. A page
 * already there can always be removed (unless it is the only one). [feed] and [google] null mean not checked yet.
 */
fun panelPageChoices(feed: FeedStatus?, google: GoogleFeedStatus?, googleScreen: Boolean = false): List<PageChoice> {
    val newsBlock = when (feed) {
        FeedStatus.READY -> null
        FeedStatus.MISSING -> ModeBlock.INSTALL_POCKETNEWS
        FeedStatus.TOO_OLD -> ModeBlock.UPDATE_POCKETNEWS
        FeedStatus.NO_PERMISSION -> ModeBlock.REINSTALL_LAUNCHER
        null -> ModeBlock.CHECKING
    }
    val googleBlock = when {
        google == GoogleFeedStatus.AVAILABLE || googleScreen -> null
        google == null -> ModeBlock.CHECKING
        else -> ModeBlock.INSTALL_GOOGLE_APP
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
