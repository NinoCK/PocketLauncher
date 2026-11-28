package io.github.ninock.pocketlauncher.icons

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ninock.pocketlauncher.apps.AppCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.coroutineContext

@RunWith(AndroidJUnit4::class)
class IconCacheTest {
    @Test fun rendersOnceThenCaches() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = AppCatalog(ctx, this + Dispatchers.Default)
        val key = withTimeout(10_000) { catalog.state.first { it.loaded } }
            .apps.first { it.key.packageName == "com.android.settings" }.key
        val icons = IconCache(ctx, catalog)
        assertNull(icons.cached(key))
        val bmp = icons.load(key)!!
        assertEquals(icons.sizePx, bmp.width)
        assertEquals(icons.sizePx, bmp.height)
        assertSame(bmp, icons.cached(key))
        icons.evict("com.android.settings")
        assertNull(icons.cached(key))
        val fresh = icons.load(key)!!
        assertNotSame(bmp, fresh)
        assertSame(fresh, icons.cached(key))
        coroutineContext.cancelChildren()
    }
}
