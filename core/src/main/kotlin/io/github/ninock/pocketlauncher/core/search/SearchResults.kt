package io.github.ninock.pocketlauncher.core.search

/**
 * What the built-in search shows for [query]: the matching [apps], best first, the [shortcuts] of apps that match
 * (listed under the apps), and the [calculation] when the query is arithmetic. A blank query has none of them. [scope] is what was searched besides the text (the drawer's tab, say), null
 * when there is only one place to search.
 */
data class SearchResults<T>(
    val query: String,
    val apps: List<Match<T>>,
    val calculation: Calculation?,
    val scope: Any? = null,
    val shortcuts: List<Match<ShortcutLabel>> = emptyList(),
) {
    /** The query as typed, trimmed: what "Search the web" searches for. Empty for a blank query. */
    val webQuery: String get() = query.trim()

    val blank: Boolean get() = webQuery.isEmpty()

    /**
     * These results when they are for [text], what the field shows now, in [scope]; null while they still belong to
     * an earlier query or another scope (they are worked out a moment behind the field, and behind a tab switch), so
     * nothing stale is drawn.
     */
    fun forText(text: String, scope: Any? = null): SearchResults<T>? = takeIf { query == text && this.scope == scope }

    /**
     * What to show while the user types [text] in [scope]: these results when they are for it; otherwise [lastShown]
     * (the rows on screen for the keystroke before) when it is for a non-blank query in the same scope, so the rows
     * update in place when the new results land instead of blinking out for a frame. Null for a blank [text], and while
     * nothing for this scope has been shown yet (a reopened search never flashes an old query's rows).
     */
    fun forTyping(text: String, scope: Any?, lastShown: SearchResults<T>?): SearchResults<T>? =
        forText(text, scope) ?: lastShown?.takeIf { text.isNotBlank() && !it.blank && it.scope == scope }

    companion object {
        fun <T> empty(): SearchResults<T> = SearchResults("", emptyList(), null)
    }
}

/**
 * The search results for [query] over [index] (searched as [scope]), at most [limit] apps, and with [shortcuts] given
 * (L10), the app shortcuts that match ([matchShortcuts]).
 */
fun <T> searchApps(
    query: String,
    index: AppIndex<T>,
    limit: Int = Int.MAX_VALUE,
    scope: Any? = null,
    shortcuts: ShortcutIndex? = null,
): SearchResults<T> {
    if (query.isBlank()) return SearchResults(query, emptyList(), null, scope)
    val apps = index.search(query, limit)
    return SearchResults(query, apps, calculate(query), scope, matchShortcuts(query, shortcuts, apps))
}

/** What Enter in the search field does. */
sealed interface EnterAction<out T> {
    /** Launch the top hit. */
    data class Launch<T>(val item: T) : EnterAction<T>

    /** No app matched: search the web for [query]. */
    data class Web(val query: String) : EnterAction<Nothing>
}

/**
 * Enter launches the top hit (spec §5.3); with no app matched, it searches the web when [webAvailable] (an app
 * handles web searches); otherwise, or for a blank query, it does nothing (null).
 */
fun <T> enterAction(results: SearchResults<T>, webAvailable: Boolean): EnterAction<T>? {
    if (results.blank) return null
    results.apps.firstOrNull()?.let { return EnterAction.Launch(it.item) }
    return if (webAvailable) EnterAction.Web(results.webQuery) else null
}
