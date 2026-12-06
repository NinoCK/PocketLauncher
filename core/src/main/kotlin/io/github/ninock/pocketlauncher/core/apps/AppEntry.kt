package io.github.ninock.pocketlauncher.core.apps

enum class ProfileKind { PERSONAL, WORK }

/**
 * An app as the drawer and home see it. [suspended] and [archived] (Android 15 archiving: installed in name, the app
 * itself offloaded) both draw greyed; the app keeps its place. [focusPaused] (L16) marks an app Focus pauses right now,
 * set by the launcher on its own copy of the entry, never by the catalog; it draws greyed too, and opening it asks first.
 */
data class AppEntry(
    val key: AppKey,
    val label: String,
    val profile: ProfileKind,
    val suspended: Boolean,
    val archived: Boolean = false,
    val focusPaused: Boolean = false,
)
