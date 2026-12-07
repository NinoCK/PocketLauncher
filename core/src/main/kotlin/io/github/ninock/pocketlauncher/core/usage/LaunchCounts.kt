package io.github.ninock.pocketlauncher.core.usage

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind

/**
 * How often each installed app was opened lately, for the drawer's Most used sort (L11): its launches from this
 * launcher in [own], and, with usage access, how many times the system saw its package come to the front ([system], by
 * package: [ForegroundTally.counts]). An app gets the larger of the two, since a launch from here is a system one too.
 * As in [recentApps], a package's system count goes to one personal entry of it: the one launched from here if there
 * are several, else the first installed; a package only in the work profile gets none, so work apps count their
 * launches from here alone.
 */
fun launchCounts(own: List<LaunchRecord>, system: Map<String, Int>, installed: List<AppEntry>): Map<AppKey, Int> {
    val installedKeys = installed.mapTo(HashSet()) { it.key }
    val counts = HashMap<AppKey, Int>()
    own.forEach { record -> if (record.key in installedKeys) counts.merge(record.key, 1) { a, b -> a + b } }
    val personalByPackage = installed.filter { it.profile == ProfileKind.PERSONAL }.groupBy { it.key.packageName }
    system.forEach { (packageName, count) ->
        val candidates = personalByPackage[packageName] ?: return@forEach
        val entry = candidates.firstOrNull { it.key in counts } ?: candidates.first()
        counts.merge(entry.key, count) { a, b -> maxOf(a, b) }
    }
    return counts
}

/**
 * Counts how often each package came to the front, from the system's activity-resumed events fed in time order
 * ([onResume]), for the drawer's Most used sort (L11). Resumes of one package in a row (moving between its screens) are
 * one arrival; a resume of [ownPackage] in between (going home) makes the next one a new arrival, and is never counted
 * itself. An event no later than the last one fed is skipped, so reads may overlap. Not thread-safe.
 */
class ForegroundTally(private val ownPackage: String) {
    private val arrivals = HashMap<String, ArrayDeque<Long>>()
    private var previous: String? = null
    private var lastAt = Long.MIN_VALUE

    fun onResume(packageName: String, atMillis: Long) {
        if (atMillis <= lastAt) return
        lastAt = atMillis
        if (packageName == previous) return
        previous = packageName
        if (packageName != ownPackage) arrivals.getOrPut(packageName) { ArrayDeque() }.addLast(atMillis)
    }

    /** Forgets the arrivals before [sinceMillis]: the counts cover a window that moves on. */
    fun forgetBefore(sinceMillis: Long) {
        arrivals.values.removeAll { times ->
            while (times.isNotEmpty() && times.first() < sinceMillis) times.removeFirst()
            times.isEmpty()
        }
    }

    /** Each package's arrivals kept now. */
    fun counts(): Map<String, Int> = arrivals.mapValues { it.value.size }

    /** Forgets everything, as when usage access is taken away. */
    fun clear() {
        arrivals.clear()
        previous = null
        lastAt = Long.MIN_VALUE
    }
}
