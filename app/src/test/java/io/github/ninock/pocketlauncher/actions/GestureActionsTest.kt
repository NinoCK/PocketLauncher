package io.github.ninock.pocketlauncher.actions

import androidx.compose.ui.unit.IntRect
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.gestures.GestureAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GestureActionsTest {
    private val mail = AppKey("com.mail", "com.mail.Main", 10)
    private val bounds = IntRect(1, 2, 30, 40)

    @Test fun nothing_runsNothing() {
        assertNull(GestureAction.None.toAction())
        assertNull("not even with a launch origin", GestureAction.None.toAction(bounds))
    }

    @Test fun eachOfTheLaunchersOwnActions_runsItsAction() {
        assertEquals(Action.LockScreen, GestureAction.LockScreen.toAction())
        assertEquals(Action.OpenNotifications, GestureAction.Notifications.toAction())
        assertEquals(Action.OpenQuickSettings, GestureAction.QuickSettings.toAction())
        assertEquals("search opens empty, as the pill does", Action.OpenSearch(), GestureAction.Search.toAction())
        assertEquals(Action.OpenDrawer, GestureAction.AppDrawer.toAction())
        assertEquals(Action.OpenPanel, GestureAction.Panel.toAction())
        assertEquals(Action.OpenRecents, GestureAction.RecentApps.toAction())
        assertEquals(Action.ToggleFlashlight, GestureAction.Flashlight.toAction())
        assertEquals(Action.EditHome, GestureAction.EditHome.toAction())
        assertEquals("settings open at their root", Action.OpenSettings(), GestureAction.LauncherSettings.toAction())
    }

    @Test fun everyBuiltInAction_hasAnActionExceptNothing() {
        GestureAction.builtIn.forEach { action ->
            assertEquals("$action", action != GestureAction.None, action.toAction() != null)
        }
    }

    @Test fun anAppOrShortcut_scalesUpFromTheGivenBounds_orFromNowhere() {
        assertEquals(Action.LaunchApp(mail, bounds), GestureAction.OpenApp(mail).toAction(bounds))
        assertEquals(Action.LaunchApp(mail, null), GestureAction.OpenApp(mail).toAction())
        val shortcut = GestureAction.OpenShortcut("com.mail", "compose", 10, "Compose")
        assertEquals(Action.LaunchShortcut("com.mail", "compose", 10, bounds), shortcut.toAction(bounds))
        assertEquals("the label only names the choice, it isn't launched", Action.LaunchShortcut("com.mail", "compose", 10, null), shortcut.toAction())
    }

    @Test fun theLaunchersOwnActions_ignoreBounds() {
        assertEquals(Action.OpenDrawer, GestureAction.AppDrawer.toAction(bounds))
    }
}
