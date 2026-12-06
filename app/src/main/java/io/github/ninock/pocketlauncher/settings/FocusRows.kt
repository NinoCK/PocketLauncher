package io.github.ninock.pocketlauncher.settings

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.focus.FocusConfig
import io.github.ninock.pocketlauncher.core.focus.FocusNow
import io.github.ninock.pocketlauncher.core.focus.FocusSchedule
import io.github.ninock.pocketlauncher.core.focus.decodeSchedules
import io.github.ninock.pocketlauncher.core.focus.encodeSchedules
import io.github.ninock.pocketlauncher.core.focus.focusStatus
import io.github.ninock.pocketlauncher.core.search.AppIndex
import io.github.ninock.pocketlauncher.core.search.searchApps
import io.github.ninock.pocketlauncher.home.AppIcon
import io.github.ninock.pocketlauncher.home.searchbar.rememberMinute
import io.github.ninock.pocketlauncher.prefs.Prefs
import java.text.Collator
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** The id of the page that picks the apps Focus pauses. */
const val FOCUS_APPS_PAGE = "focus_apps"

/** Test tags of the Focus section: Focus now's chips by minutes (`0` until turned off), its Turn off, Add schedule. */
const val FOCUS_NOW_TAG_PREFIX = "focus_now:"
const val FOCUS_NOW_OFF_TAG = "focus_now_off"
const val FOCUS_ADD_SCHEDULE_TAG = "focus_add_schedule"

/** Test tag of an app's row on the paused-apps page: this prefix plus the flattened app key. */
const val FOCUS_APP_TAG_PREFIX = "focus_app:"

/** The lengths Focus now offers, in minutes. */
private val FocusNowMinutes = listOf(30, 60, 120)

// Focus now.

/** Focus now: where Focus stands, and the lengths to start it for. */
@Composable
internal fun focusNowCells(): List<CustomCell> = listOf(CustomCell("now") { shapes, highlighted -> FocusNowCell(shapes, highlighted) })

@Composable
private fun FocusNowCell(shapes: ListItemShapes, highlighted: Boolean) {
    val vm = LocalSettingsViewModel.current
    val schedules = rememberStored(Prefs.FocusSchedules)
    val stored = rememberStored(Prefs.FocusNow)
    val now = rememberMinute()
    val running = stored?.let { FocusNow.decode(it).activeAt(now) } == true
    val status = if (schedules == null || stored == null) {
        null
    } else {
        focusStatus(FocusConfig(decodeSchedules(schedules), FocusNow.decode(stored)), now, ZoneId.systemDefault())
    }
    val until = status?.untilMillis
    val summary = when {
        status == null -> ""
        !status.active -> stringResource(R.string.settings_focus_now_off)
        until != null -> stringResource(R.string.settings_focus_now_until, localTimeText(until))
        else -> stringResource(R.string.settings_focus_now_indefinite)
    }
    fun start(value: FocusNow) = vm.set(Prefs.FocusNow, FocusNow.encode(value))
    SegmentedListItem(
        shapes = shapes,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + "focus_now"),
        colors = rowColors(highlighted),
        supportingContent = {
            Column {
                Text(summary)
                FlowRow(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FocusNowMinutes.forEach { minutes ->
                        AssistChip(
                            onClick = { start(FocusNow.Until(System.currentTimeMillis() + minutes * 60_000L)) },
                            label = { Text(focusLengthText(minutes)) },
                            enabled = stored != null,
                            modifier = Modifier.testTag(FOCUS_NOW_TAG_PREFIX + minutes),
                        )
                    }
                    AssistChip(
                        onClick = { start(FocusNow.Indefinite) },
                        label = { Text(stringResource(R.string.settings_focus_now_until_off)) },
                        enabled = stored != null,
                        modifier = Modifier.testTag(FOCUS_NOW_TAG_PREFIX + 0),
                    )
                    if (running) {
                        TextButton(onClick = { start(FocusNow.Off) }, modifier = Modifier.testTag(FOCUS_NOW_OFF_TAG)) {
                            Text(stringResource(R.string.settings_focus_now_turn_off))
                        }
                    }
                }
            }
        },
    ) { Text(stringResource(R.string.settings_focus_now)) }
}

/** "30 min", "1 h", "2 h". */
@Composable
private fun focusLengthText(minutes: Int): String =
    if (minutes % 60 == 0) stringResource(R.string.screen_time_hours, minutes / 60) else stringResource(R.string.screen_time_minutes, minutes)

// Schedules.

/** One list item per schedule (its name, days and hours, and a switch), then an item that adds one. */
@Composable
internal fun focusScheduleCells(): List<CustomCell> {
    val stored = rememberStored(Prefs.FocusSchedules) ?: return emptyList()
    val schedules = remember(stored) { decodeSchedules(stored) }
    return schedules.map { schedule -> CustomCell("schedule:${schedule.id}") { shapes, highlighted -> ScheduleCell(schedule, shapes, highlighted) } } +
        CustomCell("add") { shapes, highlighted -> AddScheduleCell(shapes, highlighted) }
}

@Composable
private fun ScheduleCell(schedule: FocusSchedule, shapes: ListItemShapes, highlighted: Boolean) {
    val vm = LocalSettingsViewModel.current
    var editing by rememberSaveable { mutableStateOf(false) }
    SegmentedListItem(
        onClick = { editing = true },
        shapes = shapes,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + "focus_schedule:" + schedule.id),
        colors = rowColors(highlighted),
        supportingContent = { Text(scheduleSummary(schedule)) },
        trailingContent = {
            Switch(checked = schedule.enabled, onCheckedChange = { on -> vm.saveSchedule(schedule.copy(enabled = on)) })
        },
    ) { Text(schedule.name.ifBlank { stringResource(R.string.settings_focus_schedule_unnamed) }) }
    if (editing) {
        ScheduleDialog(
            initial = schedule,
            isNew = false,
            onSave = {
                vm.saveSchedule(it)
                editing = false
            },
            onDelete = {
                vm.deleteSchedule(schedule.id)
                editing = false
            },
            onDismiss = { editing = false },
        )
    }
}

@Composable
private fun AddScheduleCell(shapes: ListItemShapes, highlighted: Boolean) {
    val vm = LocalSettingsViewModel.current
    var adding by rememberSaveable { mutableStateOf(false) }
    val name = stringResource(R.string.settings_focus_schedule_default_name)
    // One id for as long as the dialog is up, so a Save made after a recomposition still stores one schedule.
    val fresh = remember(adding, name) {
        // The evening and night, every day: the usual wish, easy to change.
        FocusSchedule(UUID.randomUUID().toString(), name, DayOfWeek.entries.toSet(), 22 * 60, 7 * 60)
    }
    SegmentedListItem(
        onClick = { adding = true },
        shapes = shapes,
        modifier = Modifier.testTag(FOCUS_ADD_SCHEDULE_TAG),
        colors = rowColors(highlighted),
        leadingContent = { Icon(Icons.Rounded.Add, contentDescription = null) },
    ) { Text(stringResource(R.string.settings_focus_add_schedule)) }
    if (adding) {
        ScheduleDialog(
            initial = fresh,
            isNew = true,
            onSave = {
                vm.saveSchedule(it)
                adding = false
            },
            onDelete = null,
            onDismiss = { adding = false },
        )
    }
}

/** Stores [schedule]: replaces the one with its id, or adds it at the end. */
private fun SettingsViewModel.saveSchedule(schedule: FocusSchedule) = update(Prefs.FocusSchedules) { text ->
    val all = decodeSchedules(text)
    encodeSchedules(if (all.any { it.id == schedule.id }) all.map { if (it.id == schedule.id) schedule else it } else all + schedule)
}

private fun SettingsViewModel.deleteSchedule(id: String) = update(Prefs.FocusSchedules) { text -> encodeSchedules(decodeSchedules(text).filter { it.id != id }) }

/** "Mon, Tue · 22:00–07:00" for a schedule's line. */
@Composable
private fun scheduleSummary(schedule: FocusSchedule): String {
    val hours = stringResource(R.string.settings_focus_hours, minuteText(schedule.startMinute), minuteText(schedule.endMinute))
    return "${daysText(schedule.days)} · $hours"
}

private val Weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
private val Weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

/** The days as "Every day", "Weekdays", "Weekend", or their short names in the locale's week order. */
@Composable
private fun daysText(days: Set<DayOfWeek>): String {
    val locale = LocalConfiguration.current.locales[0]
    return when {
        days.size == DayOfWeek.entries.size -> stringResource(R.string.settings_focus_every_day)
        days == Weekdays -> stringResource(R.string.settings_focus_weekdays)
        days == Weekend -> stringResource(R.string.settings_focus_weekend)
        days.isEmpty() -> stringResource(R.string.settings_focus_no_days)
        else -> weekOrder(locale).filter { it in days }.joinToString(", ") { it.getDisplayName(TextStyle.SHORT, locale) }
    }
}

/** The seven days starting at the locale's first day of the week. */
private fun weekOrder(locale: Locale): List<DayOfWeek> {
    val first = WeekFields.of(locale).firstDayOfWeek
    return List(7) { first.plus(it.toLong()) }
}

/** [minute] (since midnight) as a time of day, in the phone's 12 or 24 hour style. */
@Composable
private fun minuteText(minute: Int): String {
    val context = LocalContext.current
    return clockText(minute * 60_000L, DateFormat.is24HourFormat(context), TimeZone.getTimeZone("UTC"), LocalConfiguration.current.locales[0])
}

/** [millis] (epoch ms) as a time of day in the phone's zone, in the phone's 12 or 24 hour style. */
@Composable
private fun localTimeText(millis: Long): String {
    val context = LocalContext.current
    return clockText(millis, DateFormat.is24HourFormat(context), TimeZone.getDefault(), LocalConfiguration.current.locales[0])
}

private fun clockText(millis: Long, is24: Boolean, zone: TimeZone, locale: Locale): String {
    val pattern = DateFormat.getBestDateTimePattern(locale, if (is24) "Hm" else "hm")
    return SimpleDateFormat(pattern, locale).apply { timeZone = zone }.format(Date(millis))
}

/**
 * The schedule editor: name, days, start and end. The times open Android's time picker. A schedule needs a day and a
 * start different from its end; an end before the start runs into the next morning, which it says. [onDelete] is null
 * for a new schedule.
 */
@Composable
private fun ScheduleDialog(
    initial: FocusSchedule,
    isNew: Boolean,
    onSave: (FocusSchedule) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var dayValues by rememberSaveable { mutableStateOf(initial.days.map { it.value }) }
    var start by rememberSaveable { mutableIntStateOf(initial.startMinute) }
    var end by rememberSaveable { mutableIntStateOf(initial.endMinute) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val locale = LocalConfiguration.current.locales[0]
    val draft = initial.copy(name = name.trim(), days = dayValues.map(DayOfWeek::of).toSet(), startMinute = start, endMinute = end)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isNew) R.string.settings_focus_schedule_new else R.string.settings_focus_schedule_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_NAME) },
                    label = { Text(stringResource(R.string.settings_focus_schedule_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("focus_schedule_name"),
                )
                Text(stringResource(R.string.settings_focus_days), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    weekOrder(locale).forEach { day ->
                        FilterChip(
                            selected = day.value in dayValues,
                            onClick = { dayValues = if (day.value in dayValues) dayValues - day.value else dayValues + day.value },
                            label = { Text(day.getDisplayName(TextStyle.SHORT, locale)) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picking = "start" }, modifier = Modifier.weight(1f).testTag("focus_schedule_start")) {
                        Text(stringResource(R.string.settings_focus_starts, minuteText(start)))
                    }
                    OutlinedButton(onClick = { picking = "end" }, modifier = Modifier.weight(1f).testTag("focus_schedule_end")) {
                        Text(stringResource(R.string.settings_focus_ends, minuteText(end)))
                    }
                }
                if (draft.isValid && draft.overnight) {
                    Text(
                        stringResource(R.string.settings_focus_overnight),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onDelete != null) {
                    TextButton(onClick = onDelete, modifier = Modifier.testTag("focus_schedule_delete")) {
                        Text(stringResource(R.string.settings_focus_schedule_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }, enabled = draft.isValid, modifier = Modifier.testTag("focus_schedule_save")) {
                Text(stringResource(R.string.settings_focus_schedule_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
    )
    picking?.let { which ->
        TimeDialog(
            initial = if (which == "start") start else end,
            onPicked = { minute ->
                if (which == "start") start = minute else end = minute
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun TimeDialog(initial: Int, onPicked: (Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initial / 60, initial % 60, DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimePicker(state) },
        confirmButton = { TextButton(onClick = { onPicked(state.hour * 60 + state.minute) }) { Text(stringResource(R.string.settings_focus_time_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
    )
}

private const val MAX_NAME = 40

// The paused apps.

/** The row that leads to the app picker, saying how many apps are chosen. */
@Composable
internal fun focusAppsCells(): List<CustomCell> = listOf(CustomCell("apps") { shapes, highlighted -> FocusAppsCell(shapes, highlighted) })

@Composable
private fun FocusAppsCell(shapes: ListItemShapes, highlighted: Boolean) {
    val host = LocalSettingsHost.current
    val chosen = rememberStored(Prefs.FocusApps)
    SegmentedListItem(
        onClick = { host.open(SettingsTarget.Page(FOCUS_APPS_PAGE)) },
        shapes = shapes,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + "focus_apps"),
        colors = rowColors(highlighted),
        supportingContent = { Text(stringResource(R.string.settings_focus_apps_summary)) },
        trailingContent = {
            if (chosen != null) Text(chosen.size.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        },
    ) { Text(stringResource(R.string.settings_focus_apps)) }
}

/**
 * The page that picks the apps Focus pauses: every app of the phone (work apps too, the launcher itself left out) with
 * a checkbox, under a search field that filters with the launcher's own matching.
 */
@Composable
internal fun FocusAppsPage(padding: PaddingValues) {
    val vm = LocalSettingsViewModel.current
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val chosen = rememberStored(Prefs.FocusApps)
    val labels = rememberStored(Prefs.AppLabels).orEmpty()
    val catalog by graph.catalog.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val own = graph.app.packageName
    val apps = remember(catalog, labels) {
        val order = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
        catalog.apps.filter { it.key.packageName != own }
            .map { app -> labels[app.key.flatten()]?.trim()?.takeIf { it.isNotEmpty() }?.let { app.copy(label = it) } ?: app }
            .sortedWith { a, b -> order.compare(a.label, b.label) }
    }
    val shown: List<AppEntry> = remember(apps, query) {
        if (query.isBlank()) apps else searchApps(query, AppIndex(apps) { it.label }).apps.map { it.item }
    }
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).imePadding()) {
        FocusAppSearch(query, { query = it }, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp))
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            itemsIndexed(shown, key = { _, app -> app.key.flatten() }) { index, app ->
                val flat = app.key.flatten()
                val checked = chosen?.contains(flat) == true
                SegmentedListItem(
                    checked = checked,
                    onCheckedChange = { on -> vm.update(Prefs.FocusApps) { if (on) it + flat else it - flat } },
                    shapes = ListItemDefaults.segmentedShapes(index = index, count = shown.size),
                    enabled = chosen != null,
                    modifier = Modifier.testTag(FOCUS_APP_TAG_PREFIX + flat),
                    colors = rowColors(highlighted = false),
                    leadingContent = { AppIcon(app.key, greyed = false, modifier = Modifier.size(40.dp), work = app.profile == ProfileKind.WORK) },
                    trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
                ) { Text(app.label) }
            }
        }
    }
}

@Composable
private fun FocusAppSearch(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth().testTag("focus_apps_search"),
        singleLine = true,
        shape = CircleShape,
        placeholder = { Text(stringResource(R.string.settings_focus_apps_search)) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.settings_search_clear))
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = scheme.surfaceBright,
            unfocusedContainerColor = scheme.surfaceBright,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}
