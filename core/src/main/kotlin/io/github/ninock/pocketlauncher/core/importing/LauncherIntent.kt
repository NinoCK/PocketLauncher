package io.github.ninock.pocketlauncher.core.importing

import java.io.ByteArrayOutputStream

/** An activity's `ComponentName`: [packageName] and the full [className]. */
data class ComponentRef(val packageName: String, val className: String) {
    /** `package/class`, as `ComponentName.flattenToString` writes it. */
    fun flatten(): String = "$packageName/$className"

    companion object {
        /**
         * A flattened component, `package/class` or the short `package/.Class`; null when [text] isn't one.
         */
        fun parse(text: String): ComponentRef? {
            val slash = text.indexOf('/')
            if (slash <= 0 || slash == text.length - 1) return null
            val pkg = text.substring(0, slash).trim()
            val cls = text.substring(slash + 1).trim()
            if (pkg.isEmpty() || cls.isEmpty() || '/' in cls) return null
            return ComponentRef(pkg, if (cls.startsWith('.')) pkg + cls else cls)
        }
    }
}

/**
 * The parts of a launcher's stored intent the importer needs. Launchers keep each item's intent in `Intent.toUri`'s
 * form, `<data>#Intent;action=…;category=…;package=…;component=…;S.<key>=<value>;end`, each value percent-encoded
 * (Android's `Uri.encode`). [hasData] is true when the intent carries data (a link, a phone number): such an intent
 * opens something other than an app's launcher activity.
 */
data class LauncherIntent(
    val action: String? = null,
    val categories: Set<String> = emptySet(),
    val packageName: String? = null,
    val component: ComponentRef? = null,
    val hasData: Boolean = false,
    val stringExtras: Map<String, String> = emptyMap(),
) {
    /** The package the intent goes to: its component's, else its own. */
    val targetPackage: String? get() = component?.packageName ?: packageName

    /** True when the intent opens an app the way its launcher icon does: `MAIN` (or no action), no data, a package. */
    val opensApp: Boolean get() = (action == null || action == ACTION_MAIN) && !hasData && targetPackage != null

    /** A deep shortcut's id (Launcher3 stores it in the extra `shortcut_id`), or null. */
    val shortcutId: String? get() = stringExtras[EXTRA_SHORTCUT_ID]?.takeIf { it.isNotEmpty() }

    companion object {
        const val ACTION_MAIN = "android.intent.action.MAIN"
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val EXTRA_SHORTCUT_ID = "shortcut_id"

        /** The longest stored intent the importer reads. */
        const val MAX_LENGTH = 8_192

        /**
         * Reads a stored intent. Text without `#Intent;` is a bare URI, which Android opens as a view of it. Null for
         * blank or overlong text. Unknown parts are ignored; a malformed percent escape is kept as it is.
         */
        fun parse(uri: String): LauncherIntent? {
            if (uri.isBlank() || uri.length > MAX_LENGTH) return null
            val marker = uri.indexOf(MARKER)
            if (marker < 0) return LauncherIntent(action = ACTION_VIEW, hasData = true)
            val data = uri.substring(0, marker).removePrefix("intent:")
            var action: String? = null
            val categories = LinkedHashSet<String>()
            var packageName: String? = null
            var component: ComponentRef? = null
            val extras = LinkedHashMap<String, String>()
            for (token in uri.substring(marker + MARKER.length).split(';')) {
                if (token == "end") break
                val eq = token.indexOf('=')
                if (eq <= 0) continue
                val key = percentDecode(token.substring(0, eq))
                val value = percentDecode(token.substring(eq + 1))
                when {
                    key == "action" -> action = value
                    key == "category" -> categories += value
                    key == "package" -> packageName = value.ifEmpty { null }
                    key == "component" -> component = ComponentRef.parse(value)
                    key.startsWith("S.") -> extras.putIfAbsent(key.substring(2), value)
                }
            }
            return LauncherIntent(action, categories, packageName, component, data.isNotEmpty(), extras)
        }

        private const val MARKER = "#Intent;"
    }
}

/** [text] with `%XX` escapes turned back into UTF-8 bytes, as Android's `Uri.decode` does (a `+` stays a `+`). */
internal fun percentDecode(text: String): String {
    if ('%' !in text) return text
    val out = ByteArrayOutputStream(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '%' && i + 2 < text.length) {
            val hi = Character.digit(text[i + 1], 16)
            val lo = Character.digit(text[i + 2], 16)
            if (hi >= 0 && lo >= 0) {
                out.write(hi * 16 + lo)
                i += 3
                continue
            }
        }
        val end = if (Character.isHighSurrogate(c) && i + 1 < text.length) i + 2 else i + 1
        out.write(text.substring(i, end).toByteArray(Charsets.UTF_8))
        i = end
    }
    return out.toString(Charsets.UTF_8.name())
}
