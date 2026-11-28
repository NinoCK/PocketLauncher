package io.github.ninock.pocketlauncher.core.apps

enum class ProfileKind { PERSONAL, WORK }

/**
 * An app as the drawer and home see it. [suspended] and [archived] (Android 15 archiving: installed in name, the app
 * itself offloaded) both draw greyed; the app keeps its place.
 */
data class AppEntry(
    val key: AppKey,
    val label: String,
    val profile: ProfileKind,
    val suspended: Boolean,
    val archived: Boolean = false,
)
