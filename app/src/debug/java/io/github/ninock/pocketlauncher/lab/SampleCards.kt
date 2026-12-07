package io.github.ninock.pocketlauncher.lab

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.core.pocketcards.PocketCardsContract
import io.github.ninock.pocketlauncher.pocketcards.PocketCardsProviders
import io.github.ninock.pocketlauncher.settings.SettingsActivity

/**
 * Debug builds only: a sample Pocket cards provider in the launcher itself (L13), so the panel's Pocket cards can be
 * tried without the other Pocket apps. It keeps `docs/contracts/pocket-cards.md` as a provider would: it answers only
 * the default home app, offers one card ("sample") with 6 lines and 5 actions (the launcher shows 5 and 4), and says
 * when the card changed. Its buttons try the launcher's states: Count changes a line, Clear empties the lines for
 * 10 seconds (the card's empty text), Slow answers the next call 3 seconds late (past the launcher's limit, so the last
 * answer stays), and Off switches the cards off for 10 seconds; a line dims the buttons. Its state lives in memory only.
 */
class SampleCardsProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != PocketCardsContract.METHOD_CARDS) return null
        val context = context ?: return null
        if (!callerIsHome(context, callingPackage)) throw SecurityException("Pocket cards are only for the default home app")
        if (SampleCards.slowOnce) {
            SampleCards.slowOnce = false
            SystemClock.sleep(SampleCards.SLOW_MS)
        }
        return SampleCards.reply(context)
    }

    /** Whether [caller] is the phone's default home app; with no default (the chooser, "android") nobody is. */
    private fun callerIsHome(context: Context, caller: String?): Boolean {
        val home = context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName
        return caller != null && home != null && home != "android" && caller == home
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

/** The sample card's buttons and taps, sent by the launcher through the card's `PendingIntent`s (not exported). */
class SampleCardsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val now = SystemClock.elapsedRealtime()
        when (intent.action) {
            SampleCards.COUNT -> SampleCards.count++
            SampleCards.CLEAR -> SampleCards.clearedUntil = now + SampleCards.PAUSE_MS
            SampleCards.SLOW -> SampleCards.slowOnce = true
            SampleCards.OFF -> SampleCards.offUntil = now + SampleCards.PAUSE_MS
            SampleCards.DIM -> SampleCards.available = !SampleCards.available
            else -> return
        }
        SampleCards.changed(context)
        // A pause ends by itself: say so then, too.
        if (intent.action == SampleCards.CLEAR || intent.action == SampleCards.OFF) {
            val app = context.applicationContext
            Handler(Looper.getMainLooper()).postDelayed({ SampleCards.changed(app) }, SampleCards.PAUSE_MS)
        }
    }
}

/** The sample card's state and its reply, as a provider app would build it. */
internal object SampleCards {
    const val COUNT = "io.github.ninock.pocketlauncher.lab.SAMPLE_COUNT"
    const val CLEAR = "io.github.ninock.pocketlauncher.lab.SAMPLE_CLEAR"
    const val SLOW = "io.github.ninock.pocketlauncher.lab.SAMPLE_SLOW"
    const val OFF = "io.github.ninock.pocketlauncher.lab.SAMPLE_OFF"
    const val DIM = "io.github.ninock.pocketlauncher.lab.SAMPLE_DIM"
    private const val NEVER_SHOWN = "io.github.ninock.pocketlauncher.lab.SAMPLE_NEVER_SHOWN"
    const val PAUSE_MS = 10_000L
    const val SLOW_MS = 3_000L

    /** What Count has counted. */
    @Volatile var count = 0

    /** False: the card says its subject is unavailable, so the launcher dims its buttons. */
    @Volatile var available = true

    /** The next call answers [SLOW_MS] late. */
    @Volatile var slowOnce = false

    /** Until then (elapsed realtime), the card has no lines and shows its empty text. */
    @Volatile var clearedUntil = 0L

    /** Until then (elapsed realtime), the cards are switched off: the reply has none. */
    @Volatile var offUntil = 0L

    /** Tells whoever watches `content://<authority>/cards` (the launcher, while the card shows) that it changed. */
    fun changed(context: Context) {
        context.contentResolver.notifyChange(PocketCardsProviders.cardsUri(PocketCardsContract.authority(context.packageName)), null)
    }

    /** The reply to `cards`: version 1 and the one sample card, or no cards while switched off. */
    fun reply(context: Context): Bundle {
        val now = SystemClock.elapsedRealtime()
        val cards = ArrayList<Bundle>()
        if (now >= offUntil) cards += card(context, cleared = now < clearedUntil)
        return Bundle().apply {
            putInt(PocketCardsContract.KEY_VERSION, PocketCardsContract.VERSION)
            putParcelableArrayList(PocketCardsContract.KEY_CARDS, cards)
        }
    }

    private fun card(context: Context, cleared: Boolean): Bundle = Bundle().apply {
        putString(PocketCardsContract.CARD_ID, "sample")
        putString(PocketCardsContract.CARD_TITLE, context.getString(R.string.lab_sample_title))
        putString(PocketCardsContract.CARD_SUBTITLE, context.getString(R.string.lab_sample_subtitle))
        putParcelable(PocketCardsContract.CARD_ICON, Icon.createWithResource(context, R.drawable.ic_dashboard))
        putParcelable(PocketCardsContract.CARD_INTENT, settings(context, 1))
        putString(PocketCardsContract.CARD_EMPTY, context.getString(R.string.lab_sample_empty))
        putBoolean(PocketCardsContract.CARD_AVAILABLE, available)
        putParcelableArrayList(PocketCardsContract.CARD_LINES, if (cleared) ArrayList() else lines(context))
        putParcelableArrayList(
            PocketCardsContract.CARD_ACTIONS,
            arrayListOf(
                action(context, R.string.lab_sample_count, R.drawable.ic_tune, COUNT, 20),
                action(context, R.string.lab_sample_clear, R.drawable.ic_visibility_off, CLEAR, 21),
                action(context, R.string.lab_sample_slow, R.drawable.ic_air, SLOW, 22),
                action(context, R.string.lab_sample_off, R.drawable.ic_flashlight_off, OFF, 23),
                // A fifth action: the launcher shows 4 at most.
                action(context, R.string.lab_sample_never_shown, R.drawable.ic_dashboard, NEVER_SHOWN, 24),
            ),
        )
    }

    private fun lines(context: Context): ArrayList<Bundle> = arrayListOf(
        line(context.getString(R.string.lab_sample_count_line, count), context.getString(R.string.lab_sample_count_hint), Icon.createWithResource(context, R.drawable.ic_tune)),
        line(
            context.getString(if (available) R.string.lab_sample_available else R.string.lab_sample_unavailable),
            context.getString(R.string.lab_sample_dim_hint),
            Icon.createWithResource(context, R.drawable.ic_visibility),
            intent = broadcast(context, DIM, 10),
        ),
        line(context.getString(R.string.lab_sample_image), context.getString(R.string.lab_sample_image_hint), image = Icon.createWithBitmap(picture())),
        line(context.getString(R.string.lab_sample_settings), null, Icon.createWithResource(context, R.drawable.ic_open_in_new), intent = settings(context, 11)),
        line(context.getString(R.string.lab_sample_plain), null),
        // A sixth line: the launcher shows 5 at most.
        line(context.getString(R.string.lab_sample_never_shown), null),
    )

    private fun line(text: String, secondary: String?, icon: Icon? = null, image: Icon? = null, intent: PendingIntent? = null) = Bundle().apply {
        putString(PocketCardsContract.LINE_TEXT, text)
        putString(PocketCardsContract.LINE_SECONDARY, secondary)
        putParcelable(PocketCardsContract.LINE_ICON, icon)
        putParcelable(PocketCardsContract.LINE_IMAGE, image)
        putParcelable(PocketCardsContract.LINE_INTENT, intent)
    }

    private fun action(context: Context, label: Int, icon: Int, action: String, requestCode: Int) = Bundle().apply {
        putString(PocketCardsContract.ACTION_LABEL, context.getString(label))
        putParcelable(PocketCardsContract.ACTION_ICON, Icon.createWithResource(context, icon))
        putParcelable(PocketCardsContract.ACTION_INTENT, broadcast(context, action, requestCode))
    }

    private fun broadcast(context: Context, action: String, requestCode: Int): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode,
        Intent(context, SampleCardsReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun settings(context: Context, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        SettingsActivity.intent(context, SettingsSection.PANEL),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** A 512 × 256 picture, larger than the contract's 256 px, which the launcher draws smaller. */
    private fun picture(): Bitmap = createBitmap(512, 256).also { bitmap ->
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 512f, 256f, 0xFF6750A4.toInt(), 0xFF7D5260.toInt(), Shader.TileMode.CLAMP) }
        Canvas(bitmap).drawRect(0f, 0f, 512f, 256f, paint)
    }
}
