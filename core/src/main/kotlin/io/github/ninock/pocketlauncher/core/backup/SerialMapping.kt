package io.github.ninock.pocketlauncher.core.backup

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import kotlinx.serialization.Serializable

/**
 * A user profile as a backup records it (L2): its user [serial] on the phone it was made on, and its [kind]. Only the
 * profiles the launcher shows are recorded, the personal one and a work profile, never private space (spec §6.4).
 */
@Serializable
data class BackupProfile(val serial: Long, val kind: ProfileKind)

/**
 * Moves what a backup names in its own profiles to this phone's (spec §6.6's serial mapping, L2). A user serial is
 * only meaningful on the phone that gave it out, so the backup's personal profile maps to this phone's personal one,
 * and its work profile to this phone's work profile when there is one. A serial with no counterpart here maps to
 * nothing: whatever was in that profile is left out.
 *
 * Settings and extras name apps as flattened [AppKey]s (`pkg/activity#serial`), and this class finds them without
 * knowing which feature wrote them ([text]): a value, or each part of it between [PART_SEPARATOR]s (how a map
 * setting stores a key and its value), that is exactly a flattened key in one of the backup's [from] profiles is moved
 * to this phone's profile. Anything else is kept as it is, including a key in a profile the backup didn't record (it
 * was never one this phone could map).
 */
class SerialMapping(from: List<BackupProfile>, here: List<BackupProfile>) {
    private val known: Set<Long> = from.mapTo(HashSet()) { it.serial }

    private val serials: Map<Long, Long> = from.mapNotNull { profile ->
        here.firstOrNull { it.kind == profile.kind }?.let { profile.serial to it.serial }
    }.toMap()

    /** The backup's personal profile serial, or null when it recorded none. */
    val personal: Long? = from.firstOrNull { it.kind == ProfileKind.PERSONAL }?.serial

    /** This phone's serial for the backup's [serial]; null when this phone has no such profile. */
    fun serial(serial: Long): Long? = serials[serial]

    /**
     * [text] with every app it names moved to this phone's profile; null when it names an app in a profile this phone
     * doesn't have (the setting or extra is then dropped, so it reads as its default).
     */
    fun text(text: String): String? {
        if (text.indexOf('#') < 0) return text
        val parts = text.split(PART_SEPARATOR)
        val moved = parts.map { part -> appRef(part) ?: return null }
        return if (moved == parts) text else moved.joinToString(PART_SEPARATOR.toString())
    }

    /** [extras] with the apps their values name moved here ([text]); an extra naming an app this phone can't have goes. */
    fun extras(extras: Map<String, String>): Map<String, String> {
        if (extras.isEmpty()) return extras
        val moved = LinkedHashMap<String, String>(extras.size)
        for ((key, value) in extras) text(value)?.let { moved[key] = it }
        return if (moved == extras) extras else moved
    }

    /** [part] moved, when it is a flattened key in a recorded profile; [part] itself when it isn't one; null when unmapped. */
    private fun appRef(part: String): String? {
        val key = AppKey.parse(part) ?: return part
        if (key.userSerial !in known || !PACKAGE.matches(key.packageName) || !CLASS.matches(key.activityName)) return part
        val serial = serials[key.userSerial] ?: return null
        return key.copy(userSerial = serial).flatten()
    }

    companion object {
        /**
         * What separates the parts of a value that holds more than one: the ASCII unit separator, which map settings
         * put between an entry's key and its value (`StringMapSetting.SEPARATOR` in the app).
         */
        const val PART_SEPARATOR = '\u001F'

        /** An Android package name: two or more dot-separated names. */
        private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")

        /** A class name as `ComponentName` flattens it. */
        private val CLASS = Regex("[A-Za-z0-9_.$]+")
    }
}
