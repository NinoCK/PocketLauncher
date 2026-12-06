package io.github.ninock.pocketlauncher.core.apps

/*
 * Android 15's private space (L15): a separate profile whose apps the system stops entirely while it is locked.
 * PocketLauncher shows it as Pixel's launcher does, within what a third-party home app may do: a "Private" container at
 * the very end of the drawer's All tab, locked or unlocked with a button (the system asks for the credential itself),
 * its apps listed only while it is unlocked. Private apps never reach the drawer's grid, its letters, search, recents,
 * suggestions or home, locked or not, and nothing about them is stored (spec §6.4).
 */

/**
 * The private space as the launcher sees it. [userSerial] is its profile's serial number; [locked] whether it is
 * locked (its profile in quiet mode); [apps] its launchable apps, empty while locked; [hiddenWhileLocked] the person's
 * own "Hide private space when it's locked" (only readable from Android 16; false before); [canInstall] whether an app
 * store can be opened inside it.
 */
data class PrivateSpace(
    val userSerial: Long,
    val locked: Boolean,
    val apps: List<AppEntry>,
    val hiddenWhileLocked: Boolean,
    val canInstall: Boolean,
)

/** What the drawer's Private container shows. */
sealed interface PrivatePlace {
    /** No private space (none on the phone, or this launcher may not see it), or one hidden while it is locked. */
    data object Absent : PrivatePlace

    /** Locked: the container, closed, with its Unlock button. */
    data object Locked : PrivatePlace

    /** Unlocked: its [apps] in the drawer's label order, and an "Install apps" tile when [canInstall]. */
    data class Open(val apps: List<AppEntry>, val canInstall: Boolean) : PrivatePlace
}

/**
 * The drawer's Private container for [space]: absent without one, or while it is locked and the person chose to hide
 * it then (the platform asks launchers to show no way in at all in that state); locked; or open with its apps sorted
 * by label with [labelOrder]. Only [ProfileKind.PRIVATE] entries are listed, whatever else [PrivateSpace.apps] holds.
 */
fun privatePlace(space: PrivateSpace?, labelOrder: Comparator<in String>): PrivatePlace = when {
    space == null -> PrivatePlace.Absent
    space.locked -> if (space.hiddenWhileLocked) PrivatePlace.Absent else PrivatePlace.Locked
    else -> PrivatePlace.Open(
        apps = space.apps.filter { it.profile == ProfileKind.PRIVATE }.sortedWith(byLabel(labelOrder)),
        canInstall = space.canInstall,
    )
}

/**
 * Whether a launch of [key] may be written to the launch log (which recents and suggestions read, and which is stored):
 * never for an app in the private space, whose serial is [privateSerial] (null without one), so that nothing about it
 * outlives the moment.
 */
fun recordsLaunch(key: AppKey, privateSerial: Long?): Boolean = key.userSerial != privateSerial
