package io.github.ninock.pocketlauncher.core.settings

import java.text.Normalizer
import java.util.Locale

/** One row the settings search can find: [key] identifies it to the caller; [title] and [summary] are what it shows. */
data class SearchEntry<K>(val key: K, val title: String, val summary: String? = null)

/**
 * The entries matching [query], best first. Matching ignores case and accents, and every word of the query must occur
 * somewhere in the title or the summary. Ranking:
 * 1. the title starts with the whole query;
 * 2. every query word starts a word of the title;
 * 3. every query word occurs in the title;
 * 4. the rest (found through the summary).
 *
 * Ties keep the order of [entries] (the catalogue's order). A blank query matches nothing.
 */
fun <K> searchSettings(entries: List<SearchEntry<K>>, query: String): List<SearchEntry<K>> {
    val folded = foldForSearch(query).trim()
    if (folded.isEmpty()) return emptyList()
    val words = folded.split(WHITESPACE).filter { it.isNotEmpty() }
    return entries.mapIndexedNotNull { index, entry ->
        val title = foldForSearch(entry.title)
        val summary = entry.summary?.let(::foldForSearch).orEmpty()
        if (!words.all { it in title || it in summary }) return@mapIndexedNotNull null
        val titleWords = title.split(NON_WORD).filter { it.isNotEmpty() }
        val rank = when {
            title.startsWith(folded) -> 0
            words.all { word -> titleWords.any { it.startsWith(word) } } -> 1
            words.all { it in title } -> 2
            else -> 3
        }
        Ranked(rank, index, entry)
    }.sortedWith(compareBy<Ranked<K>>({ it.rank }, { it.index })).map { it.entry }
}

/**
 * [text] in lower case with accents and other combining marks removed, so "Écran" matches "ecran" and "Άλμπουμ"
 * matches "αλμπουμ". The Greek final sigma folds to σ.
 */
fun foldForSearch(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")
        .lowercase(Locale.ROOT)
        .replace('ς', 'σ')

private class Ranked<K>(val rank: Int, val index: Int, val entry: SearchEntry<K>)

private val COMBINING_MARKS = Regex("\\p{Mn}+")
private val WHITESPACE = Regex("\\s+")
private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
