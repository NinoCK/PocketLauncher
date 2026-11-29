package io.github.ninock.pocketlauncher.searchbar

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.compose.runtime.Immutable
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItem
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItems
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarPosition
import io.github.ninock.pocketlauncher.core.weather.TemperatureChoice
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.weather.WeatherRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Where home's search bar sits and the items it shows now, in order (at most three). */
@Immutable
data class SearchBarLook(val position: SearchBarPosition = SearchBarPosition.BOTTOM, val items: List<SearchBarItem> = emptyList())

/**
 * The search bar's settings and what its items need (batch I), for home's view model: where the bar sits, which items
 * it shows (those turned on that can work on this phone, at most three), the weather, the flashlight, and whether a
 * speech recogniser is there (checked when home is made and on every resume, off the main thread).
 */
class SearchBarSources(private val graph: AppGraph, private val scope: CoroutineScope) {
    val torch = Torch(graph.app, scope)

    val weather: WeatherRepository get() = graph.weather

    private val _voice = MutableStateFlow<Boolean?>(null)

    /** Whether an app answers the speech recogniser's intent; null until checked. */
    val voiceAvailable: StateFlow<Boolean?> = _voice.asStateFlow()

    /** °C, °F or the region's, as set. */
    val units: StateFlow<TemperatureChoice> = graph.settings.flow(Prefs.WeatherUnits)
        .stateIn(scope, SharingStarted.Eagerly, Prefs.WeatherUnits.default)

    /**
     * The bar's position and items; null until the settings have loaded, so home is never first drawn with the bar in
     * the wrong place. An item that can't work here, or isn't known to yet, is left out.
     */
    val look: StateFlow<SearchBarLook?> = combine(
        graph.settings.flow(Prefs.SearchBarPosition),
        // The camera service is asked about a flash only once the flashlight is turned on for the bar.
        graph.settings.flow(Prefs.SearchBarItems).map(SearchBarItems::decode).onEach { if (it.isOn(SearchBarItem.FLASHLIGHT)) torch.check() },
        _voice,
        torch.available,
    ) { position, items, voice, flash ->
        SearchBarLook(position, items.visible { available(it, voice, flash) })
    }.stateIn(scope, SharingStarted.Eagerly, null)

    init {
        refreshOnResume()
    }

    /** A speech recogniser may have been installed or removed while home was away. */
    fun refreshOnResume() {
        scope.launch(Dispatchers.IO) { _voice.value = voiceSearchAvailable(graph.app) }
    }

    companion object {
        /** Whether [item] can work, given what is known of the phone; unknown counts as no, until it is known. */
        fun available(item: SearchBarItem, voice: Boolean?, flash: Boolean?): Boolean = when (item) {
            SearchBarItem.VOICE -> voice == true
            SearchBarItem.FLASHLIGHT -> flash == true
            SearchBarItem.WEATHER, SearchBarItem.DATE, SearchBarItem.SETTINGS -> true
        }

        /** The system's speech recogniser, free-form, for one result. */
        fun voiceIntent(prompt: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)

        /** Whether an app answers [voiceIntent] (a package-manager query: IO only). */
        fun voiceSearchAvailable(context: Context): Boolean = try {
            context.packageManager.resolveActivity(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), PackageManager.MATCH_DEFAULT_ONLY) != null
        } catch (_: RuntimeException) {
            false
        }
    }
}

/** Starts the speech recogniser for home's voice search; its text then goes to search like typed text. */
fun interface VoiceSearchHost {
    /** False when no recogniser could be started. */
    fun startVoiceSearch(): Boolean
}
