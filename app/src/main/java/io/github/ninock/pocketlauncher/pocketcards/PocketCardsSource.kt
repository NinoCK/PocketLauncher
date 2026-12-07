package io.github.ninock.pocketlauncher.pocketcards

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import androidx.compose.runtime.Immutable
import io.github.ninock.pocketlauncher.core.pocketcards.PocketCardsContract
import io.github.ninock.pocketlauncher.core.pocketcards.afterCall
import io.github.ninock.pocketlauncher.core.pocketcards.whileAsking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What the panel knows of Pocket cards: the apps offering them ([providers], null until looked for) and what each has
 * answered ([cards], by authority; kept while home lives, so a card shows its last answer at once when the panel opens
 * again).
 */
@Immutable
data class PocketCardsState(
    val providers: List<PocketCardsProvider>? = null,
    val cards: Map<String, LauncherProviderCards> = emptyMap(),
) {
    /** The authorities of [providers]; null until they have been looked for. */
    val authorities: Set<String>? get() = providers?.mapTo(HashSet()) { it.authority }

    /** The provider of [authority], when it is on the phone. */
    fun provider(authority: String): PocketCardsProvider? = providers?.firstOrNull { it.authority == authority }
}

/**
 * The Pocket cards' source (L13; `docs/contracts/pocket-cards.md`), over [PocketCardsProviders]. Like the News tab's
 * source, it is dormant while the panel is hidden:
 * - **While the Cards tab shows** ([connect] … [disconnect]) it looks for the apps offering cards, and again whenever a
 *   package changes ([packageChanges]); nothing is called for that.
 * - **While a Pocket card shows** ([watch] … [unwatch], per provider) it asks that card's provider for its cards, watches
 *   `content://<authority>/cards` with a `ContentObserver`, and asks again after each burst of change notices.
 * - **"Add card"** ([askAll]) looks for the apps again and asks each one for its cards, once.
 *
 * Every call runs on the IO dispatcher and is waited for at most [PocketCardsContract.CALL_TIMEOUT_MS]; a failed or late
 * call leaves the last good answer showing (`:core`'s [afterCall]). A provider has at most one call running: a late one
 * is waited for again rather than piled on, since a binder call can't be cancelled. [scope] is home's view model's
 * (main thread), where all the state lives.
 */
class PocketCardsSource(context: Context, private val scope: CoroutineScope, private val packageChanges: Flow<String>) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(PocketCardsState())

    /** The apps offering cards and what each has answered. */
    val state: StateFlow<PocketCardsState> = _state.asStateFlow()

    private var users = 0
    private var discovery: Job? = null

    /** The providers whose cards are shown now, with how many cards show each. */
    private val watches = HashMap<String, Watch>()

    /** The call running for each provider (by authority): at most one each. */
    private val calls = HashMap<String, Deferred<LauncherCardsReply?>>()

    private class Watch(var users: Int = 0, var job: Job? = null)

    /** The Cards tab shows: look for the apps offering cards, now and on every package change while it shows. */
    @MainThread
    fun connect() {
        if (users++ != 0) return
        discovery = scope.launch {
            discover()
            // Conflated, so a burst of package changes never holds up the catalog that announces them.
            packageChanges.conflate().collect { discover() }
        }
    }

    /** The Cards tab is gone or hidden. */
    @MainThread
    fun disconnect() {
        if (users == 0) return
        if (--users == 0) {
            discovery?.cancel()
            discovery = null
        }
    }

    /** A card of the provider [authority] shows: ask it for its cards, and again whenever it says they changed. */
    @MainThread
    fun watch(authority: String) {
        val watch = watches.getOrPut(authority) { Watch() }
        if (watch.users++ != 0) return
        watch.job = scope.launch { followProvider(authority) }
    }

    /** That card is gone or hidden. */
    @MainThread
    fun unwatch(authority: String) {
        val watch = watches[authority] ?: return
        if (--watch.users == 0) {
            watch.job?.cancel()
            watches.remove(authority)
        }
    }

    /** "Add card" opened: look for the apps offering cards again, and ask each one for its cards. */
    @MainThread
    fun askAll() {
        scope.launch {
            for (provider in discover()) launch { ask(provider) }
        }
    }

    /** Looks for the apps offering cards; what is known of an app that's gone is dropped. */
    private suspend fun discover(): List<PocketCardsProvider> {
        val found = withContext(Dispatchers.IO) { PocketCardsProviders.discover(app) }
        val authorities = found.mapTo(HashSet()) { it.authority }
        _state.update { it.copy(providers = found, cards = it.cards.filterKeys { authority -> authority in authorities }) }
        return found
    }

    /** Asks the provider [authority] while it is on the phone (it may come, go, or be updated while its card shows). */
    private suspend fun followProvider(authority: String) {
        _state.map { it.provider(authority) }.distinctUntilChanged().collectLatest { provider ->
            if (provider != null) observeAndAsk(provider)
        }
    }

    /** Asks [provider] for its cards, then again for each burst of its change notices, until cancelled. */
    private suspend fun observeAndAsk(provider: PocketCardsProvider) {
        val notices = Channel<Unit>(Channel.CONFLATED)
        // This run's own observer: a later run's registration is never the one this run's end removes.
        val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
                notices.trySend(Unit)
            }
        }
        var observing = false
        try {
            try {
                app.contentResolver.registerContentObserver(PocketCardsProviders.cardsUri(provider.authority), true, observer)
                observing = true
            } catch (e: RuntimeException) {
                Log.w(TAG, "${provider.packageName}'s change notices can't be watched", e)
            }
            while (true) {
                ask(provider)
                notices.receive()
                delay(NOTICE_DEBOUNCE_MS)
                notices.tryReceive()
            }
        } finally {
            if (observing) app.contentResolver.unregisterContentObserver(observer)
        }
    }

    /** Asks [provider] for its cards and keeps the answer, or on a failure what it had (`:core`'s [afterCall]). */
    private suspend fun ask(provider: PocketCardsProvider) {
        val authority = provider.authority
        _state.update { it.copy(cards = it.cards + (authority to whileAsking(it.cards[authority]))) }
        val reply = call(provider)
        _state.update { current ->
            // Gone from the phone while it was asked: nothing to keep.
            if (current.provider(authority) == null) current else current.copy(cards = current.cards + (authority to afterCall(current.cards[authority], reply)))
        }
    }

    /**
     * [provider]'s reply, waited for at most [PocketCardsContract.CALL_TIMEOUT_MS]; null when the call failed or is late.
     * A late call goes on (a binder call can't be stopped) and the next ask waits for it again instead of starting
     * another, so a provider that hangs is never asked twice at once.
     */
    private suspend fun call(provider: PocketCardsProvider): LauncherCardsReply? {
        val authority = provider.authority
        val running = calls[authority]?.takeIf { it.isActive }
            ?: scope.async(Dispatchers.IO) { PocketCardsProviders.cards(app, provider) }.also { calls[authority] = it }
        val reply = withTimeoutOrNull(PocketCardsContract.CALL_TIMEOUT_MS) { running.await() }
        if (running.isActive) {
            Log.w(TAG, "${provider.packageName} didn't answer within ${PocketCardsContract.CALL_TIMEOUT_MS} ms")
        } else {
            calls.remove(authority, running)
        }
        return reply
    }

    private companion object {
        const val TAG = "PocketCardsSource"
        const val NOTICE_DEBOUNCE_MS = 250L
    }
}
