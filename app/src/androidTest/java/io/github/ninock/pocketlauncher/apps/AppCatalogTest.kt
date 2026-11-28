package io.github.ninock.pocketlauncher.apps

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.coroutineContext

@RunWith(AndroidJUnit4::class)
class AppCatalogTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun listsSettingsApp() = runBlocking {
        val c = AppCatalog(ctx, this + Dispatchers.Default)
        val s = withTimeout(10_000) { c.state.first { it.loaded } }
        assertTrue(s.apps.any { it.key.packageName == "com.android.settings" && it.profile == ProfileKind.PERSONAL })
        assertNotNull(c.activityInfo(s.apps.first().key))
        coroutineContext.cancelChildren()
    }

    @Test
    fun launchMissingApp_returnsFalse() = runBlocking {
        val c = AppCatalog(ctx, this + Dispatchers.Default)
        assertFalse(c.launch(AppKey("com.example.missing", "com.example.missing.Main", 0), null, null))
        coroutineContext.cancelChildren()
    }
}
