package io.github.ninock.pocketlauncher.core.usage

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind

/** A launch made through this launcher. */
data class LaunchRecord(val key: AppKey, val atMillis: Long)

/** System usage stats: an activity of this package resumed. */
data class UsageEvent(val packageName: String, val atMillis: Long)

/**
 * Recently used apps, newest first, each key once.
 *
 * System events only name a package, so each one is mapped to a personal-profile entry of that package:
 * the one we launched ourselves if there are several, otherwise the first installed. A package installed
 * only in the work profile yields no key, so work apps come solely from [own].
 */
fun recentApps(
    own: List<LaunchRecord>,
    system: List<UsageEvent>,
    installed: List<AppEntry>,
    excludedPackages: Set<String>,
    limit: Int,
): List<AppKey> {
    val installedKeys = installed.mapTo(HashSet()) { it.key }
    val ownKeys = own.mapTo(HashSet()) { it.key }
    val personalByPackage = installed.filter { it.profile == ProfileKind.PERSONAL }.groupBy { it.key.packageName }

    val mappedSystem = system.mapNotNull { event ->
        val candidates = personalByPackage[event.packageName] ?: return@mapNotNull null
        val entry = candidates.firstOrNull { it.key in ownKeys } ?: candidates.first()
        LaunchRecord(entry.key, event.atMillis)
    }

    return (own + mappedSystem)
        .filter { it.key in installedKeys && it.key.packageName !in excludedPackages }
        .sortedByDescending { it.atMillis }
        .map { it.key }
        .distinct()
        .take(limit)
}
