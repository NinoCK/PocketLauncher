package io.github.ninock.pocketlauncher.settings

import android.Manifest
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.searchbar.ItemState
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItem
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItems
import io.github.ninock.pocketlauncher.core.weather.OpenMeteo
import io.github.ninock.pocketlauncher.core.weather.WeatherLocationMode
import io.github.ninock.pocketlauncher.core.weather.WeatherPlace
import io.github.ninock.pocketlauncher.core.weather.decodePlace
import io.github.ninock.pocketlauncher.core.weather.encodePlace
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.searchbar.SearchBarSources
import io.github.ninock.pocketlauncher.searchbar.Torch
import io.github.ninock.pocketlauncher.system.SystemActions
import io.github.ninock.pocketlauncher.weather.hasLocationPermission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException

/** Test tag of a search-bar item's row in the settings: this prefix plus the item's name. */
const val SEARCH_BAR_ITEM_ROW_TAG_PREFIX = "setting:search_bar_item:"

/** Test tags of the weather's location rows: "Use my location", "Choose a city", and the city search field. */
const val WEATHER_DEVICE_TAG = "setting:weather_location:device"
const val WEATHER_CITY_TAG = "setting:weather_location:city"
const val WEATHER_CITY_SEARCH_TAG = "setting:weather_location:search"

/**
 * Settings › Search bar › Items (batch I): a note on the limit, then one list item per item in the bar's order, each
 * with its switch and Move up / Move down. An item that can't work on this phone (no speech recogniser, no flash) is
 * disabled and says why; one turned on past the first three says it is hidden. Turning on Weather while it is set to
 * the phone's location asks for location access, from here (never from home).
 */
@Composable
internal fun searchBarItemCells(): List<CustomCell> {
    val vm = LocalSettingsViewModel.current
    val stored = rememberStored(Prefs.SearchBarItems) ?: return emptyList()
    val mode = rememberStored(Prefs.WeatherLocation)
    val items = remember(stored) { SearchBarItems.decode(stored) }
    // Unknown until checked: taken as there, so nothing says "no flashlight" for a moment on a phone with one.
    val voice = rememberResumedCheck<Boolean?>(null) { graph -> SearchBarSources.voiceSearchAvailable(graph.app) }
    val flash = rememberResumedCheck<Boolean?>(null) { graph -> Torch.hasFlash(graph.app) }
    val available: (SearchBarItem) -> Boolean = { SearchBarSources.available(it, voice ?: true, flash ?: true) }
    val location = rememberLocationRequest()
    // Checked off the main thread, on every resume (it may have been given in App info meanwhile).
    val located = rememberResumedCheck<Boolean?>(null) { graph -> hasLocationPermission(graph.app) }
    val limit = CustomCell("limit") { shapes, highlighted ->
        SegmentedListItem(
            shapes = shapes,
            colors = rowColors(highlighted),
            supportingContent = { Text(stringResource(R.string.settings_items_limit)) },
        ) { Text(stringResource(R.string.settings_search_bar_items)) }
    }
    return listOf(limit) + items.order.mapIndexed { index, item ->
        CustomCell(item.name) { shapes, highlighted ->
            val state = items.stateOf(item, available)
            val enabled = state != ItemState.UNAVAILABLE
            val on = items.isOn(item)
            val name = stringResource(item.label())
            val toggle: (Boolean) -> Unit = { checked ->
                vm.update(Prefs.SearchBarItems) { SearchBarItems.decode(it).turned(item, checked).encode() }
                if (checked && item == SearchBarItem.WEATHER && mode != WeatherLocationMode.CITY && located == false) location.ask()
            }
            val move: (Int) -> Unit = { by -> vm.update(Prefs.SearchBarItems) { SearchBarItems.decode(it).moved(item, by).encode() } }
            SegmentedListItem(
                checked = on && enabled,
                onCheckedChange = toggle,
                shapes = shapes,
                enabled = enabled,
                modifier = Modifier.testTag(SEARCH_BAR_ITEM_ROW_TAG_PREFIX + item.name),
                colors = rowColors(highlighted),
                leadingContent = { Icon(item.icon(), contentDescription = null) },
                supportingContent = {
                    Text(
                        stringResource(
                            when {
                                state == ItemState.UNAVAILABLE && item == SearchBarItem.VOICE -> R.string.settings_item_no_voice
                                state == ItemState.UNAVAILABLE -> R.string.settings_item_no_flash
                                state == ItemState.HIDDEN_BY_LIMIT -> R.string.settings_item_hidden
                                else -> item.summary()
                            },
                        ),
                    )
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { move(-1) }, enabled = index > 0) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.settings_item_move_up, name))
                        }
                        IconButton(onClick = { move(1) }, enabled = index < items.order.lastIndex) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.settings_item_move_down, name))
                        }
                        Switch(checked = on && enabled, onCheckedChange = null, enabled = enabled)
                    }
                },
            ) { Text(name) }
        }
    }
}

private fun SearchBarItem.label(): Int = when (this) {
    SearchBarItem.WEATHER -> R.string.settings_item_weather
    SearchBarItem.VOICE -> R.string.settings_item_voice
    SearchBarItem.DATE -> R.string.settings_item_date
    SearchBarItem.FLASHLIGHT -> R.string.settings_item_flashlight
    SearchBarItem.SETTINGS -> R.string.settings_item_settings
}

private fun SearchBarItem.summary(): Int = when (this) {
    SearchBarItem.WEATHER -> R.string.settings_item_weather_summary
    SearchBarItem.VOICE -> R.string.settings_item_voice_summary
    SearchBarItem.DATE -> R.string.settings_item_date_summary
    SearchBarItem.FLASHLIGHT -> R.string.settings_item_flashlight_summary
    SearchBarItem.SETTINGS -> R.string.settings_item_settings_summary
}

@Composable
private fun SearchBarItem.icon(): ImageVector = when (this) {
    SearchBarItem.WEATHER -> ImageVector.vectorResource(R.drawable.ic_weather_partly_cloudy_day)
    SearchBarItem.VOICE -> ImageVector.vectorResource(R.drawable.ic_mic)
    SearchBarItem.DATE -> Icons.Rounded.DateRange
    SearchBarItem.FLASHLIGHT -> ImageVector.vectorResource(R.drawable.ic_flashlight_on)
    SearchBarItem.SETTINGS -> Icons.Rounded.Settings
}

/**
 * Asks for approximate location access, from the settings screen (a window of its own, so the system's dialog is fine
 * here). Once Android won't ask any more (refused for good), it opens the launcher's App info instead, where it can
 * still be given.
 */
@Composable
private fun rememberLocationRequest(): LocationRequest {
    val activity = LocalActivity.current
    val context = LocalContext.current
    var refusedForGood by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refusedForGood = !granted && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
    return LocationRequest(refusedForGood) {
        if (refusedForGood) {
            try {
                context.startActivity(SystemActions.launcherAppInfoIntent(context))
            } catch (_: android.content.ActivityNotFoundException) {
                // Nothing to open: the row keeps saying what is missing.
            }
        } else {
            request.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }
}

/** Asks for location access ([ask]); [refusedForGood] once Android won't ask any more, when [ask] opens App info. */
private class LocationRequest(val refusedForGood: Boolean, val ask: () -> Unit)

/** Where the city search stands. */
private sealed interface CitySearch {
    data object Idle : CitySearch

    data object Searching : CitySearch

    data class Found(val query: String, val places: List<WeatherPlace>) : CitySearch

    data object Failed : CitySearch
}

/**
 * Settings › Search bar › Weather › Location: "Use my location" (asking for approximate location access here when it
 * isn't given) or "Choose a city", with a search field that asks Open-Meteo's geocoding for up to five places named
 * like what is typed (after a short pause) and lists them to pick from. The search only runs while Weather is on, in
 * the app's language.
 */
@Composable
internal fun weatherLocationCells(): List<CustomCell> {
    val vm = LocalSettingsViewModel.current
    val context = LocalContext.current
    val graph = (context.applicationContext as PocketLauncherApp).graph
    val mode = rememberStored(Prefs.WeatherLocation) ?: return emptyList()
    val place = decodePlace(rememberStored(Prefs.WeatherPlace))
    val weatherOn = rememberStored(Prefs.SearchBarItems)?.let { SearchBarItems.decode(it).isOn(SearchBarItem.WEATHER) } ?: false
    // Checked off the main thread, on every resume (it may have been given in App info meanwhile).
    val granted = rememberResumedCheck<Boolean?>(null) { hasLocationPermission(it.app) } != false
    val location = rememberLocationRequest()
    var query by rememberSaveable { mutableStateOf("") }
    var search by remember { mutableStateOf<CitySearch>(CitySearch.Idle) }
    val language = LocalConfiguration.current.locales[0].language
    LaunchedEffect(query, weatherOn, language) {
        val clean = OpenMeteo.cleanQuery(query)
        if (clean == null || !weatherOn) {
            search = CitySearch.Idle
            return@LaunchedEffect
        }
        // Each pause in typing asks once; a new letter cancels what is out.
        delay(SEARCH_PAUSE_MS)
        search = CitySearch.Searching
        search = try {
            CitySearch.Found(clean, graph.weather.searchPlaces(clean, language))
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            CitySearch.Failed
        } catch (e: RuntimeException) {
            // Anything unexpected from the platform: the search failed, settings carry on.
            Log.w("CitySearch", "The city search failed", e)
            CitySearch.Failed
        }
    }

    val cells = ArrayList<CustomCell>()
    cells += CustomCell("device") { shapes, highlighted ->
        val selected = mode == WeatherLocationMode.DEVICE
        SegmentedListItem(
            selected = selected,
            onClick = {
                vm.set(Prefs.WeatherLocation, WeatherLocationMode.DEVICE)
                if (!granted) location.ask()
            },
            shapes = shapes,
            modifier = Modifier.testTag(WEATHER_DEVICE_TAG),
            colors = rowColors(highlighted),
            leadingContent = { RadioButton(selected = selected, onClick = null) },
            trailingContent = { Icon(painterResource(R.drawable.ic_my_location), contentDescription = null) },
            supportingContent = {
                Text(
                    stringResource(
                        when {
                            granted -> R.string.settings_weather_use_location_summary
                            location.refusedForGood -> R.string.settings_weather_location_blocked
                            else -> R.string.settings_weather_location_ask
                        },
                    ),
                )
            },
        ) { Text(stringResource(R.string.settings_weather_use_location)) }
    }
    cells += CustomCell("city") { shapes, highlighted ->
        val selected = mode == WeatherLocationMode.CITY
        SegmentedListItem(
            selected = selected,
            onClick = { vm.set(Prefs.WeatherLocation, WeatherLocationMode.CITY) },
            shapes = shapes,
            modifier = Modifier.testTag(WEATHER_CITY_TAG),
            colors = rowColors(highlighted),
            leadingContent = { RadioButton(selected = selected, onClick = null) },
            trailingContent = { Icon(painterResource(R.drawable.ic_location_city), contentDescription = null) },
            supportingContent = { Text(place?.let { listOfNotNull(it.name, it.detail).joinToString(" · ") } ?: stringResource(R.string.settings_weather_city_none)) },
        ) { Text(stringResource(R.string.settings_weather_city)) }
    }
    if (mode == WeatherLocationMode.CITY) {
        cells += CustomCell("search") { shapes, highlighted ->
            SegmentedListItem(
                shapes = shapes,
                colors = rowColors(highlighted),
                supportingContent = if (weatherOn) null else ({ Text(stringResource(R.string.settings_weather_city_needs_weather)) }),
            ) {
                CityField(query, onQueryChange = { query = it }, enabled = weatherOn)
            }
        }
        when (val now = search) {
            CitySearch.Idle -> Unit
            CitySearch.Searching -> cells += CustomCell("searching") { shapes, highlighted ->
                SegmentedListItem(
                    shapes = shapes,
                    colors = rowColors(highlighted),
                    leadingContent = { LoadingIndicator(Modifier.size(24.dp)) },
                ) { Text(stringResource(R.string.settings_weather_city_searching)) }
            }
            CitySearch.Failed -> cells += CustomCell("failed") { shapes, highlighted ->
                SegmentedListItem(shapes = shapes, colors = rowColors(highlighted)) { Text(stringResource(R.string.settings_weather_city_failed)) }
            }
            is CitySearch.Found -> if (now.places.isEmpty()) {
                cells += CustomCell("none") { shapes, highlighted ->
                    SegmentedListItem(shapes = shapes, colors = rowColors(highlighted)) {
                        Text(stringResource(R.string.settings_weather_city_no_results, now.query))
                    }
                }
            } else {
                now.places.forEachIndexed { index, found ->
                    cells += CustomCell("place:$index") { shapes, highlighted ->
                        SegmentedListItem(
                            onClick = {
                                vm.set(Prefs.WeatherPlace, encodePlace(found))
                                vm.set(Prefs.WeatherLocation, WeatherLocationMode.CITY)
                                query = ""
                            },
                            shapes = shapes,
                            modifier = Modifier.testTag("$WEATHER_CITY_SEARCH_TAG:$index"),
                            colors = rowColors(highlighted),
                            leadingContent = { Icon(painterResource(R.drawable.ic_location_city), contentDescription = null) },
                            supportingContent = found.detail?.let { { Text(it) } },
                        ) { Text(found.name) }
                    }
                }
            }
        }
    }
    return cells
}

/** The city search's field, shaped like the settings' own search. */
@Composable
private fun CityField(query: String, onQueryChange: (String) -> Unit, enabled: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    TextField(
        value = query,
        onValueChange = { onQueryChange(it.take(OpenMeteo.MAX_QUERY)) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag(WEATHER_CITY_SEARCH_TAG),
        singleLine = true,
        shape = CircleShape,
        placeholder = { Text(stringResource(R.string.settings_weather_city_search)) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.settings_weather_city_search_clear))
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        // The places come as typing pauses; the search key just puts the keyboard away.
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = scheme.surfaceContainerHigh,
            unfocusedContainerColor = scheme.surfaceContainerHigh,
            disabledContainerColor = scheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
    )
}

/** How long typing must pause before the city search asks Open-Meteo. */
private const val SEARCH_PAUSE_MS = 400L
