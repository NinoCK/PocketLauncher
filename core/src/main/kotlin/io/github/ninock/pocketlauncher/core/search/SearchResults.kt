package io.github.ninock.pocketlauncher.core.search

/**
 * What the built-in search shows for [query]: the matching [apps], best first, and the [calculation] when the query is
 * arithmetic. A blank query has neither.
 */
data class SearchResults<T>(val query: String, val apps: List<Match<T>>, val calculation: Calculation?) {
    /** The query as typed, trimmed: what "Search the web" searches for. Empty for a blank query. */
    val webQuery: String get() = query.trim()

    val blank: Boolean get() = webQuery.isEmpty()

    /**
     * These results when they are for [text], what the field shows now; null while they still belong to an earlier
     * query (they are worked out a moment behind the field), so nothing stale is drawn.
     */
    fun forText(text: String): SearchResults<T>? = takeIf { query == text }

    companion object {
        fun <T> empty(): SearchResults<T> = SearchResults("", emptyList(), null)
    }
}

/** The search results for [query] over [index], at most [limit] apps. */
fun <T> searchApps(query: String, index: AppIndex<T>, limit: Int = Int.MAX_VALUE): SearchResults<T> {
    if (query.isBlank()) return SearchResults(query, emptyList(), null)
    return SearchResults(query, index.search(query, limit), calculate(query))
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
