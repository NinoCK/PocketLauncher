package io.github.ninock.pocketlauncher.core.search

import java.text.Normalizer
import java.util.Locale

/** How a label matched a query; results rank in this order (spec §5.3). */
enum class MatchKind {
    /** The label starts with the query: "cal" in "Calendar". */
    PREFIX,

    /** The query starts a later word ("cal" in "Google Calendar", "tube" in "YouTube"), or each query word starts a word in order. */
    WORD_START,

    /** The query occurs inside a word: "end" in "Calendar". */
    SUBSTRING,

    /** The query runs across word starts: "ym" in "YouTube Music", "gcal" in "Google Calendar". */
    INITIALS,

    /** The start of a word with one typo (a letter wrong, missing, extra or swapped), for queries of 3+ letters. */
    TYPO,
}

/**
 * How [label][LabelMatch] matched: its [kind], and the matched parts as [ranges] of the original label's char indexes
 * (inclusive, in order, never overlapping), for highlighting.
 */
data class LabelMatch(val kind: MatchKind, val ranges: List<IntRange>)

/** [item] matched as [match]. */
data class Match<T>(val item: T, val match: LabelMatch) {
    val kind: MatchKind get() = match.kind
    val ranges: List<IntRange> get() = match.ranges
}

/**
 * The launcher's app matcher. Matching ignores case and accents (Greek tonos and dialytika included, and the final
 * sigma), and results rank by [MatchKind]: prefix, then word start, then substring, then initials, then one-typo
 * matches. Typo matches are listed only when nothing matched better, so a short query isn't drowned in near misses.
 * Within a kind, the earlier match, then the shorter label, then the order of the items wins.
 *
 * Labels are folded once, when the index is built (off the main thread for a full app list); each [search] only
 * folds the query.
 */
class AppIndex<T>(items: List<T>, label: (T) -> String) {
    private val entries: List<Entry<T>> = items.map { Entry(it, FoldedLabel(label(it))) }

    /** The items matching [query], best first, at most [limit]. A blank query matches nothing. */
    fun search(query: String, limit: Int = Int.MAX_VALUE): List<Match<T>> {
        val q = Query.of(query) ?: return emptyList()
        val ranked = ArrayList<Ranked<T>>()
        entries.forEachIndexed { index, entry ->
            entry.label.match(q, allowTypo = false)?.let { ranked += Ranked(entry.item, it, entry.label.original.length, index) }
        }
        if (ranked.isEmpty()) {
            entries.forEachIndexed { index, entry ->
                entry.label.typo(q)?.let { ranked += Ranked(entry.item, it, entry.label.original.length, index) }
            }
        }
        return ranked.sortedWith(RANKING).take(limit).map { Match(it.item, it.match) }
    }

    private class Entry<T>(val item: T, val label: FoldedLabel)

    private class Ranked<T>(val item: T, val match: LabelMatch, val length: Int, val index: Int)

    private companion object {
        val RANKING = compareBy<Ranked<*>>({ it.match.kind.ordinal }, { it.match.ranges.first().first }, { it.length }, { it.index })
    }
}

/** How [label] matches [query], or null; with [allowTypo], a one-typo match counts too. For a single label. */
fun matchLabel(query: String, label: String, allowTypo: Boolean = true): LabelMatch? {
    val q = Query.of(query) ?: return null
    val folded = FoldedLabel(label)
    return folded.match(q, allowTypo = false) ?: if (allowTypo) folded.typo(q) else null
}

/**
 * [text] folded for matching: lower case, accents and other combining marks removed, the final sigma as σ. Each
 * folded char remembers which char of [text] it came from, so matches map back for highlighting.
 */
internal class Folded(val original: String) {
    val text: String
    private val origin: IntArray

    init {
        val out = StringBuilder(original.length)
        val from = ArrayList<Int>(original.length)
        var i = 0
        while (i < original.length) {
            val cp = original.codePointAt(i)
            val n = Character.charCount(cp)
            val piece = Normalizer.normalize(original.substring(i, i + n), Normalizer.Form.NFD).lowercase(Locale.ROOT)
            for (ch in piece) {
                if (Character.getType(ch) == Character.NON_SPACING_MARK.toInt()) continue
                out.append(if (ch == 'ς') 'σ' else ch)
                from += i
            }
            i += n
        }
        text = out.toString()
        origin = from.toIntArray()
    }

    /** The original char index folded char [index] came from. */
    fun originOf(index: Int): Int = origin[index]

    /**
     * Folded chars [start] until [end] as an inclusive range of the original's chars: a surrogate pair is kept whole,
     * and combining marks that follow the last letter (a decomposed accent) are taken along.
     */
    fun originalRange(start: Int, end: Int): IntRange {
        val first = origin[start]
        val lastOrigin = origin[end - 1]
        var last = lastOrigin + Character.charCount(original.codePointAt(lastOrigin)) - 1
        while (last + 1 < original.length && isMark(original[last + 1])) last++
        return first..last
    }

    private fun isMark(c: Char): Boolean = when (Character.getType(c)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> false
    }
}

/** A folded query: the whole text with runs of spaces made single, its words, and the text without spaces. */
internal class Query private constructor(val text: String, val words: List<String>, val compact: String) {
    companion object {
        fun of(raw: String): Query? {
            val words = Folded(raw).text.split(SPACES).filter { it.isNotEmpty() }
            if (words.isEmpty()) return null
            return Query(words.joinToString(" "), words, words.joinToString(""))
        }
    }
}

internal class FoldedLabel(val original: String) {
    private val folded = Folded(original)
    private val text = folded.text

    /** Where each word starts and ends (exclusive) in the folded text: after a separator, or at a camelCase hump. */
    private val words: List<IntRange> = run {
        val starts = text.indices.filter { isWordStart(it) }
        starts.mapIndexed { k, start ->
            var end = start
            val limit = starts.getOrElse(k + 1) { text.length }
            while (end < limit && Character.isLetterOrDigit(text[end])) end++
            start until end.coerceAtLeast(start + 1)
        }
    }

    private fun isWordStart(i: Int): Boolean {
        if (!Character.isLetterOrDigit(text[i])) return false
        if (i == 0 || !Character.isLetterOrDigit(text[i - 1])) return true
        // camelCase: "YouTube", "WhatsApp". Compares the original chars the two folded ones came from.
        val here = folded.originOf(i)
        val before = folded.originOf(i - 1)
        return here != before && Character.isUpperCase(original[here]) && Character.isLowerCase(original[before])
    }

    private fun range(start: Int, length: Int) = folded.originalRange(start, start + length)

    fun match(q: Query, allowTypo: Boolean): LabelMatch? =
        prefix(q) ?: wordStart(q) ?: substring(q) ?: initials(q) ?: if (allowTypo) typo(q) else null

    private fun prefix(q: Query): LabelMatch? =
        if (text.startsWith(q.text)) LabelMatch(MatchKind.PREFIX, listOf(range(0, q.text.length))) else null

    private fun wordStart(q: Query): LabelMatch? {
        words.firstOrNull { it.first > 0 && text.startsWith(q.text, it.first) }?.let {
            return LabelMatch(MatchKind.WORD_START, listOf(range(it.first, q.text.length)))
        }
        if (q.words.size < 2) return null
        // Each query word starts a word of the label, in order: "goo cal" in "Google Calendar".
        val ranges = ArrayList<IntRange>()
        var from = 0
        for (word in q.words) {
            val at = words.firstOrNull { it.first >= from && text.startsWith(word, it.first) } ?: return null
            ranges += range(at.first, word.length)
            from = at.first + word.length
        }
        return LabelMatch(MatchKind.WORD_START, ranges)
    }

    private fun substring(q: Query): LabelMatch? {
        val at = text.indexOf(q.text)
        if (at >= 0) return LabelMatch(MatchKind.SUBSTRING, listOf(range(at, q.text.length)))
        if (q.words.size < 2) return null
        // Every query word occurs, in order and apart.
        val ranges = ArrayList<IntRange>()
        var from = 0
        for (word in q.words) {
            val found = text.indexOf(word, from)
            if (found < 0) return null
            ranges += range(found, word.length)
            from = found + word.length
        }
        return LabelMatch(MatchKind.SUBSTRING, ranges)
    }

    /**
     * The query, without its spaces, as runs taken from the starts of successive words (skipping words allowed). The
     * search remembers where it already failed, so a long pasted query against a label of many words stays quick, and
     * it recurses at most once per word of the label.
     */
    private fun initials(q: Query): LabelMatch? {
        val compact = q.compact
        if (compact.length < 2 || words.size < 2) return null
        // More letters than the label's words hold can't be taken from them.
        if (compact.length > words.sumOf { it.last - it.first + 1 }) return null
        val pieces = ArrayList<IntRange>()
        val failed = HashSet<Long>()
        fun from(queryAt: Int, wordAt: Int): Boolean {
            if (queryAt == compact.length) return pieces.size >= 2
            val state = queryAt.toLong() shl 32 or wordAt.toLong()
            if (state in failed) return false
            for (k in wordAt until words.size) {
                val word = words[k]
                var length = minOf(word.last - word.first + 1, compact.length - queryAt)
                // The longest run first, so "gcal" highlights "G…Cal…", not "G…C…a…l".
                while (length >= 1) {
                    if (text.regionMatches(word.first, compact, queryAt, length)) {
                        pieces += range(word.first, length)
                        if (from(queryAt + length, k + 1)) return true
                        pieces.removeAt(pieces.lastIndex)
                    }
                    length--
                }
            }
            failed += state
            return false
        }
        return if (from(0, 0)) LabelMatch(MatchKind.INITIALS, pieces.toList()) else null
    }

    /** The start of a word within one edit (substitution, insertion, deletion or swap) of the query. */
    fun typo(q: Query): LabelMatch? {
        val needle = q.text
        if (needle.count { Character.isLetterOrDigit(it) } < TYPO_MIN_LETTERS) return null
        for (word in words) {
            for (length in intArrayOf(needle.length, needle.length + 1, needle.length - 1)) {
                if (length <= 0 || word.first + length > text.length) continue
                val candidate = text.substring(word.first, word.first + length)
                if (withinOneEdit(needle, candidate)) return LabelMatch(MatchKind.TYPO, listOf(range(word.first, length)))
            }
        }
        return null
    }
}

/**
 * True when [a] and [b] differ by at most one edit: a substituted, inserted or deleted char, or two neighbours
 * swapped (optimal string alignment distance ≤ 1).
 */
internal fun withinOneEdit(a: String, b: String): Boolean {
    if (a == b) return true
    val la = a.length
    val lb = b.length
    if (kotlin.math.abs(la - lb) > 1) return false
    var i = 0
    while (i < la && i < lb && a[i] == b[i]) i++
    return when {
        la == lb -> a.substring(i + 1) == b.substring(i + 1) ||
            (i + 1 < la && a[i] == b[i + 1] && a[i + 1] == b[i] && a.substring(i + 2) == b.substring(i + 2))
        la > lb -> a.substring(i + 1) == b.substring(i)
        else -> a.substring(i) == b.substring(i + 1)
    }
}

private const val TYPO_MIN_LETTERS = 3
private val SPACES = Regex("\\s+")
