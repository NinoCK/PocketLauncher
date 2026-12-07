package io.github.ninock.pocketlauncher.core.apps

/*
 * Locked hidden apps (L15). With Settings › Hidden apps › "Require fingerprint or screen lock" on, hidden apps can be
 * reached in one deliberate place, a "Hidden apps" container at the very end of the drawer's All tab, and only after
 * the person proves it's them (fingerprint, face or the screen lock). Everywhere else they stay out, as before: the
 * drawer's grid, its letters, recents and search never show them, locked or not.
 */

/** What the drawer's Hidden apps container shows. */
sealed interface HiddenPlace {
    /** The lock is off: there is no container, hidden apps are simply hidden (as before L15). */
    data object Absent : HiddenPlace

    /**
     * The lock is on and hidden apps aren't unlocked: the container, closed, with its Unlock button. It shows even when
     * nothing is hidden, so that its presence says nothing about whether anything is.
     */
    data object Locked : HiddenPlace

    /** Unlocked: the hidden [apps], each with its label override, in the drawer's label order. */
    data class Open(val apps: List<AppEntry>) : HiddenPlace
}

/**
 * The hidden apps among [apps]: those whose flattened key is in [hidden], each labelled with its override from
 * [labels] when it has a non-blank one; order kept. The other side of [drawerApps].
 */
fun hiddenApps(apps: List<AppEntry>, hidden: Set<String>, labels: Map<String, String>): List<AppEntry> {
    if (hidden.isEmpty()) return emptyList()
    return apps.mapNotNull { app ->
        val flat = app.key.flatten()
        if (flat !in hidden) return@mapNotNull null
        labels[flat]?.trim()?.takeIf { it.isNotEmpty() }?.let { app.copy(label = it) } ?: app
    }
}

/**
 * The drawer's Hidden apps container: [HiddenPlace.Absent] while the lock is off ([lockOn]), [HiddenPlace.Locked]
 * until [unlocked], then the hidden apps among [apps] ([hiddenApps]) sorted by label with [labelOrder].
 */
fun hiddenPlace(
    lockOn: Boolean,
    unlocked: Boolean,
    apps: List<AppEntry>,
    hidden: Set<String>,
    labels: Map<String, String>,
    labelOrder: Comparator<in String>,
): HiddenPlace = when {
    !lockOn -> HiddenPlace.Absent
    !unlocked -> HiddenPlace.Locked
    else -> HiddenPlace.Open(hiddenApps(apps, hidden, labels).sortedWith(byLabel(labelOrder)))
}

/** Something that asks for the person's fingerprint or screen lock first (L15). */
enum class LockAction {
    /** Turning "Require fingerprint or screen lock" on. */
    TURN_ON,

    /** Turning it off. */
    TURN_OFF,

    /** Opening the hidden apps, in the drawer or in Settings › Hidden apps. */
    UNLOCK,
}

/** How a [LockAction] goes ahead. */
enum class AuthRoute {
    /** Through the system's prompt (fingerprint, face, or the screen lock's PIN, pattern or password). */
    AUTHENTICATE,

    /**
     * Not at all: the phone has no screen lock, so there is nothing to check against. The person is told to set one
     * (and offered the system's security settings); the lock never opens without one.
     */
    NEEDS_SCREEN_LOCK,

    /** Straight away, with nothing asked. */
    DIRECT,
}

/**
 * How [action] goes ahead on a phone whose screen lock is set or not ([deviceSecure]). With a screen lock everything
 * goes through the system's prompt. Without one there is nothing to check, so turning the lock on or unlocking is
 * refused (an unlock with no check would make the lock a pretence), but turning it off goes straight through: anyone
 * holding a phone with no screen lock could do that in Settings anyway, and it's the way out once the screen lock is
 * removed.
 */
fun authRoute(action: LockAction, deviceSecure: Boolean): AuthRoute = when {
    deviceSecure -> AuthRoute.AUTHENTICATE
    action == LockAction.TURN_OFF -> AuthRoute.DIRECT
    else -> AuthRoute.NEEDS_SCREEN_LOCK
}

/**
 * How long hidden apps stay unlocked once the person has authenticated: until the screen goes off, until they lock
 * them again themselves, or until PocketLauncher has been out of view (no window of its own showing: home, the drawer
 * or its settings) for [RELOCK_AWAY_MS]. Coming back sooner (from an app launched out of the container, say) finds them
 * still open. Kept in memory only: a restart of the app starts locked.
 *
 * [open] is whether they were unlocked; [awaySince] is when PocketLauncher went out of view, null while it shows.
 */
data class HiddenUnlock(val open: Boolean = false, val awaySince: Long? = null) {
    /** Whether hidden apps are unlocked at [now] (out of view for less than [RELOCK_AWAY_MS], or showing). */
    fun isOpenAt(now: Long): Boolean = open && (awaySince == null || now - awaySince < RELOCK_AWAY_MS)

    /** The person authenticated at [now]; [inView] is whether a PocketLauncher window shows at that moment. */
    fun unlocked(now: Long, inView: Boolean): HiddenUnlock = HiddenUnlock(open = true, awaySince = if (inView) null else now)

    /** Locked again: the screen went off, or the person locked them. */
    fun locked(): HiddenUnlock = HiddenUnlock()

    /** PocketLauncher went out of view at [now]; the time away counts from the first moment. */
    fun left(now: Long): HiddenUnlock = if (open && awaySince == null) copy(awaySince = now) else this

    /** PocketLauncher showed again at [now]: still open if it was away for less than [RELOCK_AWAY_MS]. */
    fun returned(now: Long): HiddenUnlock = when {
        !open -> this
        isOpenAt(now) -> copy(awaySince = null)
        else -> locked()
    }

    /** When, while away, hidden apps lock by themselves; null while they're locked or PocketLauncher shows. */
    fun relocksAt(): Long? = if (open) awaySince?.plus(RELOCK_AWAY_MS) else null

    companion object {
        /** How long PocketLauncher may be out of view before unlocked hidden apps lock again: one minute. */
        const val RELOCK_AWAY_MS: Long = 60_000L
    }
}

/** [AppEntry]s by label with [labelOrder], then by key, so the order is total. */
internal fun byLabel(labelOrder: Comparator<in String>): Comparator<AppEntry> =
    Comparator<AppEntry> { a, b -> labelOrder.compare(a.label, b.label) }
        .thenBy { it.key.packageName }
        .thenBy { it.key.activityName }
        .thenBy { it.key.userSerial }
