package io.github.ninock.pocketlauncher.news

import android.content.ContentProviderClient
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.RemoteException
import android.util.Log
import androidx.annotation.WorkerThread
import io.github.ninock.pocketlauncher.core.news.FeedContract
import io.github.ninock.pocketlauncher.core.panel.FeedInfo
import io.github.ninock.pocketlauncher.core.panel.FeedStatus
import io.github.ninock.pocketlauncher.core.panel.feedStatus

/** What the launcher found of PocketNews: its [status], the build's [packageName], and `info`'s refresh state. */
data class FeedCheck(
    val status: FeedStatus,
    val packageName: String? = null,
    val lastRefreshedAt: Long = 0L,
    val refreshing: Boolean = false,
)

/**
 * The PocketNews seam (spec §6.9; `docs/contracts/pocketnews-feed.md`): finding PocketNews's feed provider and talking
 * to it. Every call goes through an *unstable* `ContentProviderClient`, so PocketNews dying mid-call never takes the
 * launcher with it (a stable reference would), and every failure is caught: a provider that throws reads as missing,
 * one that refuses the launcher (`SecurityException`) as the permission missing, never a crash.
 *
 * All of it is binder and package-manager work: call it off the main thread.
 */
object PocketNews {
    private const val TAG = "PocketNews"

    /**
     * The PocketNews build whose feed provider resolves now, release first, then debug (both are in the manifest's
     * `<queries>`); null when neither is installed (or is older than 1.3.0).
     */
    @WorkerThread
    fun findPackage(context: Context): String? = FeedContract.PACKAGES.firstOrNull { pkg ->
        try {
            context.packageManager.resolveContentProvider(FeedContract.authority(pkg), 0) != null
        } catch (_: RuntimeException) {
            false
        }
    }

    /** Whether the launcher holds the `READ_FEED` permission of the PocketNews build [packageName]. */
    fun permissionGranted(context: Context, packageName: String): Boolean =
        context.checkSelfPermission(FeedContract.permission(packageName)) == PackageManager.PERMISSION_GRANTED

    /**
     * Presence alone, as checked on every resume: no provider is called, so PocketNews isn't started for it. Ready
     * here means "found, and permitted"; the version is checked when the News tab connects ([check]).
     */
    @WorkerThread
    fun presence(context: Context): FeedCheck {
        val pkg = findPackage(context) ?: return FeedCheck(FeedStatus.MISSING)
        if (!permissionGranted(context, pkg)) return FeedCheck(FeedStatus.NO_PERMISSION, pkg)
        return FeedCheck(FeedStatus.READY, pkg)
    }

    /** The full check: presence, the permission, then `info` (its contract version and refresh state). */
    @WorkerThread
    fun check(context: Context): FeedCheck {
        val pkg = findPackage(context) ?: return FeedCheck(FeedStatus.MISSING)
        if (!permissionGranted(context, pkg)) return FeedCheck(FeedStatus.NO_PERMISSION, pkg)
        return info(context, pkg)
    }

    /** `info` from the PocketNews build [packageName], as a [FeedCheck]. */
    @WorkerThread
    fun info(context: Context, packageName: String): FeedCheck {
        val bundle = try {
            withClient(context, packageName) { it.call(FeedContract.METHOD_INFO, null, null) }
        } catch (e: SecurityException) {
            Log.i(TAG, "PocketNews refused the launcher", e)
            return FeedCheck(feedStatus(providerFound = true, permissionGranted = true, info = FeedInfo.Refused), packageName)
        } catch (e: Exception) {
            Log.w(TAG, "PocketNews's info failed", e)
            return FeedCheck(feedStatus(providerFound = true, permissionGranted = true, info = FeedInfo.Failed), packageName)
        }
        // No bundle (a provider without `info`), or no version in it: version 0, too old.
        val version = bundle?.getInt(FeedContract.KEY_CONTRACT_VERSION, 0) ?: 0
        return FeedCheck(
            feedStatus(providerFound = true, permissionGranted = true, info = FeedInfo.Answered(version)),
            packageName,
            lastRefreshedAt = bundle?.getLong(FeedContract.KEY_LAST_REFRESHED_AT, 0L) ?: 0L,
            refreshing = bundle?.getBoolean(FeedContract.KEY_REFRESHING, false) ?: false,
        )
    }

    /**
     * Asks PocketNews to refresh if its headlines are stale; it returns at once. The refresh state afterwards, or null
     * when the call failed.
     */
    @WorkerThread
    fun refresh(context: Context, packageName: String): FeedCheck? = try {
        val bundle = withClient(context, packageName) { it.call(FeedContract.METHOD_REFRESH, null, null) }
        FeedCheck(
            FeedStatus.READY,
            packageName,
            lastRefreshedAt = bundle?.getLong(FeedContract.KEY_LAST_REFRESHED_AT, 0L) ?: 0L,
            refreshing = bundle?.getBoolean(FeedContract.KEY_REFRESHING, false) ?: false,
        )
    } catch (e: Exception) {
        Log.w(TAG, "PocketNews's refresh failed", e)
        null
    }

    /** Saves the headline [articleId] for later in PocketNews; true when it is saved now. */
    @WorkerThread
    fun save(context: Context, packageName: String, articleId: String): Boolean = try {
        withClient(context, packageName) { it.call(FeedContract.METHOD_SAVE, articleId, null) }?.getBoolean(FeedContract.KEY_SAVED, false) == true
    } catch (e: Exception) {
        Log.w(TAG, "PocketNews couldn't save $articleId", e)
        false
    }

    /** The feed's content URI of [path] for the PocketNews build [packageName]. */
    fun uri(packageName: String, path: String? = null): Uri = Uri.Builder()
        .scheme("content")
        .authority(FeedContract.authority(packageName))
        .apply { if (path != null) appendPath(path) }
        .build()

    /** The headlines of [topic] (All when null), at most [FeedContract.HEADLINES_LIMIT]. */
    fun headlinesUri(packageName: String, topic: String?): Uri = uri(packageName, FeedContract.PATH_HEADLINES).buildUpon()
        .apply { if (topic != null) appendQueryParameter(FeedContract.PARAM_TOPIC, topic) }
        .appendQueryParameter(FeedContract.PARAM_LIMIT, FeedContract.HEADLINES_LIMIT.toString())
        .build()

    /** The thumbnail of headline [articleId]. */
    fun thumbnailUri(packageName: String, articleId: String): Uri =
        uri(packageName, FeedContract.PATH_THUMBNAILS).buildUpon().appendPath(articleId).build()

    /**
     * The explicit intent that opens headline [articleId] in the reader of the PocketNews build [packageName]; [link]
     * is the headline's own link, which PocketNews opens instead when the story has left its cache.
     */
    fun articleIntent(packageName: String, articleId: String, link: String): Intent = Intent(FeedContract.ACTION_OPEN_ARTICLE)
        .setPackage(packageName)
        .putExtra(FeedContract.EXTRA_ARTICLE_ID, articleId)
        .putExtra(FeedContract.EXTRA_LINK, link)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Runs [block] with an unstable client of the feed provider of [packageName], released afterwards. Throws when
     * the provider can't be reached (it went away).
     */
    @WorkerThread
    fun <T> withClient(context: Context, packageName: String, block: (ContentProviderClient) -> T): T {
        val client = context.contentResolver.acquireUnstableContentProviderClient(FeedContract.authority(packageName))
            ?: throw RemoteException("PocketNews's feed provider is gone")
        return client.use(block)
    }
}
