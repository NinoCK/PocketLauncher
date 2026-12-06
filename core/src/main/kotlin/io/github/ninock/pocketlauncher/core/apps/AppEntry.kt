package io.github.ninock.pocketlauncher.core.apps

/**
 * Which profile an app belongs to: the person's own, the work profile, or Android 15's private space (L15), whose apps
 * only ever appear in the drawer's Private container.
 */
enum class ProfileKind { PERSONAL, WORK, PRIVATE }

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
