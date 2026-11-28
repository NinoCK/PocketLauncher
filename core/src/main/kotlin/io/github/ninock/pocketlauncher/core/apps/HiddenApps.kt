package io.github.ninock.pocketlauncher.core.apps

/*
 * Hidden apps and label overrides (spec §5.2). Both are stored as settings keyed by the flattened AppKey
 * (`AppKey.flatten`): hidden apps as a set, label overrides as a map. Hidden apps leave the drawer, its sections and
 * recents; their items stay on home.
 */

/** The valid keys among [flats] (flattened AppKeys); malformed entries are skipped. */
fun hiddenKeys(flats: Set<String>): Set<AppKey> = flats.mapNotNullTo(LinkedHashSet()) { AppKey.parse(it) }

/**
 * The apps the drawer lists: [apps] without those in [hidden] (flattened keys), each labelled with its override from
 * [labels] when it has a non-blank one. Order is kept.
 */
fun drawerApps(apps: List<AppEntry>, hidden: Set<String>, labels: Map<String, String>): List<AppEntry> {
    if (hidden.isEmpty() && labels.isEmpty()) return apps
    return apps.mapNotNull { app ->
        val flat = app.key.flatten()
        when {
            flat in hidden -> null
            else -> labels[flat]?.trim()?.takeIf { it.isNotEmpty() }?.let { app.copy(label = it) } ?: app
        }
    }
}

/** [keys] without the hidden ones, order kept: for recents and anything else listing apps by key. */
fun withoutHidden(keys: List<AppKey>, hidden: Set<String>): List<AppKey> =
    if (hidden.isEmpty()) keys else keys.filter { it.flatten() !in hidden }

/** [hidden] with [key] added ([hide]) or removed. */
fun setHidden(hidden: Set<String>, key: AppKey, hide: Boolean): Set<String> =
    if (hide) hidden + key.flatten() else hidden - key.flatten()

/**
 * [labels] with [key]'s override set to [label] (trimmed); a blank label, or one equal to the app's own
 * [original] label, removes the override.
 */
fun setLabelOverride(labels: Map<String, String>, key: AppKey, label: String?, original: String?): Map<String, String> {
    val clean = label?.trim().orEmpty()
    return if (clean.isEmpty() || clean == original) labels - key.flatten() else labels + (key.flatten() to clean)
}
