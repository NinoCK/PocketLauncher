package io.github.ninock.pocketlauncher.core.look

/** What the app drawer has behind its apps (Settings › Drawer › Background). */
enum class DrawerBackground {
    /** A surface in the theme's colour: the drawer as it has always been. */
    THEME,

    /** The wallpaper, blurred behind the drawer (where the system can blur across windows; dimmed more elsewhere). */
    BLUR,

    /** The wallpaper under a dark dim. */
    DIM,

    /** The wallpaper as it is, with only a faint wash for the text's sake. */
    TRANSPARENT,
}

/**
 * How [DrawerBackground] looks on this phone and wallpaper: [themed] is the drawer's own surface; otherwise the
 * wallpaper shows, [blurs] says whether it is blurred, and [washArgb] (a colour with its alpha) lies over it. [darkText]
 * says whether the drawer's text and the status bar's icons are dark; it is also whether the wash is light.
 */
data class DrawerBackdropSpec(
    val themed: Boolean,
    val blurs: Boolean,
    val washArgb: Int,
    val darkText: Boolean,
)

private const val BLURRED_WASH = 0.30f
private const val UNBLURRED_WASH = 0.55f
private const val DIM_WASH = 0.60f
private const val FAINT_WASH = 0.10f

/**
 * The look of [background] where the system [wallpaperBlurs] (can blur across windows now) and the wallpaper supports
 * dark text ([wallpaperDarkText], its own hint). Over a blurred or untouched wallpaper the text follows the hint, and
 * the wash is the opposite colour (white under dark text, black under light), so the text is the right one for what
 * is behind it; Dim is always a dark dim with light text, and Blur where the system can't blur is a heavier dim of the
 * same kind, as the full-screen folder's is (decision K2).
 */
fun drawerBackdropSpec(background: DrawerBackground, wallpaperBlurs: Boolean, wallpaperDarkText: Boolean): DrawerBackdropSpec =
    when (background) {
        DrawerBackground.THEME -> DrawerBackdropSpec(themed = true, blurs = false, washArgb = 0, darkText = false)
        DrawerBackground.BLUR ->
            if (wallpaperBlurs) wash(blurs = true, BLURRED_WASH, wallpaperDarkText) else wash(blurs = false, UNBLURRED_WASH, darkText = false)
        DrawerBackground.DIM -> wash(blurs = false, DIM_WASH, darkText = false)
        DrawerBackground.TRANSPARENT -> wash(blurs = false, FAINT_WASH, wallpaperDarkText)
    }

private fun wash(blurs: Boolean, alpha: Float, darkText: Boolean): DrawerBackdropSpec {
    val rgb = if (darkText) 0xFFFFFF else 0x000000
    return DrawerBackdropSpec(themed = false, blurs = blurs, washArgb = ((alpha * 255f).toInt() shl 24) or rgb, darkText = darkText)
}
