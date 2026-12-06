package io.github.ninock.pocketlauncher.core.home

/**
 * What a large folder open full screen shows under it (Settings › Home › Full-screen folder background). Home itself
 * always fades out under it; this is what is done to the wallpaper that is left.
 */
enum class FolderBackground {
    /** The wallpaper blurred and a little dimmed (where the system can blur across windows; dimmed more elsewhere). */
    BLUR,

    /** The wallpaper as it is. */
    NONE,

    /** A colour over the wallpaper ([FolderTint]), as see-through as [FolderBackgroundChoice.opacityPercent] says. */
    COLOR,
}

/** The colour of [FolderBackground.COLOR]. */
enum class FolderTint {
    BLACK,
    WHITE,

    /** The theme's surface: light or dark with the theme. */
    THEME,

    /** The theme's accent container (the wallpaper's colour, with dynamic colour on). */
    ACCENT,
}

/** The full-screen folder's background as chosen in Settings. */
data class FolderBackgroundChoice(
    val background: FolderBackground = FolderBackground.BLUR,
    val tint: FolderTint = FolderTint.BLACK,
    val opacityPercent: Int = FOLDER_TINT_OPACITY_DEFAULT,
)

/** The colour's opacity, in percent: the range offered, its step and its default. */
val FOLDER_TINT_OPACITY_RANGE = 10..90
const val FOLDER_TINT_OPACITY_STEP = 5
const val FOLDER_TINT_OPACITY_DEFAULT = 50

/** How light a wallpaper that asks for dark text, or for light text, is taken to be (relative luminance). */
private const val LIGHT_WALLPAPER = 0.8f
private const val DARK_WALLPAPER = 0.2f

/**
 * Whether text over a colour of [tintLuminance] (relative luminance, 0 to 1) laid at [opacity] (0 to 1) over the
 * wallpaper should be dark: the wallpaper, as light as its hint ([wallpaperDarkText]) says, mixed with the colour, is
 * light. A faint colour leaves the wallpaper's hint in charge; a strong one decides by itself.
 */
fun folderTextDark(wallpaperDarkText: Boolean, tintLuminance: Float, opacity: Float): Boolean {
    val wallpaper = if (wallpaperDarkText) LIGHT_WALLPAPER else DARK_WALLPAPER
    val a = opacity.coerceIn(0f, 1f)
    return wallpaper + (tintLuminance.coerceIn(0f, 1f) - wallpaper) * a > 0.5f
}
