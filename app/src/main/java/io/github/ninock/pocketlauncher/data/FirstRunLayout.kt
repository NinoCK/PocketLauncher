package io.github.ninock.pocketlauncher.data

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.util.Log
import androidx.annotation.WorkerThread
import androidx.core.net.toUri
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.defaultLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * The first-run layout (spec §5.1): dock = phone, messages, browser, camera; page 1 = a few common apps. Each slot
 * is resolved by role or intent to an app the catalog lists; a slot that resolves to nothing is skipped.
 */
class FirstRunLayout(
    context: Context,
    private val catalog: AppCatalog,
    private val repository: LayoutRepository,
) {
    private val appContext = context.applicationContext
    private val pm: PackageManager = appContext.packageManager

    /** Builds the first-run layout for [geometry]. Resolution makes package-manager calls, so it runs on IO. */
    suspend fun build(geometry: HomeGeometry): Layout {
        val apps = catalog.state.first { it.loaded }.apps
        val (dock, page) = withContext(Dispatchers.IO) { dockApps(apps) to pageApps(apps) }
        return defaultLayout(dock, page, geometry) { UUID.randomUUID().toString() }
    }

    /**
     * When the stored layout is empty (a new install, or a lost database with no snapshot), builds and stores the
     * first-run layout. A check-and-set inside the single writer, so it can only happen once.
     */
    suspend fun seedIfEmpty() {
        // A lost database with snapshots around is restored by the repository, so it never reads empty here.
        if (!repository.awaitLoaded().isEmpty() || !repository.writable) return
        val geometry = repository.geometry.filterNotNull().first()
        val built = try {
            build(geometry)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Default apps could not be resolved; starting with an empty page", e)
            defaultLayout(emptyList(), emptyList(), geometry) { UUID.randomUUID().toString() }
        }
        repository.editOnGrid { current, _ -> if (current.isEmpty()) built else current }
    }

    /** Each slot tries its candidates in order and takes the first that maps to a launchable app. */
    @WorkerThread
    private fun dockApps(apps: List<AppEntry>): List<AppKey> = listOfNotNull(
        firstApp(apps, { preferredPackage(Intent(Intent.ACTION_DIAL), defaultOnly = true) }),
        firstApp(
            apps,
            { defaultSmsPackage() },
            { preferredPackage(category(Intent.CATEGORY_APP_MESSAGING), defaultOnly = false) },
        ),
        firstApp(
            apps,
            { preferredPackage(Intent(Intent.ACTION_VIEW, "https://".toUri()), defaultOnly = true) },
            { preferredPackage(category(Intent.CATEGORY_APP_BROWSER), defaultOnly = false) },
        ),
        firstApp(
            apps,
            { preferredPackage(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), defaultOnly = true) },
            { preferredPackage(Intent(MediaStore.ACTION_IMAGE_CAPTURE), defaultOnly = true) },
        ),
    )

    @WorkerThread
    private fun pageApps(apps: List<AppEntry>): List<AppKey> = listOfNotNull(
        firstApp(apps, { preferredPackage(category(Intent.CATEGORY_APP_EMAIL), defaultOnly = false) }),
        firstApp(apps, { preferredPackage(category(Intent.CATEGORY_APP_MAPS), defaultOnly = false) }),
        firstApp(apps, { preferredPackage(category(Intent.CATEGORY_APP_GALLERY), defaultOnly = false) }),
        firstApp(apps, { preferredPackage(category(Intent.CATEGORY_APP_MUSIC), defaultOnly = false) }),
        firstApp(apps, { preferredPackage(category(Intent.CATEGORY_APP_CALENDAR), defaultOnly = false) }),
        firstApp(apps, { PLAY_STORE }),
        firstApp(apps, { preferredPackage(Intent(Settings.ACTION_SETTINGS), defaultOnly = true) }),
    )

    /**
     * The first candidate package that the catalog lists as a launchable app. A candidate that resolves to a package
     * without a launcher activity (a default SMS app that is only a service, say) falls through to the next.
     */
    private fun firstApp(apps: List<AppEntry>, vararg candidates: () -> String?): AppKey? =
        candidates.firstNotNullOfOrNull { candidate -> appFor(apps, candidate()) }

    private fun category(category: String) = Intent(Intent.ACTION_MAIN).addCategory(category)

    private fun defaultSmsPackage(): String? = try {
        Telephony.Sms.getDefaultSmsPackage(appContext)
    } catch (_: Exception) {
        null
    }

    /**
     * The package to use for [intent]: the user's default when it is among the handlers, else the only handler, else
     * the first preinstalled one, else the first. Null when nothing handles it.
     */
    @Suppress("DEPRECATION", "QueryPermissionsNeeded")
    private fun preferredPackage(intent: Intent, defaultOnly: Boolean): String? {
        val flags = if (defaultOnly) PackageManager.MATCH_DEFAULT_ONLY else 0
        val handlers: List<ActivityInfo> = pm.queryIntentActivities(intent, flags).mapNotNull { it.activityInfo }
        if (handlers.isEmpty()) return null
        val packages = handlers.map { it.packageName }.distinct()
        val default = pm.resolveActivity(intent, flags)?.activityInfo?.packageName
        if (default != null && default in packages) return default
        if (packages.size == 1) return packages.single()
        return handlers.firstOrNull { it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }?.packageName ?: packages.first()
    }

    /** The personal-profile launcher activity of [packageName], if the catalog lists one. */
    private fun appFor(apps: List<AppEntry>, packageName: String?): AppKey? {
        packageName ?: return null
        return apps.firstOrNull { it.key.packageName == packageName && it.profile == ProfileKind.PERSONAL }?.key
    }

    private companion object {
        const val TAG = "FirstRunLayout"
        const val PLAY_STORE = "com.android.vending"
    }
}

/** True for a layout with no pages and no items: a new install or a lost database. */
fun Layout.isEmpty(): Boolean = pages.isEmpty() && items.isEmpty()
