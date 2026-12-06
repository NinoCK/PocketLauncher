package io.github.ninock.pocketlauncher.core.icons

import java.util.Locale
import java.util.zip.CRC32

/*
 * Icon packs (L4), as the ADW / Nova convention most packs follow describes them. A pack is an app that declares one of
 * the launchers' theme intents and ships an `appfilter.xml` (in res/xml, else in its assets) mapping activities to
 * drawables of its own:
 *
 *   <item component="ComponentInfo{com.android.chrome/com.google.android.apps.chrome.Main}" drawable="chrome" />
 *
 * and, for the apps it has no icon for, optional parts to style them with: `iconback` (a plate behind the icon),
 * `iconmask` (what is cut away from it), `iconupon` (an overlay on top) and `scale` (how large the app's own icon sits
 * on the plate). An optional `drawable.xml` lists the icons it offers to choose from. Everything here is pure: the app
 * streams the pack's XML into [AppFilterReader] and [DrawableListReader] and asks the resulting [IconPackIndex].
 */

/** An activity as a pack's appfilter names it: its [packageName] and its full [className]. */
data class PackComponent(val packageName: String, val className: String) {
    /** `package/class`, the key the pack's index is looked up by. */
    fun flatten(): String = "$packageName/$className"
}

/**
 * The activity a pack's `component` attribute names, `ComponentInfo{package/class}`, tolerating what packs get wrong in
 * practice: spaces around it or around its parts, a missing closing brace, a missing `ComponentInfo{` (or one in
 * another case), and a class given relative to its package (`.Main`). Null for anything else, such as Nova's special
 * entries (`:BROWSER`) or a component without a class.
 */
fun parseComponent(value: String?): PackComponent? {
    var text = value?.trim() ?: return null
    if (text.startsWith(COMPONENT_PREFIX, ignoreCase = true)) text = text.substring(COMPONENT_PREFIX.length)
    text = text.removeSuffix("}").trim()
    val slash = text.indexOf('/')
    if (slash <= 0) return null
    val packageName = text.substring(0, slash).trim()
    val given = text.substring(slash + 1).trim()
    val className = if (given.startsWith('.')) packageName + given else given
    if (!PACKAGE_NAME.matches(packageName) || !CLASS_NAME.matches(className)) return null
    return PackComponent(packageName, className)
}

/** Whether [name] can be a package's name: dot-separated parts of letters, digits and underscores. */
fun isPackageName(name: String?): Boolean = name != null && name.length <= MAX_NAME && PACKAGE_NAME.matches(name)

/**
 * Whether [name] can be a drawable's name in a pack (what `Resources.getIdentifier` is asked for): letters, digits,
 * underscores and dots, not too long. Anything else is never looked up.
 */
fun isDrawableName(name: String?): Boolean = name != null && name.length <= MAX_NAME && DRAWABLE_NAME.matches(name)

/**
 * The parts a pack styles an app it has no icon for with (`iconback`, `iconmask`, `iconupon`, `scale`): each a
 * drawable of the pack, or null when it has none of that kind. The app's own icon is drawn [scale] times its size,
 * centred; [mask]'s opaque pixels cut it away; [back] goes behind it and [upon] over everything.
 */
data class PackStyle(val back: String?, val mask: String?, val upon: String?, val scale: Float)

/**
 * A pack's appfilter, read once per pack version (spec §6.5's icon cache asks it for every app it draws):
 * - [drawableFor] is the pack's icon for an activity: the entry for exactly that activity; else, when every activity
 *   the pack draws of that package is drawn with the same drawable, that one, so an app whose launcher activity was
 *   renamed keeps its icon (an app with several activities drawn differently is never guessed at);
 * - [styleFor] is how the pack styles the apps it has no icon for, when it can ([stylesUnthemed]);
 * - [drawables] is every drawable the appfilter names, in its order, each once: what the icon picker offers when the
 *   pack has no `drawable.xml`.
 *
 * Only the index is kept, its drawable names shared between the entries that name them.
 */
class IconPackIndex internal constructor(
    private val components: Map<String, String>,
    private val packages: Map<String, String>,
    val drawables: List<String>,
    private val backs: List<String>,
    private val masks: List<String>,
    private val upons: List<String>,
    private val scale: Float,
) {
    /** How many activities the pack has an entry for. */
    val size: Int get() = components.size

    /** The pack's drawable for the activity [packageName]/[className]; null when it has none for it. */
    fun drawableFor(packageName: String, className: String): String? =
        components["$packageName/$className"] ?: packages[packageName]

    /** Whether the pack can style the apps it has no icon for: it has a plate, a mask, an overlay or a scale. */
    val stylesUnthemed: Boolean
        get() = backs.isNotEmpty() || masks.isNotEmpty() || upons.isNotEmpty() || scale != 1f

    /**
     * How the pack styles the activity [packageName]/[className] it has no icon for; null when it can't
     * ([stylesUnthemed]). A pack with several plates (`img1`, `img2`…) gives each app one of them, chosen by the
     * activity, so an app keeps the same plate on every render; masks and overlays are chosen the same way.
     */
    fun styleFor(packageName: String, className: String): PackStyle? {
        if (!stylesUnthemed) return null
        // A checksum, the same on every run and every device, and spread well over names that differ in one letter.
        val pick = CRC32().apply { update("$packageName/$className".toByteArray(Charsets.UTF_8)) }.value
        return PackStyle(backs.pick(pick), masks.pick(pick), upons.pick(pick), scale)
    }

    /**
     * The pack's icons for an app, for the picker to show first: the one for its activity [className] (when given),
     * then the others the pack has for [packageName], by name.
     */
    fun suggestionsFor(packageName: String, className: String?): List<String> {
        val exact = className?.let { components["$packageName/$it"] }
        val prefix = "$packageName/"
        val others = components.entries.asSequence().filter { it.key.startsWith(prefix) }.map { it.value }.toSortedSet()
        return listOfNotNull(exact) + (others - setOfNotNull(exact))
    }

    private fun List<String>.pick(at: Long): String? = if (isEmpty()) null else this[(at % size).toInt()]

    companion object {
        /** A pack whose appfilter couldn't be read, or names nothing: it draws no app and styles none. */
        val EMPTY = IconPackIndex(emptyMap(), emptyMap(), emptyList(), emptyList(), emptyList(), emptyList(), 1f)
    }
}

/**
 * Builds an [IconPackIndex] from a pack's appfilter, one element at a time as a streaming parser meets them: the file
 * can hold tens of thousands of entries, and nothing but the index is kept. [element] takes each element's name and a
 * way to read its attributes; elements it doesn't know (`calendar`, `dynamic-clock`…) are skipped.
 *
 * The first entry for an activity wins (packs list their main icon first and add alternatives later); entries whose
 * component or drawable can't be read are skipped, and past [MAX_ENTRIES] entries the rest is ignored, so a broken or
 * hostile pack can't make the index grow without bound.
 */
class AppFilterReader {
    private val components = HashMap<String, String>()
    private val packages = HashMap<String, String>()
    private val ambiguous = HashSet<String>()
    private val drawables = LinkedHashMap<String, String>()
    private val backs = ArrayList<String>()
    private val masks = ArrayList<String>()
    private val upons = ArrayList<String>()
    private var scale: Float? = null
    private var entries = 0

    fun element(name: String, attribute: (String) -> String?) {
        when (name) {
            "item" -> item(parseComponent(attribute("component")), attribute("drawable")?.trim())
            "iconback" -> images(attribute, backs)
            "iconmask" -> images(attribute, masks)
            "iconupon" -> images(attribute, upons)
            "scale" -> if (scale == null) {
                scale = attribute("factor")?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }?.coerceIn(MIN_SCALE, MAX_SCALE)
            }
        }
    }

    fun build(): IconPackIndex = IconPackIndex(
        components = components,
        packages = packages.filterKeys { it !in ambiguous },
        drawables = drawables.keys.toList(),
        backs = backs.toList(),
        masks = masks.toList(),
        upons = upons.toList(),
        scale = scale ?: 1f,
    )

    private fun item(component: PackComponent?, drawable: String?) {
        if (component == null || !isDrawableName(drawable) || entries >= MAX_ENTRIES) return
        entries++
        // One string per drawable name, however many activities name it.
        val shared = drawables.getOrPut(drawable!!) { drawable }
        // An alternative for an activity already drawn is offered in the picker, never used for the app.
        if (components.putIfAbsent(component.flatten(), shared) != null) return
        val known = packages.putIfAbsent(component.packageName, shared)
        if (known != null && known != shared) ambiguous += component.packageName
    }

    private fun images(attribute: (String) -> String?, into: MutableList<String>) {
        // img1, img2…: a pack may skip a number, so every one is tried.
        for (i in 1..MAX_IMAGES) attribute("img$i")?.trim()?.takeIf(::isDrawableName)?.let(into::add)
    }

    companion object {
        /** The most appfilter entries read from one pack; the largest real packs have about 30 000. */
        const val MAX_ENTRIES = 100_000

        /** The most plates, masks or overlays of one kind read from a pack. */
        const val MAX_IMAGES = 32

        /** The range a pack's `scale` is held to: never so small the icon vanishes, never larger than the plate. */
        const val MIN_SCALE = 0.2f
        const val MAX_SCALE = 1f
    }
}

/**
 * Reads a pack's `drawable.xml` (`<item drawable="…"/>` entries, under `<category title="…"/>` headers): the icons it
 * offers to choose from, in its order, each once. Streamed like [AppFilterReader], and bounded by
 * [AppFilterReader.MAX_ENTRIES] the same way.
 */
class DrawableListReader {
    private val names = LinkedHashSet<String>()

    fun element(name: String, attribute: (String) -> String?) {
        if (name != "item" || names.size >= AppFilterReader.MAX_ENTRIES) return
        attribute("drawable")?.trim()?.takeIf(::isDrawableName)?.let(names::add)
    }

    fun build(): List<String> = names.toList()
}

/**
 * An installed icon pack as the icon cache keys it: its package and the version its icons come from (its version code
 * and the time it was last updated, which changes on every reinstall too). A new version is a new stamp, so the pack's
 * icons are drawn again.
 */
data class IconPackStamp(val packageName: String, val versionCode: Long, val lastUpdateTime: Long) {
    /** A short, file-safe token for this exact version, for the disk cache's folder names ([IconStyle.signature]). */
    val token: String
        get() {
            val crc = CRC32().apply { update("$packageName/$versionCode/$lastUpdateTime".toByteArray(Charsets.UTF_8)) }
            return "%08x".format(crc.value)
        }
}

/**
 * What a custom icon (the drawable [drawable] of the pack [pack]) is rendered from, for the disk cache's check: the
 * pack's version and the drawable, in place of the app's APK, so a new version of the pack, or another drawable, draws
 * it again.
 */
fun customIconStamp(pack: IconPackStamp, drawable: String): IconStamp =
    IconStamp("pack:${pack.packageName}@${pack.versionCode}/$drawable", pack.lastUpdateTime)

/** A drawable's name as words, for search and for screen readers: `google_chrome_2` is "google chrome 2". */
fun drawableLabel(name: String): String = name.split('_', '.').filter { it.isNotEmpty() }.joinToString(" ")

/**
 * The icons of a pack the picker shows for [query], from [all] (the pack's icons, in its order):
 * - with a blank query, [suggested] first (the pack's icons for the app being edited), then the rest in order;
 * - otherwise the icons whose name ([drawableLabel]) holds every word of the query, those whose name starts with it
 *   first, then those with a word starting with it, then the rest, each group in the pack's order. Case and
 *   underscores are ignored.
 */
fun pickerIcons(all: List<String>, suggested: List<String>, query: String): List<String> {
    val words = query.lowercase(Locale.ROOT).split(' ', '_', '.').filter { it.isNotBlank() }
    if (words.isEmpty()) {
        val offered = all.toHashSet()
        val first = suggested.filter { it in offered }.distinct()
        return first + (all - first.toSet())
    }
    val phrase = words.joinToString(" ")
    return all.asSequence()
        .map { it to drawableLabel(it).lowercase(Locale.ROOT) }
        .filter { (_, label) -> words.all { it in label } }
        .sortedBy { (_, label) ->
            when {
                label.startsWith(phrase) -> 0
                " $phrase" in label -> 1
                else -> 2
            }
        }
        .map { it.first }
        .toList()
}

private const val COMPONENT_PREFIX = "ComponentInfo{"
private const val MAX_NAME = 255
private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*")
private val CLASS_NAME = Regex("[A-Za-z0-9_$]+(\\.[A-Za-z0-9_$]+)*")
private val DRAWABLE_NAME = Regex("[A-Za-z0-9_.]+")
