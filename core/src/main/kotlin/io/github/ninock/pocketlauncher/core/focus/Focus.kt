package io.github.ninock.pocketlauncher.core.focus

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/*
 * Focus (release 2, L16): the apps a person chose pause while focus is on, which is when any schedule is active or
 * Focus now is running. Everything here is pure: the clock and the zone come in as arguments, so the rules are tested
 * on the JVM, and nothing runs in the background (the launcher evaluates when home resumes and at minute ticks while
 * it is shown).
 */

/** Minutes in a day. */
private const val DAY_MINUTES = 24 * 60

/**
 * A focus schedule: on the [days] it is active from [startMinute] to [endMinute], both minutes since local midnight.
 * An [endMinute] before the start makes the range overnight: it runs past midnight into the next day, and the day it
 * belongs to is the day it starts on (a Friday 22:00–07:00 ends on Saturday morning). A start equal to the end is an
 * empty range, never active. Times are wall-clock times in the phone's zone, so a schedule keeps its hours across a
 * daylight-saving change.
 */
data class FocusSchedule(
    val id: String,
    val name: String,
    val days: Set<DayOfWeek>,
    val startMinute: Int,
    val endMinute: Int,
    val enabled: Boolean = true,
) {
    /** Whether the range is usable: some day, times within a day, and a start that differs from the end. */
    val isValid: Boolean
        get() = days.isNotEmpty() && startMinute in 0 until DAY_MINUTES && endMinute in 0 until DAY_MINUTES && startMinute != endMinute

    /** Whether the range runs past midnight. */
    val overnight: Boolean get() = endMinute < startMinute

    /** Whether the schedule is on and active at the local time [local]. */
    fun activeAt(local: LocalDateTime): Boolean {
        if (!enabled || !isValid) return false
        val minute = local.hour * 60 + local.minute
        return if (!overnight) {
            local.dayOfWeek in days && minute in startMinute until endMinute
        } else {
            // The evening part belongs to today's day; the morning part to the day before.
            (local.dayOfWeek in days && minute >= startMinute) || (local.dayOfWeek.minus(1) in days && minute < endMinute)
        }
    }

    /**
     * The instant the occurrence active at [local] ends, in [zone]. Only meaningful while [activeAt] is true. The end
     * is a wall-clock time: where a daylight-saving change skips it, it moves on by the gap.
     */
    fun endOfOccurrence(local: LocalDateTime, zone: ZoneId): Instant {
        val minute = local.hour * 60 + local.minute
        val date: LocalDate = if (overnight && minute >= startMinute) local.toLocalDate().plusDays(1) else local.toLocalDate()
        return ZonedDateTime.of(date, LocalTime.of(endMinute / 60, endMinute % 60), zone).toInstant()
    }
}

/** Focus now: started by hand for a chosen time, or until it is turned off. */
sealed interface FocusNow {
    /** Not running. */
    data object Off : FocusNow

    /** Running until [untilMillis] (epoch ms). */
    data class Until(val untilMillis: Long) : FocusNow

    /** Running until the person turns it off. */
    data object Indefinite : FocusNow

    /** Whether it is running at [nowMillis]. */
    fun activeAt(nowMillis: Long): Boolean = when (this) {
        Off -> false
        is Until -> nowMillis < untilMillis
        Indefinite -> true
    }

    companion object {
        private const val INDEFINITE = "inf"

        /** The stored text of [now]: empty for off, `inf` for indefinite, else the end in epoch ms. */
        fun encode(now: FocusNow): String = when (now) {
            Off -> ""
            is Until -> now.untilMillis.toString()
            Indefinite -> INDEFINITE
        }

        /** Inverse of [encode]; anything unreadable is [Off]. */
        fun decode(text: String): FocusNow = when {
            text == INDEFINITE -> Indefinite
            else -> text.toLongOrNull()?.let(::Until) ?: Off
        }
    }
}

/** What sets focus on: the [schedules] and [now]. */
data class FocusConfig(val schedules: List<FocusSchedule> = emptyList(), val now: FocusNow = FocusNow.Off)

/**
 * Whether focus is on, and until when: [untilMillis] is the end (epoch ms) of this stretch of focus, null when it has
 * none (Focus now until it is turned off). An end that another schedule continues past is not the end: the stretch
 * ends when nothing is active any more.
 */
data class FocusStatus(val active: Boolean, val untilMillis: Long? = null) {
    companion object {
        val OFF = FocusStatus(active = false)
    }
}

/** How many back-to-back schedules [focusStatus] follows to find where a stretch of focus ends. */
private const val MAX_CHAIN = 16

/**
 * Whether focus is on at [nowMillis] in [zone], and when this stretch ends: the latest end among what is active (an
 * active schedule's occurrence, Focus now's time), followed on through schedules that start where it ends.
 */
fun focusStatus(config: FocusConfig, nowMillis: Long, zone: ZoneId): FocusStatus {
    val local = localAt(nowMillis, zone)
    val activeSchedules = config.schedules.filter { it.activeAt(local) }
    val nowActive = config.now.activeAt(nowMillis)
    if (activeSchedules.isEmpty() && !nowActive) return FocusStatus.OFF
    if (config.now == FocusNow.Indefinite) return FocusStatus(active = true, untilMillis = null)

    var end = maxOf(
        activeSchedules.maxOfOrNull { it.endOfOccurrence(local, zone).toEpochMilli() } ?: Long.MIN_VALUE,
        (config.now as? FocusNow.Until)?.untilMillis?.takeIf { nowActive } ?: Long.MIN_VALUE,
    )
    repeat(MAX_CHAIN) {
        val atEnd = localAt(end, zone)
        val continued = config.schedules.filter { it.activeAt(atEnd) }.maxOfOrNull { it.endOfOccurrence(atEnd, zone).toEpochMilli() }
        if (continued == null || continued <= end) return FocusStatus(active = true, untilMillis = end)
        end = continued
    }
    return FocusStatus(active = true, untilMillis = end)
}

private fun localAt(millis: Long, zone: ZoneId): LocalDateTime = Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()

/** How long each "Open for 5 minutes" lasts, per app. */
const val FOCUS_ALLOWANCE_MILLIS = 5 * 60_000L

/**
 * The apps that are paused at [nowMillis]: those of [chosen] (flattened app keys) while focus is on [status], except an
 * app with an allowance still running ([allowances]: flattened key to the time its allowance ends).
 */
fun pausedApps(chosen: Set<String>, status: FocusStatus, allowances: Map<String, Long>, nowMillis: Long): Set<String> {
    if (!status.active) return emptySet()
    return chosen.filterTo(HashSet()) { nowMillis >= (allowances[it] ?: Long.MIN_VALUE) }
}

/**
 * [allowances] with [key] allowed from [nowMillis] for [FOCUS_ALLOWANCE_MILLIS], and the allowances already over
 * dropped (so what is stored never grows).
 */
fun grantAllowance(allowances: Map<String, Long>, key: String, nowMillis: Long): Map<String, Long> =
    allowances.filterValues { it > nowMillis } + (key to nowMillis + FOCUS_ALLOWANCE_MILLIS)

/** Allowances as stored (key to end in epoch ms, as text); an entry that isn't a number is dropped. */
fun decodeAllowances(stored: Map<String, String>): Map<String, Long> =
    stored.mapNotNull { (key, value) -> value.toLongOrNull()?.let { key to it } }.toMap()

/** [allowances] as the stored map. */
fun encodeAllowances(allowances: Map<String, Long>): Map<String, String> = allowances.mapValues { it.value.toString() }

/**
 * How long from [nowMillis] to the next whole minute (at least 1 ms): when the next minute tick is due, so a schedule
 * starting or ending on the minute is noticed as it does.
 */
fun millisToNextMinute(nowMillis: Long): Long = (60_000L - Math.floorMod(nowMillis, 60_000L)).coerceAtLeast(1L)

private const val FIELD = '\t'
private const val RECORD = '\n'

/**
 * Schedules as one stored text: a line each, tab-separated fields `id, days, start, end, enabled, name`, the days as
 * the digits of [DayOfWeek.getValue] (1 Monday … 7 Sunday). The name, last, has control characters dropped, which
 * keeps it clear of the separators.
 */
fun encodeSchedules(schedules: List<FocusSchedule>): String = schedules.joinToString(RECORD.toString()) { schedule ->
    listOf(
        schedule.id.filterNot { it.isISOControl() },
        schedule.days.sorted().joinToString("") { it.value.toString() },
        schedule.startMinute.toString(),
        schedule.endMinute.toString(),
        if (schedule.enabled) "1" else "0",
        schedule.name.filterNot { it.isISOControl() },
    ).joinToString(FIELD.toString())
}

/** Inverse of [encodeSchedules]; a line that can't be read is skipped, and a repeated id keeps its first line. */
fun decodeSchedules(text: String): List<FocusSchedule> =
    text.split(RECORD).mapNotNull(::decodeSchedule).distinctBy { it.id }

private fun decodeSchedule(line: String): FocusSchedule? {
    val fields = line.split(FIELD, limit = 6)
    if (fields.size < 6) return null
    val days = fields[1].mapNotNullTo(LinkedHashSet()) { digit -> digit.digitToIntOrNull()?.takeIf { it in 1..7 }?.let(DayOfWeek::of) }
    val start = fields[2].toIntOrNull() ?: return null
    val end = fields[3].toIntOrNull() ?: return null
    if (fields[0].isEmpty()) return null
    return FocusSchedule(fields[0], fields[5], days, start.coerceIn(0, DAY_MINUTES - 1), end.coerceIn(0, DAY_MINUTES - 1), enabled = fields[4] != "0")
}
