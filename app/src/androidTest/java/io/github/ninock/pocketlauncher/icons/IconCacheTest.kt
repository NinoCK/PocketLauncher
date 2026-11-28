package io.github.ninock.pocketlauncher.icons

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.core.icons.IconShape
import io.github.ninock.pocketlauncher.core.icons.IconStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import androidx.compose.ui.graphics.asAndroidBitmap
import org.junit.runner.RunWith
import kotlin.coroutines.coroutineContext

/**
 * The icon pipeline on a real device: the cache renders once and keeps the icon until its package or the style
 * changes, and every shape renders a bitmap of the requested size, shaped (transparent where the shape isn't). It uses
 * its own icon settings, not the owner's, and an icon cache of its own on a temporary disk folder, so the owner's
 * cached icons are never touched.
 */
@RunWith(AndroidJUnit4::class)
class IconCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun rendersOnceThenCaches_andAStyleChangeRendersAgain() = runBlocking {
        val catalog = AppCatalog(context, this + Dispatchers.Default)
        val key = withTimeout(10_000) { catalog.state.first { it.loaded } }
            .apps.first { it.key.packageName == "com.android.settings" }.key
        val settings = MutableStateFlow(IconSettings(shape = IconShape.SYSTEM))
        val root = tmp.newFolder("icons")
        val icons = IconCache(context, catalog, this + Dispatchers.Default, settings, diskRoot = { root })
        assertNull(icons.cached(key))
        val bmp = withTimeout(10_000) { icons.load(key) }!!
        assertEquals(icons.sizePx, bmp.width)
        assertEquals(icons.sizePx, bmp.height)
        assertSame(bmp, icons.cached(key))
        icons.evict("com.android.settings")
        assertNull(icons.cached(key))
        val fresh = icons.load(key)!!
        assertNotSame(bmp, fresh)
        assertSame(fresh, icons.cached(key))
        // Another shape is another style: the memory cache is dropped and the next load renders in the new shape.
        val before = icons.style.value!!.signature
        settings.value = IconSettings(shape = IconShape.COOKIE_9)
        withTimeout(5_000) { icons.style.first { it?.shape == IconShape.COOKIE_9 } }
        assertNotEquals(before, icons.style.value!!.signature)
        assertNull(icons.cached(key))
        val shaped = icons.load(key)!!
        assertEquals(icons.sizePx, shaped.width)
        // The new shape reached the pixels: the scalloped outline leaves the corner empty.
        assertEquals("COOKIE_9's corner", 0, Color.alpha(shaped.asAndroidBitmap().getPixel(0, 0)))
        // Both styles were written to the test's own folder, one signature folder each.
        withTimeout(5_000) { while ((root.listFiles()?.size ?: 0) < 2) kotlinx.coroutines.delay(50) }
        assertEquals(2, root.listFiles()!!.count { it.isDirectory })
        coroutineContext.cancelChildren()
    }

    @Test fun everyShape_rendersABitmapOfTheRightSize_cutToTheShape() {
        val renderer = IconRenderer()
        val size = 144
        // An adaptive icon reshaped from its layers, and a legacy one on its plate.
        val adaptive = AdaptiveIconDrawable(ColorDrawable(Color.RED), InsetDrawable(ColorDrawable(Color.BLUE), 0.3f))
        val legacy = ColorDrawable(Color.GREEN).apply { setBounds(0, 0, 10, 10) }
        for (shape in IconShape.entries) {
            for (drawable in listOf(adaptive, legacy)) {
                val bitmap = renderer.render(drawable, style(shape, size))
                val what = "$shape ${drawable.javaClass.simpleName}"
                assertEquals(what, size, bitmap.width)
                assertEquals(what, size, bitmap.height)
                assertEquals(what, Bitmap.Config.ARGB_8888, bitmap.config)
                assertTrue("$what: drawn in the middle", Color.alpha(bitmap.getPixel(size / 2, size / 2)) == 255)
                // Every shape leaves the very corner empty (the device's own mask may be a square on some phones).
                if (shape != IconShape.SYSTEM) assertEquals("$what: shaped", 0, Color.alpha(bitmap.getPixel(0, 0)))
            }
        }
    }

    @Test fun themedIcons_tintTheMonochromeLayer_andLeaveOtherIconsAlone() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
        val renderer = IconRenderer()
        val size = 96
        val themed = style(IconShape.CIRCLE, size).copy(themed = true, themedBackground = Color.BLACK, themedForeground = Color.WHITE)
        val withMonochrome = AdaptiveIconDrawable(ColorDrawable(Color.RED), ColorDrawable(Color.RED), ColorDrawable(Color.WHITE))
        val centre = renderer.render(withMonochrome, themed).getPixel(size / 2, size / 2)
        assertEquals("the monochrome layer, tinted", Color.WHITE, centre)
        val without = AdaptiveIconDrawable(ColorDrawable(Color.RED), ColorDrawable(Color.RED))
        assertEquals("its own colours", Color.RED, renderer.render(without, themed).getPixel(size / 2, size / 2))
    }

    private fun style(shape: IconShape, size: Int) = IconStyle(
        shape = shape,
        themed = false,
        sizePx = size,
        densityDpi = context.resources.displayMetrics.densityDpi,
        night = false,
        plateColor = Color.LTGRAY,
        themedBackground = Color.DKGRAY,
        themedForeground = Color.WHITE,
    )
}
