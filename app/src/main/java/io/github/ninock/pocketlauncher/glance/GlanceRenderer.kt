package io.github.ninock.pocketlauncher.glance

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.core.glance.GLANCE_TWO_ROWS_MIN_DP
import io.github.ninock.pocketlauncher.core.glance.glanceAlarm
import io.github.ninock.pocketlauncher.core.glance.glanceEvent
import io.github.ninock.pocketlauncher.core.glance.glanceWeather
import io.github.ninock.pocketlauncher.core.glance.nextGlanceRefresh
import io.github.ninock.pocketlauncher.core.panel.UpcomingEvent
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItem
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItems
import io.github.ninock.pocketlauncher.home.searchbar.regionTemperatureUnit
import io.github.ninock.pocketlauncher.panel.CalendarSource
import io.github.ninock.pocketlauncher.panel.CalendarState
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

/**
 * Draws the At a glance widget (release 2, L8) and keeps it current without polling. It reads, once per draw: the next
 * events from the calendar provider (the panel's calendar card's query, [CalendarSource.query]; none without
 * `READ_CALENDAR`, which the widget never asks for), the next alarm clock, and, only while the search bar's Weather item
 * is on, the forecast the weather repository has kept (never fetched here: the launcher's only network use is still
 * the weather chip's, while home is in view).
 *
 * It is told to draw by: the provider's own broadcasts (the time, time zone, language and next alarm changing, which a
 * manifest receiver may still get on Android 8+; the widget being added or resized), one inexact alarm for the next
 * moment the picture changes (the date, an event starting or ending; [nextGlanceRefresh]), and, while the launcher's
 * process runs and a widget is placed, the calendar changing, a new forecast, the weather item, the unit or the theme
 * changing, the configuration changing ([AppGraph.onConfigurationChanged]) and home coming back ([refresh]).
 */
class GlanceRenderer(private val graph: AppGraph) {
    private val app = graph.app
    private val manager = AppWidgetManager.getInstance(app)
    private val provider = ComponentName(app, AtAGlanceProvider::class.java)
    private val main = Handler(Looper.getMainLooper())

    /** One draw at a time, and watching started or stopped only between draws. */
    private val lock = Mutex()
    private var observing = false
    private var watcher: Job? = null
    private var changed: Job? = null

    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            changed?.cancel()
            changed = graph.scope.launch(Dispatchers.IO) {
                delay(CHANGE_DEBOUNCE_MS)
                refresh()
            }
        }
    }

    /**
     * Draws the widgets ([only] those ids, else every placed one), and starts or stops watching for changes by
     * whether any is placed. Returns when drawn; the provider's receivers hold their broadcast open for it.
     */
    suspend fun refresh(only: IntArray? = null) = lock.withLock {
        val placed = manager.getAppWidgetIds(provider)
        if (placed.isEmpty()) {
            unwatch()
            cancelRefresh()
            return@withLock
        }
        watch()
        draw(only ?: placed)
    }

    /** [refresh] without waiting for it, for callers on the main thread (home resuming, a configuration change). */
    fun refreshAsync() {
        graph.scope.launch(Dispatchers.IO) { refresh() }
    }

    private suspend fun draw(ids: IntArray) {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val events = readEvents(now, zone)
        val shown = glanceEvent(events, now, zone)
        val next = app.getSystemService(AlarmManager::class.java).nextAlarmClock
        val systemDark = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val data = GlanceData(
            now = now,
            zone = zone,
            event = shown,
            alarm = glanceAlarm(next?.triggerTime, now, zone),
            alarmIntent = next?.showIntent,
            weather = readWeather(now),
            unit = graph.settings.flow(Prefs.WeatherUnits).first().resolve(regionTemperatureUnit()),
            dark = graph.settings.flow(Prefs.ThemeMode).first().isDark(systemDark),
        )
        for (id in ids) {
            manager.updateAppWidget(id, glanceViews(app, data, heightDp(id)))
        }
        scheduleRefresh(nextGlanceRefresh(events, shown, now, zone))
    }

    private fun readEvents(now: Long, zone: ZoneId): List<UpcomingEvent> {
        if (app.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return emptyList()
        return (CalendarSource.query(app, now, zone) as? CalendarState.Events)?.events.orEmpty()
    }

    private suspend fun readWeather(now: Long) = SearchBarItems.decode(graph.settings.flow(Prefs.SearchBarItems).first())
        .takeIf { it.isOn(SearchBarItem.WEATHER) }
        ?.let { graph.weather.cached() }
        ?.let { glanceWeather(it, now) }

    /** The widget's height in dp as the host last reported it (the launcher is portrait only), else room for two rows. */
    private fun heightDp(id: Int): Int {
        val options = manager.getAppWidgetOptions(id)
        return options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).takeIf { it > 0 }
            ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0).takeIf { it > 0 }
            ?: GLANCE_TWO_ROWS_MIN_DP
    }

    /** Starts what tells the widget to draw while the process runs; once. The calendar's is retried until it may be read. */
    private fun watch() {
        if (!observing && app.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            try {
                app.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
                observing = true
            } catch (_: SecurityException) {
                // Granted and withdrawn between the check and here: the next draw tries again.
            }
        }
        if (watcher == null) {
            watcher = graph.scope.launch {
                combine(
                    graph.weather.state.map { it.shown?.fetchedAt }.distinctUntilChanged(),
                    graph.settings.flow(Prefs.SearchBarItems),
                    graph.settings.flow(Prefs.WeatherUnits),
                    graph.settings.flow(Prefs.ThemeMode),
                ) { _, _, _, _ -> }.drop(1).collectLatest {
                    // Several settings can change together; draw once they settle.
                    delay(CHANGE_DEBOUNCE_MS)
                    refresh()
                }
            }
        }
    }

    private fun unwatch() {
        if (observing) {
            app.contentResolver.unregisterContentObserver(observer)
            observing = false
        }
        watcher?.cancel()
        watcher = null
        changed?.cancel()
        changed = null
    }

    private fun refreshIntent(): PendingIntent = PendingIntent.getBroadcast(
        app,
        0,
        Intent(app, AtAGlanceProvider::class.java).setAction(AtAGlanceProvider.ACTION_REFRESH),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** One inexact, non-waking alarm at [at] (epoch ms): the next moment the widget's picture changes by itself. */
    private fun scheduleRefresh(at: Long) {
        app.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, at + REFRESH_SLACK_MS, refreshIntent())
    }

    private fun cancelRefresh() {
        app.getSystemService(AlarmManager::class.java).cancel(refreshIntent())
    }

    private companion object {
        const val CHANGE_DEBOUNCE_MS = 500L

        /** A little after the moment itself, so an event that just ended is over by then. */
        const val REFRESH_SLACK_MS = 1_000L
    }
}
