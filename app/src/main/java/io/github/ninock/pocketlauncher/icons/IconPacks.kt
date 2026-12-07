package io.github.ninock.pocketlauncher.icons

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Log
import android.util.LruCache
import android.util.Xml
import androidx.annotation.AnyThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Immutable
import io.github.ninock.pocketlauncher.core.icons.AppFilterReader
import io.github.ninock.pocketlauncher.core.icons.DrawableListReader
import io.github.ninock.pocketlauncher.core.icons.IconPackIndex
import io.github.ninock.pocketlauncher.core.icons.IconPackStamp
import io.github.ninock.pocketlauncher.core.icons.isDrawableName
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.text.Collator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** An installed icon pack, as Settings › Icon pack and the icon picker list it. */
@Immutable
data class InstalledIconPack(val packageName: String, val label: String)

/** The icon pack apps are drawn from, at its installed version, and whether it styles the apps it has no icon for. */
@Immutable
data class ChosenIconPack(val stamp: IconPackStamp, val styleUnthemed: Boolean)

/**
 * The installed icon packs (L4) and what the icon cache reads from them: apps that answer one of the launchers' theme
 * intents ([ACTIONS], as ADW, Nova and the others found them), each read through its own resources:
 * - its appfilter (res/xml, else assets) streamed once per pack version into core's [IconPackIndex], off the main
 *   thread, and only the index kept, for the two packs used last (the chosen one, and the one the picker shows);
 * - the icons it offers to choose from: its `drawable.xml`, else the drawables its appfilter names, only those it has;
 * - its drawables, by name, at the density asked for.
 *
 * A pack's version ([IconPackStamp]) is read from the package manager and remembered until [forget] (the icon cache
 * calls it for every package change), so an updated pack is read again; which packs are installed is asked anew each
 * time. Thread-safe; every reading member does binder
 * calls or reads the pack's files: off the main thread.
 */
class IconPacks(context: Context) {
    private val app = context.applicationContext
    private val pm = app.packageManager

    private val stamps = ConcurrentHashMap<String, IconPackStamp>()
    private val resources = LruCache<String, Pair<IconPackStamp, Resources>>(RESOURCES_KEPT)
    private val indexes = LruCache<IconPackStamp, IconPackIndex>(INDEXES_KEPT)
    private val drawableLists = LruCache<IconPackStamp, List<String>>(INDEXES_KEPT)

    /** One pack is read at a time: two renders asking for the same new pack read its appfilter once. */
    private val readLock = Any()

    /** Every installed icon pack, by label in the language's order; never this launcher itself. Asked anew each time. */
    @WorkerThread
    fun installed(): List<InstalledIconPack> {
        val found = LinkedHashMap<String, InstalledIconPack>()
        for (action in ACTIONS) {
            val answers = try {
                queryActivities(Intent(action))
            } catch (e: RuntimeException) {
                Log.w(TAG, "Couldn't look for icon packs ($action)", e)
                emptyList()
            }
            for (answer in answers) {
                val packageName = answer.activityInfo?.packageName ?: continue
                if (packageName == app.packageName || packageName in found) continue
                found[packageName] = InstalledIconPack(packageName, answer.activityInfo.applicationInfo.loadLabel(pm).toString())
            }
        }
        val order = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
        return found.values.sortedWith { a, b -> order.compare(a.label, b.label) }
    }

    /** [packageName]'s installed version, remembered; null when it isn't installed. */
    @WorkerThread
    fun stampOf(packageName: String): IconPackStamp? = stamps[packageName] ?: readStamp(packageName)

    /** [packageName]'s installed version, read from the package manager now; null when it isn't installed. */
    @WorkerThread
    fun readStamp(packageName: String): IconPackStamp? = try {
        val info = packageInfo(packageName)
        IconPackStamp(packageName, info.longVersionCode, info.lastUpdateTime).also { stamps[packageName] = it }
    } catch (_: PackageManager.NameNotFoundException) {
        stamps.remove(packageName)
        null
    } catch (e: RuntimeException) {
        Log.w(TAG, "Couldn't read the version of $packageName", e)
        null
    }

    /**
     * The pack's appfilter as core's index; [IconPackIndex.EMPTY] when it has none or it can't be read. Read once per
     * pack version (a file that breaks off halfway keeps the entries before the break).
     */
    @WorkerThread
    fun index(pack: IconPackStamp): IconPackIndex {
        indexes.get(pack)?.let { return it }
        return synchronized(readLock) {
            indexes.get(pack) ?: readIndex(pack).also { indexes.put(pack, it) }
        }
    }

    /**
     * The icons the pack offers to choose from, in its order: its `drawable.xml`, else every drawable its appfilter
     * names; only those it really has.
     */
    @WorkerThread
    fun drawables(pack: IconPackStamp): List<String> {
        drawableLists.get(pack)?.let { return it }
        val res = resourcesOf(pack) ?: return emptyList()
        val listed = synchronized(readLock) {
            val reader = DrawableListReader()
            if (stream(res, pack.packageName, DRAWABLE_LIST, reader::element)) reader.build() else emptyList()
        }
        val names = listed.ifEmpty { index(pack).drawables }
        return names.filter { drawableId(res, pack.packageName, it) != 0 }.also { drawableLists.put(pack, it) }
    }

    /** The pack's drawable [name] at [densityDpi]; null when it has none by that name or it can't be loaded. */
    @WorkerThread
    fun drawable(pack: IconPackStamp, name: String, densityDpi: Int): Drawable? {
        if (!isDrawableName(name)) return null
        val res = resourcesOf(pack) ?: return null
        val id = drawableId(res, pack.packageName, name).takeIf { it != 0 } ?: return null
        return try {
            res.getDrawableForDensity(id, densityDpi, null)
        } catch (_: Resources.NotFoundException) {
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't load $name from ${pack.packageName}", e)
            null
        }
    }

    /**
     * The icon pack chosen in settings, at its installed version: read again whenever the setting changes or
     * [packageChanges] names the pack (updated, removed, installed again); null for System icons, or while the chosen
     * pack isn't installed.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun chosen(settings: SettingsStore, packageChanges: Flow<String>): Flow<ChosenIconPack?> =
        combine(settings.flow(Prefs.IconPack), settings.flow(Prefs.IconPackStyleUnthemed), ::Pair)
            .flatMapLatest { (pack, styleUnthemed) ->
                if (pack.isEmpty()) {
                    flowOf(null)
                } else {
                    packageChanges.filter { it == pack }
                        .onStart { emit(pack) }
                        .map { withContext(Dispatchers.IO) { readStamp(pack) }?.let { ChosenIconPack(it, styleUnthemed) } }
                }
            }
            .distinctUntilChanged()

    /**
     * Whether the pack [packageName], at its installed version, can style the apps it has no icon for (it has a plate,
     * a mask, an overlay or a scale); false when it isn't installed. For Settings' "Style unthemed icons" row.
     */
    @WorkerThread
    fun stylesUnthemed(packageName: String): Boolean =
        packageName.isNotEmpty() && readStamp(packageName)?.let { index(it).stylesUnthemed } == true

    /** Forgets what was read of [packageName]: it was installed, updated or removed. */
    @AnyThread
    fun forget(packageName: String) {
        stamps.remove(packageName)
        resources.remove(packageName)
        indexes.snapshot().keys.filter { it.packageName == packageName }.forEach { indexes.remove(it) }
        drawableLists.snapshot().keys.filter { it.packageName == packageName }.forEach { drawableLists.remove(it) }
    }

    private fun readIndex(pack: IconPackStamp): IconPackIndex {
        val res = resourcesOf(pack) ?: return IconPackIndex.EMPTY
        val reader = AppFilterReader()
        return if (stream(res, pack.packageName, APPFILTER, reader::element)) reader.build() else IconPackIndex.EMPTY
    }

    /** The pack's resources at [pack]'s version; null when it isn't installed. */
    private fun resourcesOf(pack: IconPackStamp): Resources? {
        resources.get(pack.packageName)?.takeIf { it.first == pack }?.let { return it.second }
        return try {
            pm.getResourcesForApplication(pack.packageName).also { resources.put(pack.packageName, pack to it) }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    /**
     * Streams the pack's XML file [name] (`res/xml/[name].xml`, else `assets/[name].xml`), element by element, into
     * [element]. False when the pack has neither; a file that breaks off is read up to the break.
     */
    private fun stream(res: Resources, packageName: String, name: String, element: (String, (String) -> String?) -> Unit): Boolean {
        val id = identifier(res, name, "xml", packageName)
        return try {
            if (id != 0) {
                res.getXml(id).use { parse(it, element) }
            } else {
                res.assets.open("$name.xml").use { input ->
                    val parser = Xml.newPullParser()
                    parser.setInput(input, null)
                    parse(parser, element)
                }
            }
            true
        } catch (_: IOException) {
            // No such file in the assets either: the pack has none.
            false
        } catch (e: XmlPullParserException) {
            Log.w(TAG, "$packageName's $name.xml breaks off; keeping what was read", e)
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't read $packageName's $name.xml", e)
            false
        }
    }

    private fun parse(parser: XmlPullParser, element: (String, (String) -> String?) -> Unit) {
        val attribute: (String) -> String? = { parser.getAttributeValue(null, it) }
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) element(parser.name, attribute)
            event = parser.next()
        }
    }

    /** A drawable of the pack by name: packs keep their icons in drawable, a few in mipmap. */
    private fun drawableId(res: Resources, packageName: String, name: String): Int =
        identifier(res, name, "drawable", packageName).takeIf { it != 0 } ?: identifier(res, name, "mipmap", packageName)

    // Another app's resources by name is the icon pack convention itself: the appfilter names its drawables.
    @SuppressLint("DiscouragedApi")
    private fun identifier(res: Resources, name: String, type: String, packageName: String): Int = try {
        res.getIdentifier(name, type, packageName)
    } catch (_: RuntimeException) {
        0
    }

    private fun queryActivities(intent: Intent) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
    } else {
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(intent, 0)
    }

    private fun packageInfo(packageName: String): PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(packageName, 0)
    }

    companion object {
        /** The launchers' theme intents icon packs answer (manifest `<queries>` names each). */
        val ACTIONS = listOf(
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.teslacoilsw.launcher.THEME",
            "com.gau.go.launcherex.theme",
            "com.fede.launcher.THEME_ICONPACK",
            "com.anddoes.launcher.THEME",
        )

        private const val TAG = "IconPacks"
        private const val APPFILTER = "appfilter"
        private const val DRAWABLE_LIST = "drawable"

        /** Packs whose index (and list of icons) is kept: the chosen one and the one the picker shows. */
        private const val INDEXES_KEPT = 2

        /** Packs whose resources are kept open: those two, a custom icon's, and one more. */
        private const val RESOURCES_KEPT = 4
    }
}
