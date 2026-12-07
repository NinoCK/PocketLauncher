package io.github.ninock.pocketlauncher.pocketcards

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import io.github.ninock.pocketlauncher.core.pocketcards.PocketCard
import io.github.ninock.pocketlauncher.core.pocketcards.PocketCardsContract
import io.github.ninock.pocketlauncher.core.pocketcards.PocketCardsReply
import io.github.ninock.pocketlauncher.core.pocketcards.ProviderCards
import io.github.ninock.pocketlauncher.core.pocketcards.ReplyBundle
import io.github.ninock.pocketlauncher.core.pocketcards.ReplyTypes
import io.github.ninock.pocketlauncher.core.pocketcards.imageSize
import io.github.ninock.pocketlauncher.core.pocketcards.parseCardsReply

/** A Pocket card as the panel draws it: its glyphs and thumbnails already drawn to bitmaps, its intents to send. */
typealias LauncherPocketCard = PocketCard<ImageBitmap, PendingIntent>

/** What the launcher has of one provider's cards, in the panel's types. */
typealias LauncherProviderCards = ProviderCards<ImageBitmap, PendingIntent>

/** A provider's reply to `cards`, in the panel's types. */
typealias LauncherCardsReply = PocketCardsReply<ImageBitmap, PendingIntent>

/** An app offering Pocket cards, as found on the phone: its provider's [authority], and the app's [packageName] and [label]. */
@Immutable
data class PocketCardsProvider(val authority: String, val packageName: String, val label: String)

/**
 * The Pocket cards seam (L13; `docs/contracts/pocket-cards.md`): finding the apps that offer cards, and asking one for
 * them. The call goes through an *unstable* `ContentProviderClient`, so a provider dying mid-call never takes the
 * launcher with it, and every failure is caught: a provider that throws, refuses the launcher (it isn't the default
 * home app), or answers something unusable reads as no reply, never a crash.
 *
 * All of it is binder, package-manager and drawing work: call it off the main thread.
 */
object PocketCardsProviders {
    private const val TAG = "PocketCards"

    /**
     * The apps that offer Pocket cards now: the exported providers with the contract's intent filter, visible to the
     * launcher through its `<queries>` (no package list, so apps that come later are found too). Each one's
     * authority is the contract's `<package>.pocketcards` when it declares several; empty when the lookup fails.
     */
    @WorkerThread
    fun discover(context: Context): List<PocketCardsProvider> {
        val pm = context.packageManager
        val found = try {
            pm.queryIntentContentProviders(Intent(PocketCardsContract.ACTION_POCKET_CARDS), 0)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Pocket card providers couldn't be looked for", e)
            return emptyList()
        }
        return found.mapNotNull { it.providerInfo?.takeIf { info -> info.exported }?.let { info -> providerOf(pm, info) } }.distinctBy { it.authority }
    }

    private fun providerOf(pm: PackageManager, info: ProviderInfo): PocketCardsProvider? {
        val authorities = info.authority?.split(';')?.filter { it.isNotBlank() }.orEmpty()
        val authority = authorities.firstOrNull { it == PocketCardsContract.authority(info.packageName) } ?: authorities.firstOrNull() ?: return null
        val label = info.applicationInfo?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: info.packageName
        return PocketCardsProvider(authority, info.packageName, label)
    }

    /**
     * Asks [provider] for its cards (`cards`, with the launcher's contract version) and reads the reply with `:core`'s
     * [parseCardsReply], drawing its icons on this thread. Null when the call failed, was refused, or answered nothing
     * usable. It can block for as long as the provider takes: the caller sets the time limit.
     */
    @WorkerThread
    fun cards(context: Context, provider: PocketCardsProvider): LauncherCardsReply? {
        val extras = Bundle().apply { putInt(PocketCardsContract.KEY_VERSION, PocketCardsContract.VERSION) }
        val reply = try {
            val client = context.contentResolver.acquireUnstableContentProviderClient(provider.authority) ?: return null
            client.use { it.call(PocketCardsContract.METHOD_CARDS, null, extras) }
        } catch (e: SecurityException) {
            Log.i(TAG, "${provider.packageName} refused the launcher (is it the default home app?)", e)
            return null
        } catch (e: Exception) {
            Log.w(TAG, "${provider.packageName}'s cards couldn't be read", e)
            return null
        }
        val parsed = try {
            parseCardsReply(reply?.let(::BundleValues), AndroidTypes(context, provider.packageName))
        } catch (e: RuntimeException) {
            Log.w(TAG, "${provider.packageName}'s cards couldn't be read", e)
            return null
        }
        if (parsed == null) Log.w(TAG, "${provider.packageName} gave no usable reply to cards")
        return parsed
    }

    /** The URI a provider notifies when its cards change: `content://<authority>/cards`. */
    fun cardsUri(authority: String): Uri = Uri.Builder()
        .scheme("content")
        .authority(authority)
        .appendPath(PocketCardsContract.PATH_CARDS)
        .build()

    /** A reply's Bundle as `:core` reads it: untyped values, whose types `:core` checks. */
    private class BundleValues(private val bundle: Bundle) : ReplyBundle {
        override fun value(key: String): Any? = try {
            // Untyped on purpose: :core checks every value's type, and the typed getters can't tell absent from wrong.
            @Suppress("DEPRECATION")
            bundle.get(key)
        } catch (e: RuntimeException) {
            // A value the launcher can't unparcel (a class it doesn't have): absent, like any value of the wrong type.
            Log.w(TAG, "A Pocket card value couldn't be read: $key", e)
            null
        }
    }

    /**
     * Android's types in a reply from the app [packageName], as the contract allows them: nested Bundles; icons that are
     * bitmaps or resources of that app (never content or file URIs, which the launcher would open as itself), drawn
     * here at most [PocketCardsContract.MAX_IMAGE_PX] on their long side; and PendingIntents that app created.
     */
    private class AndroidTypes(private val context: Context, private val packageName: String) : ReplyTypes<ImageBitmap, PendingIntent> {
        private val fallbackPx = (FALLBACK_ICON_DP * context.resources.displayMetrics.density).toInt()

        override fun bundle(value: Any): ReplyBundle? = (value as? Bundle)?.let(::BundleValues)

        override fun icon(value: Any): ImageBitmap? {
            val icon = value as? Icon ?: return null
            val allowed = when (icon.type) {
                Icon.TYPE_BITMAP, Icon.TYPE_ADAPTIVE_BITMAP, Icon.TYPE_DATA -> true
                Icon.TYPE_RESOURCE -> icon.resPackage == packageName
                else -> false
            }
            if (!allowed) return null
            return try {
                val drawable = icon.loadDrawable(context) ?: return null
                val (width, height) = imageSize(drawable.intrinsicWidth, drawable.intrinsicHeight, fallbackPx)
                drawable.toBitmap(width, height).asImageBitmap()
            } catch (e: RuntimeException) {
                Log.w(TAG, "A Pocket card icon from $packageName couldn't be drawn", e)
                null
            }
        }

        override fun intent(value: Any): PendingIntent? = (value as? PendingIntent)?.takeIf { it.creatorPackage == packageName }
    }

    /** The size an icon without one of its own (a colour, say) is drawn at. */
    private const val FALLBACK_ICON_DP = 48f
}
