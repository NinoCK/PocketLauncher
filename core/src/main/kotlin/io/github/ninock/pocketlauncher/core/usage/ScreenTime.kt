package io.github.ninock.pocketlauncher.core.usage

import java.time.Instant
import java.time.ZoneId

/*
 * The screen-time card's arithmetic (release 2, L16): foreground time worked out from the system's usage events. The
 * Android side only turns each `UsageEvents.Event` into a [ForegroundEvent]; what counts as time on screen is decided
 * here, so overlaps, missing end events and the day's edges are tested on the JVM.
 */

/** What a usage event says about the screen. */
enum class ForegroundEventType {
    /** An activity came to the foreground. */
    RESUMED,

    /** An activity left the foreground (paused or stopped). */
    PAUSED,

    /** The screen went off, or the phone shut down: nothing is in the foreground any more. */
    SCREEN_OFF,
}

/** One usage event: [className] of [packageName] had [type] at [timeMillis]. A [ForegroundEventType.SCREEN_OFF] names no app. */
data class ForegroundEvent(val packageName: String, val className: String, val type: ForegroundEventType, val timeMillis: Long)

/** How long one app was in the foreground. */
data class AppTime(val packageName: String, val millis: Long)

/**
 * Screen time over a window: [totalMillis] with the screen on and some app in the foreground (time in two apps at once,
 * as in split screen, counts once), and [apps], each app's own foreground time, longest first.
 */
data class ScreenTime(val totalMillis: Long, val apps: List<AppTime>) {
    /** The [count] apps with the most time. */
    fun top(count: Int): List<AppTime> = apps.take(count)

    companion object {
        val NONE = ScreenTime(0L, emptyList())
    }
}

/** How far before midnight the card reads events, so an app opened late in the evening and still in use at midnight counts. */
const val SCREEN_TIME_LOOKBACK_MILLIS = 6L * 60 * 60 * 1000

/** The start of the local day containing [nowMillis] in [zone] (epoch ms); daylight-saving days have 23 or 25 hours. */
fun startOfDayMillis(nowMillis: Long, zone: ZoneId): Long =
    Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

/**
 * The foreground time of each app and the total, between [windowStart] and [windowEnd] (epoch ms), from [events] in any
 * order (they may begin before the window: what happened earlier only decides what was open when it began). Packages in
 * [excluded] (the launcher itself) count for nothing.
 *
 * An app is in the foreground from its first resumed activity to the pause of its last one. A span still open at the
 * end of the window ends there, an open one is closed by a screen-off event, a pause for an activity that was never
 * seen resumed is ignored, and a resume repeated without a pause changes nothing; so a missing end event costs the
 * time up to the next screen-off or the end of the window, never more.
 */
fun foregroundTime(events: List<ForegroundEvent>, windowStart: Long, windowEnd: Long, excluded: Set<String> = emptySet()): ScreenTime {
    if (windowEnd <= windowStart) return ScreenTime.NONE
    val spans = HashMap<String, MutableList<LongRange>>()
    val resumed = HashMap<String, MutableSet<String>>()
    val openedAt = HashMap<String, Long>()

    fun close(pkg: String, at: Long) {
        val start = openedAt.remove(pkg) ?: return
        resumed.remove(pkg)
        val from = maxOf(start, windowStart)
        val to = minOf(at, windowEnd)
        if (to > from) spans.getOrPut(pkg) { ArrayList() }.add(from until to)
    }

    for (event in events.sortedBy { it.timeMillis }) {
        when (event.type) {
            ForegroundEventType.SCREEN_OFF -> openedAt.keys.toList().forEach { close(it, event.timeMillis) }
            ForegroundEventType.RESUMED -> {
                if (event.packageName in excluded) continue
                val activities = resumed.getOrPut(event.packageName) { HashSet() }
                if (activities.isEmpty()) openedAt[event.packageName] = event.timeMillis
                activities.add(event.className)
            }
            ForegroundEventType.PAUSED -> {
                val activities = resumed[event.packageName] ?: continue
                if (activities.remove(event.className) && activities.isEmpty()) close(event.packageName, event.timeMillis)
            }
        }
    }
    openedAt.keys.toList().forEach { close(it, windowEnd) }

    val apps = spans.map { (pkg, list) -> AppTime(pkg, list.sumOf { it.last - it.first + 1 }) }
        .sortedWith(compareByDescending<AppTime> { it.millis }.thenBy { it.packageName })
    return ScreenTime(unionMillis(spans.values.flatten()), apps)
}

/** The total length of [spans] together, overlaps counted once. Spans are `from until to` ranges in epoch ms. */
private fun unionMillis(spans: List<LongRange>): Long {
    var total = 0L
    var currentEnd = Long.MIN_VALUE
    for (span in spans.sortedBy { it.first }) {
        val end = span.last + 1
        if (span.first >= currentEnd) {
            total += end - span.first
            currentEnd = end
        } else if (end > currentEnd) {
            total += end - currentEnd
            currentEnd = end
        }
    }
    return total
}
