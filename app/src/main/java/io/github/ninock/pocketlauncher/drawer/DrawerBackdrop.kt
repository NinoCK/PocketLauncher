package io.github.ninock.pocketlauncher.drawer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import io.github.ninock.pocketlauncher.core.look.DrawerBackdropSpec
import io.github.ninock.pocketlauncher.core.look.DrawerBackground
import io.github.ninock.pocketlauncher.core.look.drawerBackdropSpec
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import io.github.ninock.pocketlauncher.ui.theme.rememberUserTheme

/**
 * What lies behind the app drawer's apps, as Settings › Drawer › Background chooses ([DrawerBackground]) and the
 * system, wallpaper and theme allow, worked out by HomeActivity (which owns the window and its blur, [WallpaperBlur])
 * and provided here. Outside it (a test), the drawer's own theme surface.
 */
internal val LocalDrawerBackdrop = compositionLocalOf { drawerBackdropSpec(DrawerBackground.THEME, wallpaperBlurs = false, wallpaperDarkText = false) }

/**
 * The drawer's text and icons in the colours that suit [backdrop]: the theme as it is over the drawer's own surface,
 * but over the wallpaper (blurred, dimmed or bare) the dark scheme under light text, or the light one under dark text,
 * whatever the theme mode is, so the apps' names and the search field stay legible on it. The accent and the font are
 * the user's.
 */
@Composable
internal fun DrawerBackdropTheme(backdrop: DrawerBackdropSpec, content: @Composable () -> Unit) {
    if (backdrop.themed) {
        content()
        return
    }
    val theme = rememberUserTheme()
    PocketLauncherTheme(darkTheme = !backdrop.darkText, accent = theme.accent, font = theme.font, content = content)
}
