package io.github.ninock.pocketlauncher.core.apps

/** Identity of one launchable activity for one user profile. */
data class AppKey(val packageName: String, val activityName: String, val userSerial: Long) {
    /** Stable string form, `pkg/activity#serial`. */
    fun flatten(): String = "$packageName/$activityName#$userSerial"

    companion object {
        /** Inverse of [flatten]; null when [s] is malformed. */
        fun parse(s: String): AppKey? {
            val hash = s.lastIndexOf('#')
            if (hash < 0) return null
            val slash = s.indexOf('/')
            if (slash < 0 || slash > hash) return null
            val pkg = s.substring(0, slash)
            val activity = s.substring(slash + 1, hash)
            val serial = s.substring(hash + 1).toLongOrNull() ?: return null
            if (pkg.isEmpty() || activity.isEmpty()) return null
            return AppKey(pkg, activity, serial)
        }
    }
}
