package io.github.ninock.pocketlauncher.core.gestures

import io.github.ninock.pocketlauncher.core.apps.AppKey

/**
 * What a gesture runs (L6): one of the launcher's own actions, an app, or one of an app's shortcuts. Every home
 * gesture in Settings › Gestures ([HomeGesture]) and an icon's swipe actions ([IconSwipes]) choose from the same list,
 * and keep their choice as the text [encode] writes.
 */
sealed interface GestureAction {
    /** Nothing: the gesture is off. */
    data object None : GestureAction

    /** Lock the screen (the accessibility service's global action). */
    data object LockScreen : GestureAction

    /** Pull down the notifications. */
    data object Notifications : GestureAction

    /** Pull down the quick settings. */
    data object QuickSettings : GestureAction

    /** Open search, as the search bar does. */
    data object Search : GestureAction

    /** Open the app drawer. */
    data object AppDrawer : GestureAction

    /** Open the left panel. */
    data object Panel : GestureAction

    /** Show the recent apps (the accessibility service's global action). */
    data object RecentApps : GestureAction

    /** Turn the flashlight on or off. */
    data object Flashlight : GestureAction

    /** Edit mode, as a long press on empty space opens it. */
    data object EditHome : GestureAction

    /** Open the launcher's settings. */
    data object LauncherSettings : GestureAction

    /** Open [app]. */
    data class OpenApp(val app: AppKey) : GestureAction

    /**
     * Open the shortcut [shortcutId] of [packageName] for the profile [userSerial]. [label] is the shortcut's label when
     * it was chosen, kept to name the choice even while the app is away.
     */
    data class OpenShortcut(
        val packageName: String,
        val shortcutId: String,
        val userSerial: Long,
        val label: String,
    ) : GestureAction

    /** How this action leans on the launcher's accessibility service. */
    val serviceUse: ServiceUse
        get() = when (this) {
            LockScreen, RecentApps -> ServiceUse.ALWAYS
            Notifications, QuickSettings -> ServiceUse.FALLBACK
            else -> ServiceUse.NONE
        }

    companion object {
        /**
         * The launcher's own actions in the order a picker lists them, Nothing first; apps and shortcuts are chosen
         * from their own lists.
         */
        val builtIn: List<GestureAction> by lazy {
            listOf(
                None,
                Notifications,
                QuickSettings,
                Search,
                AppDrawer,
                Panel,
                RecentApps,
                LockScreen,
                Flashlight,
                EditHome,
                LauncherSettings,
            )
        }

        private const val APP = "app:"
        private const val SHORTCUT = "shortcut:"

        // Built on first use, not when the interface is initialised: an action object initialised before its interface
        // would still be null in a table built then (the interface and its objects initialise each other).
        private val names by lazy {
            mapOf(
                None to "none",
                LockScreen to "lock",
                Notifications to "notifications",
                QuickSettings to "quick_settings",
                Search to "search",
                AppDrawer to "drawer",
                Panel to "panel",
                RecentApps to "recents",
                Flashlight to "flashlight",
                EditHome to "edit_home",
                LauncherSettings to "settings",
            )
        }
        private val byName by lazy { names.entries.associate { (action, name) -> name to action } }

        /**
         * The compact text [action] is stored as: a short name for the launcher's own actions (`lock`), `app:` and a
         * flattened [AppKey] for an app, and `shortcut:package/serial/id/label` for a shortcut, the id and label with
         * `%` and `/` escaped. [decode] reads it back.
         */
        fun encode(action: GestureAction): String = when (action) {
            is OpenApp -> APP + action.app.flatten()
            is OpenShortcut ->
                SHORTCUT + listOf(action.packageName, action.userSerial.toString(), escape(action.shortcutId), escape(action.label))
                    .joinToString("/")
            else -> names.getValue(action)
        }

        /** The action [text] stands for, as [encode] wrote it; null when it is missing or doesn't read as one. */
        fun decode(text: String?): GestureAction? {
            if (text == null) return null
            byName[text]?.let { return it }
            if (text.startsWith(APP)) return AppKey.parse(text.removePrefix(APP))?.let(::OpenApp)
            if (!text.startsWith(SHORTCUT)) return null
            val parts = text.removePrefix(SHORTCUT).split('/')
            if (parts.size != 4 || parts[0].isEmpty()) return null
            val serial = parts[1].toLongOrNull() ?: return null
            val id = unescape(parts[2])?.takeIf { it.isNotEmpty() } ?: return null
            val label = unescape(parts[3]) ?: return null
            return OpenShortcut(parts[0], id, serial, label)
        }

        private fun escape(s: String): String = s.replace("%", "%25").replace("/", "%2F")

        private fun unescape(s: String): String? {
            val out = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c != '%') {
                    out.append(c)
                    i++
                    continue
                }
                when (s.substring(i + 1, minOf(i + 3, s.length))) {
                    "25" -> out.append('%')
                    "2F" -> out.append('/')
                    else -> return null
                }
                i += 3
            }
            return out.toString()
        }
    }
}

/** How an action leans on the launcher's accessibility service. */
enum class ServiceUse {
    /** Not at all. */
    NONE,

    /** Only where the platform's own call doesn't work (the status bar's expand, refused on some phones). */
    FALLBACK,

    /** Always: a normal app has no other way. */
    ALWAYS,
}

/**
 * The home gestures whose action is chosen in Settings › Gestures (L6), each with its default. Swipe up always opens
 * the drawer and isn't one of them.
 *
 * Swipe down and double tap were 1.6's two choices; their settings keep their keys, and what 1.6 stored there (an enum
 * name) reads back as the same action ([read]).
 */
enum class HomeGesture(val default: GestureAction) {
    /** One finger down on home: the notifications, as before. */
    SWIPE_DOWN(GestureAction.Notifications),

    /** A double tap on empty home space: nothing, as before. */
    DOUBLE_TAP(GestureAction.None),

    /** Two fingers up together. */
    TWO_FINGER_SWIPE_UP(GestureAction.None),

    /** Two fingers down together. */
    TWO_FINGER_SWIPE_DOWN(GestureAction.None),

    /** Two fingers closing: edit mode, the pinch most launchers use for it. */
    PINCH_IN(GestureAction.EditHome),

    /** Two fingers opening. */
    PINCH_OUT(GestureAction.None),
    ;

    /** The action [stored] (this gesture's setting) stands for: what [GestureAction.encode] wrote, 1.6's value, else the default. */
    fun read(stored: String?): GestureAction = GestureAction.decode(stored) ?: legacy(stored) ?: default

    private fun legacy(stored: String?): GestureAction? = when (this) {
        SWIPE_DOWN -> when (stored) {
            "NOTIFICATIONS" -> GestureAction.Notifications
            "SEARCH" -> GestureAction.Search
            else -> null
        }
        DOUBLE_TAP -> when (stored) {
            "OFF" -> GestureAction.None
            "LOCK_SCREEN" -> GestureAction.LockScreen
            else -> null
        }
        else -> null
    }
}
