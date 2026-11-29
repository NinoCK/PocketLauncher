package io.github.ninock.pocketlauncher.core.searchbar

/*
 * The search bar's items (batch I, change 8): small buttons and chips on the bar, on the side opposite its hint. The
 * user turns each on or off and puts them in order in Settings › Search bar; at most [MAX_VISIBLE_ITEMS] show at once.
 */

/** Where home's search bar sits: under the status bar above the pages, or below the dock (the default). */
enum class SearchBarPosition { TOP, BOTTOM }

/** One of the search bar's items, with whether it is on before the user changes anything. */
enum class SearchBarItem(val onByDefault: Boolean) {
    /** The temperature and an icon of the conditions; a tap shows the forecast. */
    WEATHER(false),

    /** A microphone: the system's speech recogniser, its text searched like typed text. */
    VOICE(true),

    /** Today's date, such as "Sun 29"; a tap opens the calendar at today. */
    DATE(false),

    /** The flashlight, on and off. */
    FLASHLIGHT(false),

    /** A gear that opens the launcher's settings. */
    SETTINGS(false),
}

/** The most items the bar shows at once; items turned on past these stay hidden (the settings say so). */
const val MAX_VISIBLE_ITEMS = 3

/** How an item stands, for its row in the settings. */
enum class ItemState {
    /** Turned off. */
    OFF,

    /** Turned on, and on the bar. */
    SHOWN,

    /** Turned on, but [MAX_VISIBLE_ITEMS] items before it already fill the bar. */
    HIDDEN_BY_LIMIT,

    /** Can't work on this phone (no speech recogniser, no flash): never on the bar, whatever its switch says. */
    UNAVAILABLE,
}

/**
 * Every item, once each, in the order the user put them, each on or off. Stored as one string ([encode]): the items
 * in order, each `+NAME` when on and `-NAME` when off. [decode] reads any string: unknown names (from a newer version)
 * and repeats are dropped, and items it doesn't mention (new in this version) are added at the end in their default
 * state, so every item is always there exactly once.
 */
data class SearchBarItems(val order: List<SearchBarItem>, val on: Set<SearchBarItem>) {
    init {
        require(order.size == SearchBarItem.entries.size && order.toSet().size == order.size) { "every item exactly once: $order" }
    }

    fun isOn(item: SearchBarItem): Boolean = item in on

    /** [item] turned on or off. */
    fun turned(item: SearchBarItem, on: Boolean): SearchBarItems = copy(on = if (on) this.on + item else this.on - item)

    /** [item] moved [by] places (negative: towards the start), stopping at either end. */
    fun moved(item: SearchBarItem, by: Int): SearchBarItems {
        val from = order.indexOf(item)
        val to = (from + by).coerceIn(0, order.lastIndex)
        if (from == to) return this
        val list = order.toMutableList()
        list.removeAt(from)
        list.add(to, item)
        return copy(order = list)
    }

    fun encode(): String = order.joinToString(",") { (if (it in on) "+" else "-") + it.name }

    /**
     * The items the bar shows, in order: those turned on that can work here ([available]), the first
     * [MAX_VISIBLE_ITEMS] of them.
     */
    fun visible(available: (SearchBarItem) -> Boolean): List<SearchBarItem> =
        order.filter { it in on && available(it) }.take(MAX_VISIBLE_ITEMS)

    /** How [item] stands: see [ItemState]. */
    fun stateOf(item: SearchBarItem, available: (SearchBarItem) -> Boolean): ItemState = when {
        !available(item) -> ItemState.UNAVAILABLE
        item !in on -> ItemState.OFF
        item in visible(available) -> ItemState.SHOWN
        else -> ItemState.HIDDEN_BY_LIMIT
    }

    companion object {
        /** Every item in its default order and state. */
        val DEFAULT: SearchBarItems = SearchBarItems(SearchBarItem.entries.toList(), SearchBarItem.entries.filter { it.onByDefault }.toSet())

        fun decode(stored: String?): SearchBarItems {
            if (stored.isNullOrBlank()) return DEFAULT
            val order = ArrayList<SearchBarItem>()
            val on = HashSet<SearchBarItem>()
            for (token in stored.split(',')) {
                val text = token.trim()
                if (text.length < 2 || (text[0] != '+' && text[0] != '-')) continue
                val item = SearchBarItem.entries.firstOrNull { it.name == text.substring(1) } ?: continue
                if (item in order) continue
                order += item
                if (text[0] == '+') on += item
            }
            for (item in SearchBarItem.entries) {
                if (item !in order) {
                    order += item
                    if (item.onByDefault) on += item
                }
            }
            return SearchBarItems(order, on)
        }
    }
}
