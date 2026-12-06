package io.github.ninock.pocketlauncher.core.usage

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import kotlin.math.abs
import kotlin.math.pow

/** How the suggestions weigh the past (decision L12). */
object SuggestionWeights {
    /** A launch counts half as much for every this long ago. */
    const val HALF_LIFE_MILLIS = 4L * 24 * 60 * 60 * 1000

    /** Launches within this many minutes of the time of day now count more, the nearer the more. */
    const val TIME_WINDOW_MINUTES = 60

    /** At the very same minute of the day a launch counts 1 + this times as much; the extra fades to nothing at the window's edge. */
    const val TIME_BOOST = 3.0

    /** A launch on the same kind of day (weekday or weekend) as today counts this times as much as one on the other kind. */
    const val SAME_DAY_KIND_BOOST = 2.0

    /** The app used in the last this long is the one just left to come home: it is not suggested. */
    const val JUST_LEFT_MILLIS = 15L * 60 * 1000

    /** A system resume this soon after (or this little before) our own launch of the same app is that launch seen twice. */
    const val SAME_LAUNCH_AFTER_MILLIS = 15_000L
    const val SAME_LAUNCH_BEFORE_MILLIS = 2_000L
}

/**
 * The apps predicted for now, best first, at most [limit], each once.
 *
 * Every launch ([own], and [system] events when usage access gives them) scores
 * `0.5^(age / half-life) × time-of-day boost × day-kind boost` (see [SuggestionWeights]), and an app's score is the sum
 * of its launches', so the row changes through the day: a morning app leads in the morning, an app not opened for
 * weeks fades behind one opened yesterday. [clock] gives now and the time zone, so the tests fix both.
 *
 * Left out: apps that aren't in [installed] (hidden ones are already out of it), those in [excludedPackages], and
 * the app used last when that was in the last [SuggestionWeights.JUST_LEFT_MILLIS] (the one in the foreground before
 * home). A system event that is our own launch seen again counts once. Ties break on the newer last launch, then
 * on the key, so the order is stable. Every app that was ever launched in the look-back scores, so the row is as long as
 * [recentApps]' would be (shorter only for the app just left).
 */
fun suggestedApps(
    own: List<LaunchRecord>,
    system: List<UsageEvent>,
    installed: List<AppEntry>,
    excludedPackages: Set<String>,
    clock: Clock,
    limit: Int,
): List<AppKey> {
    if (limit <= 0) return emptyList()
    val now = clock.millis()
    val zone = clock.zone
    val installedKeys = installed.mapTo(HashSet()) { it.key }
    val ownByPackage = own.groupBy { it.key.packageName }
    val newSystem = system.filterNot { event ->
        ownByPackage[event.packageName].orEmpty().any {
            event.atMillis - it.atMillis in -SuggestionWeights.SAME_LAUNCH_BEFORE_MILLIS..SuggestionWeights.SAME_LAUNCH_AFTER_MILLIS
        }
    }
    val launches = (own + systemRecords(newSystem, installed, own))
        .filter { it.key in installedKeys && it.key.packageName !in excludedPackages && it.atMillis <= now }

    val nowTime = Instant.ofEpochMilli(now).atZone(zone)
    val nowMinutes = nowTime.hour * 60 + nowTime.minute
    val nowWeekend = nowTime.dayOfWeek.isWeekend()

    val scores = HashMap<AppKey, Double>()
    val lastUsed = HashMap<AppKey, Long>()
    for (launch in launches) {
        val at = Instant.ofEpochMilli(launch.atMillis).atZone(zone)
        val age = (now - launch.atMillis).toDouble()
        val decay = 0.5.pow(age / SuggestionWeights.HALF_LIFE_MILLIS)
        val apart = abs(at.hour * 60 + at.minute - nowMinutes).let { minOf(it, 24 * 60 - it) }
        val closeness = (1.0 - apart.toDouble() / SuggestionWeights.TIME_WINDOW_MINUTES).coerceAtLeast(0.0)
        val dayKind = if (at.dayOfWeek.isWeekend() == nowWeekend) SuggestionWeights.SAME_DAY_KIND_BOOST else 1.0
        scores.merge(launch.key, decay * (1.0 + SuggestionWeights.TIME_BOOST * closeness) * dayKind, Double::plus)
        lastUsed.merge(launch.key, launch.atMillis, ::maxOf)
    }

    val justLeft = launches.maxByOrNull { it.atMillis }?.takeIf { now - it.atMillis <= SuggestionWeights.JUST_LEFT_MILLIS }?.key
    return scores.keys
        .filter { it != justLeft }
        .sortedWith(
            compareByDescending<AppKey> { scores.getValue(it) }
                .thenByDescending { lastUsed.getValue(it) }
                .thenBy { it.flatten() },
        )
        .take(limit)
}

private fun DayOfWeek.isWeekend() = this == DayOfWeek.SATURDAY || this == DayOfWeek.SUNDAY
