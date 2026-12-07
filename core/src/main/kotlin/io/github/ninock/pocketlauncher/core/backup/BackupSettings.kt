package io.github.ninock.pocketlauncher.core.backup

/**
 * The settings a backup carries (L2): every stored setting, by key, but the [excluded] ones, which belong to the phone
 * they were set on rather than to the user's setup. Keys this version doesn't know (a newer feature's) are carried too.
 */
fun settingsToBackUp(stored: Map<String, Any>, excluded: Set<String>): Map<String, Any> = stored.filterKeys { it !in excluded }

/**
 * Everything the settings store holds after a restore (L2), which replaces all of it: the backup's [restored] settings
 * without its [excluded] keys, each app they name moved to this phone's profiles by [mapping] (a setting or set entry
 * naming an app this phone can't have is dropped, so it reads as its default), plus this phone's [current] values of
 * the [excluded] keys, which a restore never changes.
 */
fun settingsToRestore(
    restored: Map<String, Any>,
    current: Map<String, Any>,
    excluded: Set<String>,
    mapping: SerialMapping,
): Map<String, Any> {
    val out = LinkedHashMap<String, Any>()
    for ((key, value) in restored) {
        if (key in excluded) continue
        val moved: Any? = when (value) {
            is String -> mapping.text(value)
            is Set<*> -> value.mapNotNullTo(LinkedHashSet()) { entry -> (entry as? String)?.let(mapping::text) }
            else -> value
        }
        if (moved != null) out[key] = moved
    }
    for ((key, value) in current) if (key in excluded) out[key] = value
    return out
}
