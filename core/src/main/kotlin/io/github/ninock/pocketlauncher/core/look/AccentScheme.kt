package io.github.ninock.pocketlauncher.core.look

import com.materialkolor.dynamiccolor.ColorSpec.SpecVersion
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import com.materialkolor.scheme.SchemeTonalSpot

/**
 * A full Material 3 colour scheme as ARGB integers, one per role of Compose's `ColorScheme`, so `:core` stays free of
 * Compose and the app turns it into a `ColorScheme` in one place.
 */
data class SchemeColors(
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val inversePrimary: Int,
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val onTertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val error: Int,
    val onError: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val surfaceTint: Int,
    val inverseSurface: Int,
    val inverseOnSurface: Int,
    val outline: Int,
    val outlineVariant: Int,
    val scrim: Int,
    val surfaceBright: Int,
    val surfaceDim: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
)

/**
 * The Material 3 scheme of [seed] (ARGB), light or [dark]: the tonal palettes of Google's Material Color Utilities'
 * Tonal Spot scheme (the 2021 spec, what Android 12 to 14 build the wallpaper's colours with: primary and tertiary
 * from the seed's hue, a muted secondary and neutrals), read at the tones the Material 3 baseline scheme gives each
 * role. Nothing is tinted by hand: every colour is a tone of one of the palettes, so contrast between a role and its
 * "on" colour is what Material guarantees (tone 40 against 100, 80 against 20, and so on).
 */
fun accentScheme(seed: Int, dark: Boolean): SchemeColors {
    val scheme = SchemeTonalSpot(Hct.fromInt(seed), dark, contrastLevel = 0.0, specVersion = SpecVersion.SPEC_2021)
    val primary = scheme.primaryPalette
    val secondary = scheme.secondaryPalette
    val tertiary = scheme.tertiaryPalette
    val neutral = scheme.neutralPalette
    val neutralVariant = scheme.neutralVariantPalette
    val error = scheme.errorPalette
    fun TonalPalette.at(lightTone: Int, darkTone: Int) = tone(if (dark) darkTone else lightTone)
    // Tones as the baseline Material 3 scheme assigns them: (light, dark).
    val primaryTone = primary.at(40, 80)
    return SchemeColors(
        primary = primaryTone,
        onPrimary = primary.at(100, 20),
        primaryContainer = primary.at(90, 30),
        onPrimaryContainer = primary.at(10, 90),
        inversePrimary = primary.at(80, 40),
        secondary = secondary.at(40, 80),
        onSecondary = secondary.at(100, 20),
        secondaryContainer = secondary.at(90, 30),
        onSecondaryContainer = secondary.at(10, 90),
        tertiary = tertiary.at(40, 80),
        onTertiary = tertiary.at(100, 20),
        tertiaryContainer = tertiary.at(90, 30),
        onTertiaryContainer = tertiary.at(10, 90),
        error = error.at(40, 80),
        onError = error.at(100, 20),
        errorContainer = error.at(90, 30),
        onErrorContainer = error.at(10, 90),
        background = neutral.at(98, 6),
        onBackground = neutral.at(10, 90),
        surface = neutral.at(98, 6),
        onSurface = neutral.at(10, 90),
        surfaceVariant = neutralVariant.at(90, 30),
        onSurfaceVariant = neutralVariant.at(30, 80),
        surfaceTint = primaryTone,
        inverseSurface = neutral.at(20, 90),
        inverseOnSurface = neutral.at(95, 20),
        outline = neutralVariant.at(50, 60),
        outlineVariant = neutralVariant.at(80, 30),
        scrim = neutral.tone(0),
        surfaceBright = neutral.at(98, 24),
        surfaceDim = neutral.at(87, 6),
        surfaceContainerLowest = neutral.at(100, 4),
        surfaceContainerLow = neutral.at(96, 10),
        surfaceContainer = neutral.at(94, 12),
        surfaceContainerHigh = neutral.at(92, 17),
        surfaceContainerHighest = neutral.at(90, 22),
    )
}
