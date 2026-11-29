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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.ThemeMode

// Cool blue-violet brand seed (#4F5BD5), used when dynamic colour is unavailable (API < 31).
private val LightColors = lightColorScheme(
    primary = Color(0xFF4A56C9),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0E0FF),
    onPrimaryContainer = Color(0xFF000C8F),
    inversePrimary = Color(0xFFBDC2FF),
    secondary = Color(0xFF5B5D72),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0E0F9),
    onSecondaryContainer = Color(0xFF181A2C),
    tertiary = Color(0xFF77536D),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD7F2),
    onTertiaryContainer = Color(0xFF2D1228),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFBF8FF),
    onBackground = Color(0xFF1B1B21),
    surface = Color(0xFFFBF8FF),
    onSurface = Color(0xFF1B1B21),
    surfaceVariant = Color(0xFFE3E1EC),
    onSurfaceVariant = Color(0xFF46464F),
    surfaceTint = Color(0xFF4A56C9),
    inverseSurface = Color(0xFF303036),
    inverseOnSurface = Color(0xFFF2EFF7),
    outline = Color(0xFF777680),
    outlineVariant = Color(0xFFC7C5D0),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFBF8FF),
    surfaceDim = Color(0xFFDBD9E0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F2FA),
    surfaceContainer = Color(0xFFEFEDF4),
    surfaceContainerHigh = Color(0xFFE9E7EF),
    surfaceContainerHighest = Color(0xFFE4E1E9),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFBDC2FF),
    onPrimary = Color(0xFF14209B),
    primaryContainer = Color(0xFF3040B1),
    onPrimaryContainer = Color(0xFFE0E0FF),
    inversePrimary = Color(0xFF4A56C9),
    secondary = Color(0xFFC4C4DD),
    onSecondary = Color(0xFF2D2F42),
    secondaryContainer = Color(0xFF434559),
    onSecondaryContainer = Color(0xFFE0E0F9),
    tertiary = Color(0xFFE7BAD9),
    onTertiary = Color(0xFF45263F),
    tertiaryContainer = Color(0xFF5D3C55),
    onTertiaryContainer = Color(0xFFFFD7F2),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF121318),
    onBackground = Color(0xFFE4E1E9),
    surface = Color(0xFF121318),
    onSurface = Color(0xFFE4E1E9),
    surfaceVariant = Color(0xFF46464F),
    onSurfaceVariant = Color(0xFFC7C5D0),
    surfaceTint = Color(0xFFBDC2FF),
    inverseSurface = Color(0xFFE4E1E9),
    inverseOnSurface = Color(0xFF303036),
    outline = Color(0xFF918F9A),
    outlineVariant = Color(0xFF46464F),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF38393F),
    surfaceDim = Color(0xFF121318),
    surfaceContainerLowest = Color(0xFF0D0E13),
    surfaceContainerLow = Color(0xFF1B1B21),
    surfaceContainer = Color(0xFF1F1F25),
    surfaceContainerHigh = Color(0xFF292A2F),
    surfaceContainerHighest = Color(0xFF34343A),
)

private val base = Typography()

/** Expressive type: heavier, tighter headlines; emphasized variants for key moments. */
private val PocketTypography = Typography(
    fontFamily = FontFamily.Default,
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

/**
 * The app's Material 3 Expressive theme, with calm motion ([Motion.scheme], Material's standard motion scheme).
 * [dynamicColor] takes the colours from the wallpaper on API 31+; otherwise, and below API 31, the brand scheme is used.
 * Changing either parameter recomposes; nothing is recreated.
 */
@Composable
fun PocketLauncherTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors: ColorScheme = colorSchemeFor(context, darkTheme, dynamicColor)
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = Motion.scheme,
        typography = PocketTypography,
        content = content,
    )
}

/**
 * The colour scheme [PocketLauncherTheme] uses: the wallpaper's (API 31+, with [dynamicColor]) or the brand's, light or
 * [dark]. Not composable, so the icon cache can bake the same colours into icons off the main thread.
 */
fun colorSchemeFor(context: Context, dark: Boolean, dynamicColor: Boolean): ColorScheme = when {
    dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    dark -> DarkColors
    else -> LightColors
}

/** The user's theme settings as stored ([Prefs.ThemeMode], [Prefs.DynamicColor]). */
@Immutable
data class ThemeSettings(
    val mode: ThemeMode = Prefs.ThemeMode.default,
    val dynamicColor: Boolean = Prefs.DynamicColor.default,
)

/** [ThemeSettings] resolved against the system's dark setting: what [PocketLauncherTheme] should show. */
@Immutable
data class ResolvedTheme(val dark: Boolean, val dynamicColor: Boolean)

/**
 * The theme the user chose in Settings, followed live (from [io.github.ninock.pocketlauncher.AppGraph.theme]). Until
 * the settings have loaded it is the default: follow the system, wallpaper colours on.
 */
@Composable
fun rememberUserTheme(): ResolvedTheme {
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val stored by graph.theme.collectAsState()
    val settings = stored ?: ThemeSettings()
    val systemDark = isSystemInDarkTheme()
    return ResolvedTheme(dark = settings.mode.isDark(systemDark), dynamicColor = settings.dynamicColor)
}

/**
 * The window's own background in the theme's [ColorScheme.surfaceContainer] (the settings screens' surface), light or
 * [dark] as the user's theme is, not the system's night mode, which the user may have overridden: what shows before
 * Compose draws the first frame, and behind it. Safe to call again on every change.
 */
fun ComponentActivity.applyWindowBackground(dark: Boolean, dynamicColor: Boolean) {
    window.setBackgroundDrawable(colorSchemeFor(this, dark, dynamicColor).surfaceContainer.toArgb().toDrawable())
}

/**
 * Edge to edge with transparent bars whose icons suit [dark] (not the system's night mode, which the user may have
 * overridden). On 3-button navigation the system still draws its contrast scrim. Safe to call again on every change.
 */
fun ComponentActivity.applySystemBars(dark: Boolean) {
    val style = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
}
