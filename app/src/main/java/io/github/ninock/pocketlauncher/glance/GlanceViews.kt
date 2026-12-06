package io.github.ninock.pocketlauncher.glance

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.glance.GlanceAlarm
import io.github.ninock.pocketlauncher.core.glance.GlanceDay
import io.github.ninock.pocketlauncher.core.glance.GlanceEvent
import io.github.ninock.pocketlauncher.core.glance.GlanceWeather
import io.github.ninock.pocketlauncher.core.glance.glanceRowCapacity
import io.github.ninock.pocketlauncher.core.weather.TemperatureUnit
import io.github.ninock.pocketlauncher.core.weather.conditionOf
import io.github.ninock.pocketlauncher.core.weather.iconOf
import io.github.ninock.pocketlauncher.core.weather.temperatureIn
import io.github.ninock.pocketlauncher.home.searchbar.MomentFormat
import io.github.ninock.pocketlauncher.home.searchbar.drawable
import io.github.ninock.pocketlauncher.home.searchbar.label
import io.github.ninock.pocketlauncher.panel.CalendarSource
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * What the At a glance widget shows at [now] (epoch ms) in [zone]: the [event], [alarm] and [weather] to show, each
 * null when there is none, how the launcher is themed ([dark]) and the unit temperatures are in.
 */
internal class GlanceData(
    val now: Long,
    val zone: ZoneId,
    val event: GlanceEvent?,
    val alarm: GlanceAlarm?,
    val alarmIntent: PendingIntent?,
    val weather: GlanceWeather?,
    val unit: TemperatureUnit,
    val dark: Boolean,
)

/** One line under the date: an icon, its description, its text and what a tap on it opens. */
private class Row(val icon: Int, val description: Int, val text: String, val tap: PendingIntent)

/**
 * The widget's RemoteViews (layout `at_a_glance`) for [data], in a widget [heightDp] tall: the date, with the weather
 * at its end, and as many of the next event and the next alarm as fit under it, in the launcher's own light or dark
 * text. Dates and times are written as the app's language writes them, and the clock as the phone is set to (12 or 24
 * hours). A tap on the date opens the calendar at today, on the event that event, on the alarm its clock.
 */
internal fun glanceViews(context: Context, data: GlanceData, heightDp: Int): RemoteViews {
    val locale = context.resources.configuration.locales[0]
    val views = RemoteViews(context.packageName, R.layout.at_a_glance)
    val text = ContextCompat.getColor(context, if (data.dark) R.color.glance_on_dark else R.color.glance_on_light)

    views.setTextViewText(R.id.glance_date, MomentFormat("EEEEdMMMM", locale, data.zone).format(data.now / 1000))
    views.setTextColor(R.id.glance_date, text)
    val today = Instant.ofEpochMilli(data.now).atZone(data.zone).toLocalDate().atStartOfDay(data.zone).toInstant().toEpochMilli()
    views.setOnClickPendingIntent(R.id.glance_date, activity(context, REQUEST_DATE, CalendarSource.calendarIntent(today)))

    val weather = data.weather
    if (weather == null) {
        views.setViewVisibility(R.id.glance_weather, GONE)
    } else {
        val degrees = context.getString(R.string.weather_degrees, temperatureIn(weather.temperatureC, data.unit))
        val condition = conditionOf(weather.code)
        views.setViewVisibility(R.id.glance_weather, VISIBLE)
        views.setImageViewResource(R.id.glance_weather_icon, iconOf(condition, weather.isDay).drawable())
        views.setInt(R.id.glance_weather_icon, "setColorFilter", text)
        views.setTextViewText(R.id.glance_temperature, degrees)
        views.setTextColor(R.id.glance_temperature, text)
        views.setContentDescription(R.id.glance_weather, context.getString(R.string.glance_row, degrees, context.getString(condition.label())))
    }

    val rows = rowsOf(context, data, locale).take(glanceRowCapacity(heightDp))
    val rowViews = listOf(Triple(R.id.glance_row1, R.id.glance_row1_icon, R.id.glance_row1_text), Triple(R.id.glance_row2, R.id.glance_row2_icon, R.id.glance_row2_text))
    for ((index, ids) in rowViews.withIndex()) {
        val (row, icon, label) = ids
        val shown = rows.getOrNull(index)
        views.setViewVisibility(row, if (shown == null) GONE else VISIBLE)
        if (shown == null) continue
        views.setImageViewResource(icon, shown.icon)
        views.setInt(icon, "setColorFilter", text)
        views.setContentDescription(icon, context.getString(shown.description))
        views.setTextViewText(label, shown.text)
        views.setTextColor(label, ColorUtils.setAlphaComponent(text, SECONDARY_ALPHA))
        views.setOnClickPendingIntent(row, shown.tap)
    }
    return views
}

/** The rows [data] has something to say for, in order: the next event, then the next alarm. */
private fun rowsOf(context: Context, data: GlanceData, locale: Locale): List<Row> {
    val clock = if (DateFormat.is24HourFormat(context)) "Hm" else "hm"
    val time = MomentFormat(clock, locale, data.zone)
    val weekdayTime = MomentFormat("EEE$clock", locale, data.zone)
    fun whenText(day: GlanceDay, at: Long): String = when (day) {
        GlanceDay.TODAY -> time.format(at / 1000)
        GlanceDay.TOMORROW -> context.getString(R.string.glance_when_tomorrow_at, time.format(at / 1000))
        GlanceDay.LATER -> weekdayTime.format(at / 1000)
    }
    return buildList {
        data.event?.let { shown ->
            val event = shown.event
            val whenText = when {
                shown.inProgress -> context.getString(R.string.glance_when_now)
                event.allDay -> context.getString(if (shown.day == GlanceDay.TOMORROW) R.string.glance_when_tomorrow else R.string.glance_when_all_day)
                else -> whenText(shown.day, event.start)
            }
            val title = event.title.ifEmpty { context.getString(R.string.panel_calendar_no_title) }
            add(
                Row(
                    R.drawable.ic_glance_event,
                    R.string.glance_cd_event,
                    context.getString(R.string.glance_row, whenText, title),
                    activity(context, REQUEST_EVENT, CalendarSource.eventIntent(event)),
                ),
            )
        }
        data.alarm?.let { alarm ->
            val clockApp = activity(context, REQUEST_ALARM, Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            add(Row(R.drawable.ic_glance_alarm, R.string.glance_cd_alarm, whenText(alarm.day, alarm.at), data.alarmIntent ?: clockApp))
        }
    }
}

private fun activity(context: Context, request: Int, intent: Intent): PendingIntent =
    PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

private const val REQUEST_DATE = 1
private const val REQUEST_EVENT = 2
private const val REQUEST_ALARM = 3
private const val VISIBLE = android.view.View.VISIBLE
private const val GONE = android.view.View.GONE

/** The rows' text is a little softer than the date's (0xE0 of full opacity). */
private const val SECONDARY_ALPHA = 0xE0
