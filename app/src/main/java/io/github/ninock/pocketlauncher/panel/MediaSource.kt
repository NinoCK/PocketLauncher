package io.github.ninock.pocketlauncher.panel

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import androidx.annotation.MainThread
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.get
import androidx.core.graphics.scale
import io.github.ninock.pocketlauncher.system.PocketNotificationListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.roundToInt

/** The media session the card shows: what plays, from which app, and which controls it offers. */
@Immutable
data class MediaInfo(
    val packageName: String,
    val appLabel: String?,
    val title: String?,
    val artist: String?,
    /** At most [MediaSource.ARTWORK_MAX_PX] on its longer side; the same instance until the artwork really changes. */
    val artwork: ImageBitmap?,
    val playing: Boolean,
    val canPrevious: Boolean,
    val canNext: Boolean,
)

/** What the media card can show. */
sealed interface MediaState {
    /** Not looked at yet (the card isn't shown, or is just connecting). */
    data object Unknown : MediaState

    /** The launcher has no notification access, which `getActiveSessions` needs: the card asks for it. */
    data object NoAccess : MediaState

    /** Nothing is playing, and no app has a session open. */
    data object Idle : MediaState

    data class Active(val info: MediaInfo) : MediaState
}

/**
 * The media card's source (spec §6.7): the active media sessions through `MediaSessionManager.getActiveSessions`, with
 * the launcher's own notification listener as the permission gate, and the active-sessions listener. It prefers the
 * playing session (else the first the system lists), follows it with a `MediaController.Callback`, and offers its
 * transport controls. Artwork is capped at [ARTWORK_MAX_PX] and replaced only when the picture itself changes (players
 * send a new bitmap of the same cover every few seconds), so the card doesn't redraw for nothing.
 *
 * Dormant while hidden: it does nothing until [connect], and lets everything go at the last [disconnect]. All session
 * work runs on its own handler thread, never on the main thread.
 */
class MediaSource(context: Context) {
    private val app = context.applicationContext
    private val threadHolder = lazy { HandlerThread("panel-media").apply { start() } }
    private val thread by threadHolder
    private val handler by lazy { Handler(thread.looper) }
    private var closed = false
    private val manager: MediaSessionManager? = app.getSystemService(MediaSessionManager::class.java)

    private val _state = MutableStateFlow<MediaState>(MediaState.Unknown)
    val state: StateFlow<MediaState> = _state.asStateFlow()

    private var users = 0

    // The handler thread's own state.
    private var active = false
    private var listening = false
    private var controller: MediaController? = null
    private var artworkKey: Long? = null
    private var artwork: ImageBitmap? = null
    private val labels = HashMap<String, String?>()

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { sessions -> choose(sessions.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            // The one that was playing paused, or another may have started: look again.
            reload()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()

        override fun onSessionDestroyed() = reload()
    }

    /** The card is shown: start following the sessions (checking notification access first). */
    @MainThread
    fun connect() {
        if (closed) return
        if (users++ == 0) handler.post(::start)
    }

    /**
     * Home's view model is going away: stop following the sessions and end the media thread (after the stop, which
     * runs on it). The source can't be connected again.
     */
    @MainThread
    fun close() {
        if (closed) return
        closed = true
        users = 0
        if (!threadHolder.isInitialized()) return
        handler.post(::stop)
        thread.quitSafely()
    }

    /** The card is gone or hidden: stop following them. */
    @MainThread
    fun disconnect() {
        if (users == 0) return
        if (--users == 0) handler.post(::stop)
    }

    /** Play or pause the session shown. */
    fun playPause() = control { c ->
        val playing = c.playbackState?.state.let { it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING }
        if (playing) c.transportControls.pause() else c.transportControls.play()
    }

    fun next() = control { it.transportControls.skipToNext() }

    fun previous() = control { it.transportControls.skipToPrevious() }

    /**
     * Opens what the session shown belongs to: its own activity (`sessionActivity`), else its app. [fallback] is
     * called (on the media thread) with the package when the session has no activity, or it can't be started.
     */
    fun open(fallback: (String) -> Unit) = control { c ->
        val pending = c.sessionActivity
        if (pending == null || !send(pending)) fallback(c.packageName)
    }

    private fun send(pending: PendingIntent): Boolean = try {
        val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+: a pending intent from another app may start its activity only if the launcher, in front,
            // lends it its own right to.
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            } else {
                @Suppress("DEPRECATION")
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            }
            ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode).toBundle()
        } else {
            null
        }
        pending.send(app, 0, null, null, null, null, options)
        true
    } catch (e: PendingIntent.CanceledException) {
        Log.w(TAG, "The media session's activity is gone", e)
        false
    } catch (e: RuntimeException) {
        Log.w(TAG, "The media session's activity couldn't be started", e)
        false
    }

    private fun control(block: (MediaController) -> Unit) {
        if (closed) return
        handler.post {
            val c = controller ?: return@post
            try {
                block(c)
            } catch (e: RuntimeException) {
                // The session went away mid-call (its app died): the next callback or reload shows what is left.
                Log.w(TAG, "Media control failed", e)
            }
        }
    }

    // On the media thread.

    private fun start() {
        active = true
        val manager = manager ?: return run { _state.value = MediaState.Idle }
        if (!PocketNotificationListener.accessGranted(app)) {
            _state.value = MediaState.NoAccess
            return
        }
        val component = PocketNotificationListener.component(app)
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
            listening = true
            choose(manager.getActiveSessions(component))
        } catch (e: SecurityException) {
            Log.i(TAG, "No notification access for media sessions", e)
            _state.value = MediaState.NoAccess
        } catch (e: RuntimeException) {
            Log.w(TAG, "Media sessions unavailable", e)
            _state.value = MediaState.Idle
        }
    }

    private fun stop() {
        active = false
        if (listening) {
            try {
                manager?.removeOnActiveSessionsChangedListener(sessionsListener)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Couldn't stop listening to media sessions", e)
            }
            listening = false
        }
        track(null)
        artworkKey = null
        artwork = null
        _state.value = MediaState.Unknown
    }

    private fun reload() {
        if (!active) return
        val manager = manager ?: return
        try {
            choose(manager.getActiveSessions(PocketNotificationListener.component(app)))
        } catch (e: SecurityException) {
            // Access was turned off meanwhile.
            track(null)
            _state.value = MediaState.NoAccess
        } catch (e: RuntimeException) {
            Log.w(TAG, "Media sessions unavailable", e)
        }
    }

    private fun choose(sessions: List<MediaController>) {
        if (!active) return
        val chosen = try {
            sessions.firstOrNull { it.playbackState?.state.isPlaying() } ?: sessions.firstOrNull()
        } catch (e: RuntimeException) {
            Log.w(TAG, "A media session went away while choosing", e)
            null
        }
        track(chosen)
        publish()
    }

    /** Follows [next] (null: none), keeping the current one when it is the same session. */
    private fun track(next: MediaController?) {
        val current = controller
        if (current != null && next != null && current.sessionToken == next.sessionToken) return
        try {
            current?.unregisterCallback(callback)
        } catch (e: RuntimeException) {
            Log.d(TAG, "Unregistering a gone session", e)
        }
        controller = next
        try {
            next?.registerCallback(callback, handler)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't follow the media session", e)
            controller = null
        }
    }

    private fun publish() {
        if (!active) return
        val c = controller ?: return run { _state.value = MediaState.Idle }
        val next = try {
            val metadata = c.metadata
            val playback = c.playbackState
            val title = metadata?.text(MediaMetadata.METADATA_KEY_TITLE) ?: metadata?.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            val artist = metadata?.text(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: metadata?.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            val actions = playback?.actions ?: 0L
            if (title == null && artist == null && !playback?.state.isPlaying()) {
                MediaState.Idle
            } else {
                MediaState.Active(
                    MediaInfo(
                        packageName = c.packageName,
                        appLabel = labelOf(c.packageName),
                        title = title,
                        artist = artist,
                        artwork = artworkOf(metadata),
                        playing = playback?.state.isPlaying(),
                        canPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
                        canNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
                    ),
                )
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "The media session went away", e)
            MediaState.Idle
        }
        _state.value = next
    }

    private fun MediaMetadata.text(key: String): String? = getString(key)?.trim()?.takeIf { it.isNotEmpty() }

    private fun Int?.isPlaying(): Boolean = this == PlaybackState.STATE_PLAYING || this == PlaybackState.STATE_BUFFERING

    private fun labelOf(packageName: String): String? = labels.getOrPut(packageName) {
        try {
            val pm = app.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (_: Exception) {
            null
        }
    }

    /** The session's artwork, capped, and the very same picture as before when only the bitmap object changed. */
    private fun artworkOf(metadata: MediaMetadata?): ImageBitmap? {
        val bitmap = metadata?.let {
            it.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }
        if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) {
            artworkKey = null
            artwork = null
            return null
        }
        val readable = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return artwork else bitmap
        val key = fingerprint(readable)
        if (key == artworkKey) return artwork
        val longer = max(readable.width, readable.height)
        val capped = if (longer <= ARTWORK_MAX_PX) {
            readable
        } else {
            val ratio = ARTWORK_MAX_PX.toFloat() / longer
            readable.scale((readable.width * ratio).roundToInt().coerceAtLeast(1), (readable.height * ratio).roundToInt().coerceAtLeast(1))
        }
        artworkKey = key
        artwork = capped.asImageBitmap()
        return artwork
    }

    /** A cheap fingerprint of a picture: its size and an 8 × 8 grid of sampled pixels. */
    private fun fingerprint(bitmap: Bitmap): Long {
        var hash = 1125899906842597L
        hash = 31 * hash + bitmap.width
        hash = 31 * hash + bitmap.height
        for (gy in 0 until SAMPLES) {
            for (gx in 0 until SAMPLES) {
                val x = ((gx + 0.5f) * bitmap.width / SAMPLES).toInt().coerceIn(0, bitmap.width - 1)
                val y = ((gy + 0.5f) * bitmap.height / SAMPLES).toInt().coerceIn(0, bitmap.height - 1)
                hash = 31 * hash + bitmap[x, y]
            }
        }
        return hash
    }

    companion object {
        /** The longest side the card's artwork is kept at, in pixels. */
        const val ARTWORK_MAX_PX = 256
        private const val SAMPLES = 8
        private const val TAG = "MediaSource"
    }
}
