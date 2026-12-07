package io.github.ninock.pocketlauncher.core.look

/**
 * The colours of the theme (Settings › Icons & look › Colours): the wallpaper's own, or one seed colour from a small
 * set, from which [accentScheme] works out a whole light and dark Material 3 scheme. [seed] is the swatch's colour as
 * ARGB, null for [WALLPAPER].
 */
enum class AccentColor(val seed: Int?) {
    /** The wallpaper's colours (Android 12 and later); where the system has none, [FALLBACK]. */
    WALLPAPER(null),

    /** The launcher's own blue-violet, what the fixed brand scheme before Android 12 was made from. */
    INDIGO(0xFF4F5BD5.toInt()),
    BLUE(0xFF1E6FD9.toInt()),
    TEAL(0xFF00897B.toInt()),
    GREEN(0xFF3F9142.toInt()),
    AMBER(0xFFE0A100.toInt()),
    RED(0xFFD23B3B.toInt()),
    PINK(0xFFD6336C.toInt()),
    PURPLE(0xFF8E44AD.toInt()),
    ;

    /** The swatch this choice stands for where the wallpaper's colours can't be had: itself, or [FALLBACK]. */
    fun withoutWallpaper(): AccentColor = if (this == WALLPAPER) FALLBACK else this

    companion object {
        /** The swatch standing in for [WALLPAPER] below Android 12, the colour the launcher always had. */
        val FALLBACK = INDIGO
    }
}
