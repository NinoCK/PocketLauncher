package io.github.ninock.pocketlauncher.apps

import android.os.Process
import android.os.UserHandle
import android.os.UserManager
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun shownSerials_areThePersonalAndWorkProfilesOnly() = runBlocking {
        val c = AppCatalog(ctx, this + Dispatchers.Default)
        val users = ctx.getSystemService(UserManager::class.java)
        val profiles = c.profiles()
        assertTrue("never private space", profiles.all { it.kind == ProfileKind.PERSONAL || it.kind == ProfileKind.WORK })
        assertEquals(users.getSerialNumberForUser(Process.myUserHandle()), c.shownSerialOf(Process.myUserHandle()))
        // A profile the launcher doesn't show (here, one that doesn't exist) is never accepted for a pin request.
        assertNull(c.shownSerialOf(UserHandle.getUserHandleForUid(4_000 * 100_000)))
        // Every other profile of this user is either shown, or refused (private space on API 35+).
        for (user in users.userProfiles) {
            val shown = profiles.firstOrNull { it.user == user }
            assertEquals(shown?.serial, c.shownSerialOf(user))
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun launchMissingApp_returnsFalse() = runBlocking {
        val c = AppCatalog(ctx, this + Dispatchers.Default)
        assertFalse(c.launch(AppKey("com.example.missing", "com.example.missing.Main", 0), null, null))
        coroutineContext.cancelChildren()
    }
}
