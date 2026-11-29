package io.github.ninock.pocketlauncher.home.searchbar

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItem
import io.github.ninock.pocketlauncher.core.weather.TemperatureUnit
import io.github.ninock.pocketlauncher.core.weather.conditionOf
import io.github.ninock.pocketlauncher.core.weather.iconOf
import io.github.ninock.pocketlauncher.core.weather.isStale
import io.github.ninock.pocketlauncher.core.weather.temperatureIn
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import io.github.ninock.pocketlauncher.searchbar.Torch
import io.github.ninock.pocketlauncher.weather.WeatherRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

/** Test tag of a search-bar item: this prefix plus the item's name, such as "DATE". */
const val SEARCH_BAR_ITEM_TAG_PREFIX = "search_bar_item:"

/** Test tag of the weather pop-up's card. */
const val WEATHER_POPUP_TAG = "weather_popup"

/** How wide the weather pop-up is, within the window's margins. */
private val WeatherPopupWidth = 360.dp

/**
 * The search bar's items (batch I), at its end in the order set: each its own compact button or chip with its own
 * description, taking its own taps. In edit mode they are the bar's empty space: a tap leaves edit mode. [bar] gives
 * the bar's bounds in the root, which the weather pop-up is anchored to.
 */
@Composable
fun RowScope.SearchBarItemsRow(
    items: List<SearchBarItem>,
    bar: () -> Rect,
    state: HomeState,
    viewModel: HomeViewModel,
    runner: ActionRunner,
) {
    val sources = viewModel.searchBar
    val units by sources.units.collectAsStateWithLifecycle()
    val unit = rememberTemperatureUnit(units)
    // In edit mode the bar is empty space (its gaps reach it under the edit bar): a tap leaves edit mode.
    val act: (() -> Unit) -> Unit = { action -> if (state.editMode) state.exitEditMode() else action() }
    val run: (Action, Int) -> Unit = { action, failed -> act { if (!runner.run(action)) viewModel.say(failed) } }
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        items.forEach { item ->
            key(item) {
                val tag = Modifier.testTag(SEARCH_BAR_ITEM_TAG_PREFIX + item.name)
                when (item) {
                    SearchBarItem.WEATHER -> WeatherChip(sources.weather, unit, tag) {
                        act {
                            state.openMenu(
                                MenuRequest(bar(), tag = WEATHER_POPUP_TAG, width = WeatherPopupWidth) {
                                    WeatherPopup(
                                        sources.weather,
                                        unit,
                                        onSettings = {
                                            dismiss()
                                            if (!runner.run(Action.OpenSettings(SettingsSection.SEARCH_BAR))) viewModel.say(R.string.settings_no_app)
                                        },
                                    )
                                },
                            )
                        }
                    }
                    SearchBarItem.VOICE -> IconButton(onClick = { run(Action.VoiceSearch, R.string.search_bar_voice_failed) }, modifier = tag) {
                        Icon(painterResource(R.drawable.ic_mic), contentDescription = stringResource(R.string.search_bar_voice), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SearchBarItem.DATE -> DateChip(tag) { now -> run(Action.OpenCalendar(now), R.string.search_bar_calendar_failed) }
                    SearchBarItem.FLASHLIGHT -> FlashlightButton(sources.torch, tag) { act { runner.run(Action.ToggleFlashlight) } }
                    SearchBarItem.SETTINGS -> IconButton(onClick = { run(Action.OpenSettings(), R.string.settings_no_app) }, modifier = tag) {
                        Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.settings_title), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** Runs [block] while this part of the screen is shown and home's window is started; cancelled when it stops. */
@Composable
internal fun RunWhileStarted(key: Any, block: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(block)
    LifecycleStartEffect(key) {
        val job = scope.launch { latest() }
        onStopOrDispose { job.cancel() }
    }
}

/** A chip of the bar: a rounded, tappable group of an icon and short text, as tall as an icon button. */
@Composable
private fun BarChip(description: String, onClick: () -> Unit, modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            // Read as its description alone, not also its short text.
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

/**
 * The weather chip: the conditions' icon and the temperature, or "—" while there is no forecast (the pop-up says
 * why); greyed once the forecast is more than three hours old. While it is on screen and home is started it keeps the
 * forecast fresh; nowhere else does the launcher fetch it.
 */
@Composable
private fun WeatherChip(weather: WeatherRepository, unit: TemperatureUnit, modifier: Modifier, onClick: () -> Unit) {
    RunWhileStarted(weather) { weather.keepFresh() }
    val state by weather.state.collectAsStateWithLifecycle()
    val now = rememberMinute()
    val shown = state.shown
    val current = shown?.forecast?.current
    val condition = current?.let { conditionOf(it.code) }
    val temperature = current?.let { stringResource(R.string.weather_degrees, temperatureIn(it.temperatureC, unit)) }
    val description = if (temperature != null && condition != null) {
        stringResource(R.string.search_bar_weather_now, temperature, stringResource(condition.label()))
    } else {
        stringResource(R.string.search_bar_weather)
    }
    val stale = shown != null && isStale(shown.fetchedAt, now)
    BarChip(description, onClick, modifier.alpha(if (stale || shown == null) 0.6f else 1f)) {
        Icon(
            painterResource(condition?.let { iconOf(it, current.isDay) }?.drawable() ?: R.drawable.ic_weather_cloud),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Text(temperature ?: stringResource(R.string.weather_none), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Today's short date, such as "Sun 29", in the locale's own order; it turns over at midnight. */
@Composable
private fun DateChip(modifier: Modifier, onClick: (now: Long) -> Unit) {
    val now = rememberToday()
    val locale = LocalConfiguration.current.locales[0]
    val short = remember(now, locale) { SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEd"), locale).format(Date(now)) }
    val long = remember(now, locale) { SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(Date(now)) }
    BarChip(stringResource(R.string.search_bar_date, long), { onClick(System.currentTimeMillis()) }, modifier) {
        Text(short, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** The flashlight, on or off; its state is followed while it is on screen and home is started. */
@Composable
private fun FlashlightButton(torch: Torch, modifier: Modifier, onToggle: () -> Unit) {
    RunWhileStarted(torch) { torch.follow() }
    val on by torch.on.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    IconToggleButton(
        checked = on,
        onCheckedChange = { onToggle() },
        modifier = modifier,
        colors = IconButtonDefaults.iconToggleButtonColors(
            contentColor = scheme.onSurfaceVariant,
            checkedContainerColor = scheme.primaryContainer,
            checkedContentColor = scheme.onPrimaryContainer,
        ),
    ) {
        Icon(
            painterResource(if (on) R.drawable.ic_flashlight_on else R.drawable.ic_flashlight_off),
            contentDescription = stringResource(R.string.search_bar_flashlight),
        )
    }
}

/** The time now, read again on every resume and just after each midnight. */
@Composable
private fun rememberToday(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LifecycleResumeEffect(Unit) {
        now = System.currentTimeMillis()
        onPauseOrDispose { }
    }
    LaunchedEffect(now) {
        delay(untilNextMidnight(now))
        now = System.currentTimeMillis()
    }
    return now
}

/** The time now, read again every minute while shown, and on every resume. */
@Composable
internal fun rememberMinute(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LifecycleResumeEffect(Unit) {
        now = System.currentTimeMillis()
        onPauseOrDispose { }
    }
    LaunchedEffect(now) {
        delay(MINUTE_MS - now % MINUTE_MS + 50L)
        now = System.currentTimeMillis()
    }
    return now
}

/** How long from [now] until just after the next local midnight. */
private fun untilNextMidnight(now: Long): Long {
    val next = Calendar.getInstance().apply {
        timeInMillis = now
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 1)
        set(Calendar.MILLISECOND, 0)
    }
    return (next.timeInMillis - now).coerceAtLeast(1_000L)
}

private const val MINUTE_MS = 60_000L
