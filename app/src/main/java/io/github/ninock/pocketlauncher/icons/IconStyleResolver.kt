package io.github.ninock.pocketlauncher.icons

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.AnyThread
import androidx.compose.ui.graphics.toArgb
import io.github.ninock.pocketlauncher.core.icons.IconShape
import io.github.ninock.pocketlauncher.core.icons.IconStyle
import io.github.ninock.pocketlauncher.core.icons.ThemedIconMode
import io.github.ninock.pocketlauncher.ui.theme.colorSchemeFor
import kotlin.math.ceil
import kotlin.math.max

/**
 * Works out the [IconStyle] the icon settings and the current configuration call for (spec §6.5): the shape and
 * themed icons, the size (never below [IconCache.BASE_DP]) at the density read now, the theme's darkness against the
 * system's night mode, the colours the plates and themed icons take, and, for the System shape, the device's
 * adaptive-icon mask, fingerprinted once per configuration (a system icon-shape overlay changes it), and (L4) the
 * chosen icon pack's version. Thread-safe.
 */
internal class IconStyleResolver(context: Context) {
    private val app = context.applicationContext
    private val lock = Any()

    /** The configuration the mask was last fingerprinted in, and its fingerprint. Guarded by [lock]. */
    private var maskConfiguration: Configuration? = null
    private var maskFingerprint = 0

    /** 56dp at the current density: the drawer's icon size and the smallest size icons are rendered at. */
    @AnyThread
    fun basePx(): Int = (IconCache.BASE_DP * app.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    @AnyThread
    fun resolve(settings: IconSettings, wantedSizeDp: Float): IconStyle {
        val resources = app.resources
        val metrics = resources.displayMetrics
        val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val dark = settings.theme.mode.isDark(systemDark)
        val scheme = colorSchemeFor(app, dark, settings.theme.dynamicColor)
        return IconStyle(
            shape = settings.shape,
            // Monochrome layers exist from Android 13; generated themed icons follow them there, and only there.
            themed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) settings.themed else ThemedIconMode.OFF,
            sizePx = max(basePx(), ceil(wantedSizeDp * metrics.density).toInt()),
            densityDpi = metrics.densityDpi,
            night = dark,
            plateColor = scheme.surfaceContainerHighest.toArgb(),
            themedBackground = scheme.primaryContainer.toArgb(),
            themedForeground = scheme.onPrimaryContainer.toArgb(),
            maskFingerprint = if (settings.shape == IconShape.SYSTEM) mask() else 0,
            pack = settings.pack?.stamp,
            styleUnthemed = settings.pack?.styleUnthemed == true,
        )
    }

    /** The device's mask fingerprint, worked out again only when the configuration has changed. */
    private fun mask(): Int = synchronized(lock) {
        val configuration = app.resources.configuration
        if (maskConfiguration != configuration) {
            maskFingerprint = IconShapes.systemMaskFingerprint()
            maskConfiguration = Configuration(configuration)
        }
        maskFingerprint
    }
}
