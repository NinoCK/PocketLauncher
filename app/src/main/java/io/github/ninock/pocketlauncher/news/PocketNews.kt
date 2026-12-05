package io.github.ninock.pocketlauncher.news

import android.content.ContentProviderClient
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.RemoteException
import android.util.Log
import androidx.annotation.WorkerThread
import io.github.ninock.pocketlauncher.core.news.FeedContract
import io.github.ninock.pocketlauncher.core.news.headlinesQuery
import io.github.ninock.pocketlauncher.core.news.topicsQuery
import io.github.ninock.pocketlauncher.core.panel.FeedInfo
import io.github.ninock.pocketlauncher.core.panel.FeedStatus
import io.github.ninock.pocketlauncher.core.panel.feedStatus

/**
 * What the launcher found of PocketNews: its [status], the build's [packageName], `info`'s refresh state, and whether
 * the status is what the provider's `info` answered ([fromInfo]) rather than what presence alone could tell; from
 * `info` also its [contractVersion] (0 when not asked) and [uiLocale], the language of its labels (version 2).
 */
data class FeedCheck(
    val status: FeedStatus,
    val packageName: String? = null,
    val lastRefreshedAt: Long = 0L,
    val refreshing: Boolean = false,
    val fromInfo: Boolean = false,
    val contractVersion: Int = 0,
    val uiLocale: String? = null,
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
     * `<queries>`); null when neither has one (not installed, or older than 1.3.0: see [installedPackage]).
     */
    @WorkerThread
    fun findPackage(context: Context): String? = FeedContract.PACKAGES.firstOrNull { pkg ->
        try {
            context.packageManager.resolveContentProvider(FeedContract.authority(pkg), 0) != null
        } catch (_: RuntimeException) {
            false
        }
    }

    /**
     * A PocketNews build that is installed at all, release first, then debug, whether or not it has the feed provider
     * (`getPackageInfo`, visible through the manifest's `<queries>`; no provider is called). Without a provider, an
     * installed PocketNews is one too old to share its feed: "Update PocketNews", not "Install".
     */
    @WorkerThread
    fun installedPackage(context: Context): String? = FeedContract.PACKAGES.firstOrNull { pkg ->
        try {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    /** No feed provider resolves: an installed PocketNews is too old for it, else none is installed. */
    @WorkerThread
    private fun withoutProvider(context: Context): FeedCheck {
        val installed = installedPackage(context)
        return FeedCheck(feedStatus(providerFound = false, permissionGranted = false, info = null, packageInstalled = installed != null), installed)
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
        val pkg = findPackage(context) ?: return withoutProvider(context)
        if (!permissionGranted(context, pkg)) return FeedCheck(FeedStatus.NO_PERMISSION, pkg)
        return FeedCheck(FeedStatus.READY, pkg)
    }

    /** The full check: presence, the permission, then `info` (its contract version and refresh state). */
    @WorkerThread
    fun check(context: Context): FeedCheck {
        val pkg = findPackage(context) ?: return withoutProvider(context)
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
            fromInfo = true,
            contractVersion = version,
            uiLocale = bundle?.getString(FeedContract.KEY_UI_LOCALE)?.takeIf { it.isNotBlank() },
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

    /** Switches the topic [id] on or off; true when it is now as asked. */
    @WorkerThread
    fun setTopic(context: Context, packageName: String, id: String, enabled: Boolean): Boolean =
        change(context, packageName, FeedContract.METHOD_SET_TOPIC, id, enabled)

    /** Puts the topics in the order [ids]; true when they are. */
    @WorkerThread
    fun setTopicOrder(context: Context, packageName: String, ids: List<String>): Boolean =
        change(context, packageName, FeedContract.METHOD_SET_TOPIC_ORDER, ids.joinToString(","), null)

    /** Whether the panel shows PocketNews's own topics, or has its own; true when it is now as asked. */
    @WorkerThread
    fun setTopicsSynced(context: Context, packageName: String, synced: Boolean): Boolean =
        change(context, packageName, FeedContract.METHOD_SET_TOPICS_SYNCED, null, synced)

    private fun change(context: Context, packageName: String, method: String, arg: String?, enabled: Boolean?): Boolean = try {
        val extras = enabled?.let { on -> Bundle().apply { putBoolean(FeedContract.KEY_ENABLED, on) } }
        withClient(context, packageName) { it.call(method, arg, extras) }?.getBoolean(FeedContract.KEY_CHANGED) == true
    } catch (e: Exception) {
        Log.w(TAG, "PocketNews's $method failed", e)
        false
    }

    /** The feed's content URI of [path] for the PocketNews build [packageName]. */
    fun uri(packageName: String, path: String? = null): Uri = Uri.Builder()
        .scheme("content")
        .authority(FeedContract.authority(packageName))
        .apply { if (path != null) appendPath(path) }
        .build()

    /** PocketNews's topics in [contract] (version 2: its whole tab row, All included). */
    fun topicsUri(packageName: String, contract: Int): Uri = withQuery(uri(packageName, FeedContract.PATH_TOPICS), topicsQuery(contract))

    /**
     * The headlines of the tab [topic] in [contract] (version 1: All when null; version 2: as PocketNews's tab shows
     * them), at most [FeedContract.HEADLINES_LIMIT].
     */
    fun headlinesUri(packageName: String, topic: String?, contract: Int): Uri =
        withQuery(uri(packageName, FeedContract.PATH_HEADLINES), headlinesQuery(topic, contract))

    private fun withQuery(base: Uri, query: List<Pair<String, String>>): Uri =
        base.buildUpon().apply { query.forEach { (name, value) -> appendQueryParameter(name, value) } }.build()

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
