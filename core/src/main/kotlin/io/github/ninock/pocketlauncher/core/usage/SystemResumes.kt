package io.github.ninock.pocketlauncher.core.usage

import java.util.TreeSet

/**
 * The system's resume events the launcher keeps in memory (never on disk) for [recentApps] and [suggestedApps]: only
 * those of the last [lookbackMillis], and at most [maxEvents], the oldest dropped first. Reading the same event twice
 * (reads overlap on purpose) keeps one. Not thread-safe: the caller serialises access.
 */
class SystemResumes(
    private val lookbackMillis: Long = LOOKBACK_MILLIS,
    private val maxEvents: Int = MAX_EVENTS,
) {
    private val events = TreeSet<UsageEvent>(compareBy<UsageEvent> { it.atMillis }.thenBy { it.packageName })

    /** Keeps [event] (a repeat of one already kept changes nothing). */
    fun add(event: UsageEvent) {
        events.add(event)
        if (events.size > maxEvents) events.pollFirst()
    }

    /** Forgets what is older than the look-back, counted from [nowMillis]. */
    fun prune(nowMillis: Long) {
        val oldest = nowMillis - lookbackMillis
        while (events.isNotEmpty() && events.first().atMillis < oldest) events.pollFirst()
    }

    fun clear() = events.clear()

    /** Every kept event, oldest first. */
    fun all(): List<UsageEvent> = events.toList()

    /** Each package's newest event, ordered by package name (so the list only changes when an app's place does). */
    fun latestPerPackage(): List<UsageEvent> =
        events.groupBy { it.packageName }.map { (_, list) -> list.last() }.sortedBy { it.packageName }

    companion object {
        /** A week: the system keeps little more, and the suggestions' half-life is a few days of it. */
        const val LOOKBACK_MILLIS = 7L * 24 * 60 * 60 * 1000

        /** A busy phone resumes an app a few thousand times a week; this bounds memory whatever the system returns. */
        const val MAX_EVENTS = 5_000
    }
}
