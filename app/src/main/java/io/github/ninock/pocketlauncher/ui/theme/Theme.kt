package io.github.ninock.pocketlauncher.ui.theme

import android.content.Context
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.look.AccentColor
import io.github.ninock.pocketlauncher.core.look.AppFont
import io.github.ninock.pocketlauncher.core.look.accentScheme
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.ThemeMode
import java.util.concurrent.ConcurrentHashMap

/**
 * Expressive type: heavier, tighter headlines; emphasized variants for key moments. Every style is in [family] (the
 * Font setting), from the type scale's own sizes, so one choice reaches all the launcher's text, labels included.
 */
private fun pocketTypography(family: FontFamily): Typography {
    val base = Typography(fontFamily = family)
    return Typography(
        fontFamily = family,
        displayLarge = base.displayLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
        displayMedium = base.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold),
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall,
        bodyLarge = base.bodyLarge,
        bodyMedium = base.bodyMedium,
        bodySmall = base.bodySmall,
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = base.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = base.labelSmall,
        displayLargeEmphasized = base.displayLarge.copy(fontWeight = FontWeight.Black, letterSpacing = (-1.5).sp),
        displayMediumEmphasized = base.displayMedium.copy(fontWeight = FontWeight.Black, letterSpacing = (-1).sp),
        displaySmallEmphasized = base.displaySmall.copy(fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp),
        headlineLargeEmphasized = base.headlineLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
        headlineMediumEmphasized = base.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.25).sp),
        headlineSmallEmphasized = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLargeEmphasized = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMediumEmphasized = base.titleMedium.copy(fontWeight = FontWeight.Bold),
        titleSmallEmphasized = base.titleSmall.copy(fontWeight = FontWeight.Bold),
        bodyLargeEmphasized = base.bodyLarge.copy(fontWeight = FontWeight.Medium),
        bodyMediumEmphasized = base.bodyMedium.copy(fontWeight = FontWeight.Medium),
        bodySmallEmphasized = base.bodySmall.copy(fontWeight = FontWeight.Medium),
        labelLargeEmphasized = base.labelLarge.copy(fontWeight = FontWeight.Bold),
        labelMediumEmphasized = base.labelMedium.copy(fontWeight = FontWeight.Bold),
        labelSmallEmphasized = base.labelSmall.copy(fontWeight = FontWeight.Bold),
    )
}

/** The weights the type scale uses, for a family made of the device's own named family. */
private val UsedWeights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold, FontWeight.Black)

/**
 * The platform's family of [AppFont]'s kind: the system's own, never a bundled or downloaded font. The condensed one is
 * the device's `sans-serif-condensed`, asked for at each weight the type scale uses; a device without one draws its
 * default sans-serif there.
 */
private fun AppFont.family(): FontFamily = when (this) {
    AppFont.SYSTEM -> FontFamily.Default
    AppFont.SANS_SERIF -> FontFamily.SansSerif
    AppFont.SERIF -> FontFamily.Serif
    AppFont.MONOSPACE -> FontFamily.Monospace
    AppFont.CONDENSED -> FontFamily(UsedWeights.map { Font(DeviceFontFamilyName("sans-serif-condensed"), it) })
}

/**
 * The app's Material 3 Expressive theme, with calm motion ([Motion.scheme], Material's standard motion scheme).
 * [accent] picks the colours (the wallpaper's on API 31+, otherwise a scheme made from a seed colour) and [font] the
 * typeface. Changing any parameter recomposes; nothing is recreated.
 */
@Composable
fun PocketLauncherTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accent: AccentColor = AccentColor.WALLPAPER,
    font: AppFont = AppFont.SYSTEM,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors: ColorScheme = colorSchemeFor(context, darkTheme, accent)
    val typography = remember(font) { pocketTypography(font.family()) }
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = Motion.scheme,
        typography = typography,
        content = content,
    )
}

/**
 * The colour scheme [PocketLauncherTheme] uses, light or [dark]: the wallpaper's (API 31+, with [AccentColor.WALLPAPER]),
 * or the one made from [accent]'s seed (the launcher's blue-violet where [AccentColor.WALLPAPER] can't be had). Not
 * composable, so the icon cache can bake the same colours into icons off the main thread.
 */
fun colorSchemeFor(context: Context, dark: Boolean, accent: AccentColor): ColorScheme = when {
    accent == AccentColor.WALLPAPER && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    else -> seededColorScheme(accent.withoutWallpaper(), dark)
}

/** The schemes made from seeds, kept: a few dozen colours each, and asked for by every window and by the icon cache. */
private val seededSchemes = ConcurrentHashMap<Pair<AccentColor, Boolean>, ColorScheme>()

private fun seededColorScheme(accent: AccentColor, dark: Boolean): ColorScheme = seededSchemes.getOrPut(accent to dark) {
    val c = accentScheme(requireNotNull(accent.seed), dark)
    (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = Color(c.primary),
        onPrimary = Color(c.onPrimary),
        primaryContainer = Color(c.primaryContainer),
        onPrimaryContainer = Color(c.onPrimaryContainer),
        inversePrimary = Color(c.inversePrimary),
        secondary = Color(c.secondary),
        onSecondary = Color(c.onSecondary),
        secondaryContainer = Color(c.secondaryContainer),
        onSecondaryContainer = Color(c.onSecondaryContainer),
        tertiary = Color(c.tertiary),
        onTertiary = Color(c.onTertiary),
        tertiaryContainer = Color(c.tertiaryContainer),
        onTertiaryContainer = Color(c.onTertiaryContainer),
        error = Color(c.error),
        onError = Color(c.onError),
        errorContainer = Color(c.errorContainer),
        onErrorContainer = Color(c.onErrorContainer),
        background = Color(c.background),
        onBackground = Color(c.onBackground),
        surface = Color(c.surface),
        onSurface = Color(c.onSurface),
        surfaceVariant = Color(c.surfaceVariant),
        onSurfaceVariant = Color(c.onSurfaceVariant),
        surfaceTint = Color(c.surfaceTint),
        inverseSurface = Color(c.inverseSurface),
        inverseOnSurface = Color(c.inverseOnSurface),
        outline = Color(c.outline),
        outlineVariant = Color(c.outlineVariant),
        scrim = Color(c.scrim),
        surfaceBright = Color(c.surfaceBright),
        surfaceDim = Color(c.surfaceDim),
        surfaceContainerLowest = Color(c.surfaceContainerLowest),
        surfaceContainerLow = Color(c.surfaceContainerLow),
        surfaceContainer = Color(c.surfaceContainer),
        surfaceContainerHigh = Color(c.surfaceContainerHigh),
        surfaceContainerHighest = Color(c.surfaceContainerHighest),
    )
}

/** The user's theme settings as stored ([Prefs.ThemeMode], [Prefs.AccentColor], [Prefs.AppFont]). */
@Immutable
data class ThemeSettings(
    val mode: ThemeMode = Prefs.ThemeMode.default,
    val accent: AccentColor = Prefs.AccentColor.default,
    val font: AppFont = Prefs.AppFont.default,
)

/** [ThemeSettings] resolved against the system's dark setting: what [PocketLauncherTheme] should show. */
@Immutable
data class ResolvedTheme(val dark: Boolean, val accent: AccentColor, val font: AppFont)

/**
 * The theme the user chose in Settings, followed live (from [io.github.ninock.pocketlauncher.AppGraph.theme]). Until
 * the settings have loaded it is the default: follow the system, wallpaper colours, the system font.
 */
@Composable
fun rememberUserTheme(): ResolvedTheme {
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val stored by graph.theme.collectAsState()
    val settings = stored ?: ThemeSettings()
    val systemDark = isSystemInDarkTheme()
    return ResolvedTheme(dark = settings.mode.isDark(systemDark), accent = settings.accent, font = settings.font)
}

/**
 * The window's own background in the theme's [ColorScheme.surfaceContainer] (the settings screens' surface), light or
 * [dark] as the user's theme is, not the system's night mode, which the user may have overridden: what shows before
 * Compose draws the first frame, and behind it. Safe to call again on every change.
 */
fun ComponentActivity.applyWindowBackground(dark: Boolean, accent: AccentColor) {
    window.setBackgroundDrawable(colorSchemeFor(this, dark, accent).surfaceContainer.toArgb().toDrawable())
}

/**
 * Edge to edge with transparent bars whose icons suit [dark] (not the system's night mode, which the user may have
 * overridden). On 3-button navigation the system still draws its contrast scrim. Safe to call again on every change.
 */
fun ComponentActivity.applySystemBars(dark: Boolean) {
    val style = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
}
