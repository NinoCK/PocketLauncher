package io.github.ninock.pocketlauncher.core.gestures

import io.github.ninock.pocketlauncher.core.apps.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureActionTest {
    private val camera = GestureAction.OpenApp(AppKey("com.example.camera", "com.example.camera.Main", 0))
    private val selfie = GestureAction.OpenShortcut("com.example.camera", "selfie", 10, "Selfie")

    @Test fun everyAction_readsBackAsItself() {
        val all = GestureAction.builtIn + camera + selfie +
            GestureAction.OpenShortcut("com.example.notes", "a/b%2F c", 0, "Notes / 50% off: Ελληνικά")
        all.forEach { assertEquals(it, GestureAction.decode(GestureAction.encode(it))) }
    }

    @Test fun theLaunchersOwnActions_areListedOnce_nothingFirst() {
        assertEquals(GestureAction.None, GestureAction.builtIn.first())
        assertEquals(GestureAction.builtIn.size, GestureAction.builtIn.toSet().size)
        assertEquals(11, GestureAction.builtIn.size)
        GestureAction.builtIn.forEach { assertTrue(it !is GestureAction.OpenApp && it !is GestureAction.OpenShortcut) }
    }

    @Test fun theEncoding_isCompact() {
        assertEquals("lock", GestureAction.encode(GestureAction.LockScreen))
        assertEquals("none", GestureAction.encode(GestureAction.None))
        assertEquals("app:com.example.camera/com.example.camera.Main#0", GestureAction.encode(camera))
        assertEquals("shortcut:com.example.camera/10/selfie/Selfie", GestureAction.encode(selfie))
        assertEquals(
            "shortcut:p/0/a%2Fb/50%25",
            GestureAction.encode(GestureAction.OpenShortcut("p", "a/b", 0, "50%")),
        )
    }

    @Test fun whatDoesntRead_isNull() {
        listOf(
            null,
            "",
            "LOCK",
            "teleport",
            "app:",
            "app:no-activity",
            "app:pkg/act#x",
            "shortcut:",
            "shortcut:pkg/0/id",
            "shortcut:pkg/0/id/label/more",
            "shortcut:/0/id/label",
            "shortcut:pkg/x/id/label",
            "shortcut:pkg/0//label",
            "shortcut:pkg/0/id%2/label",
            "shortcut:pkg/0/id%41/label",
            "shortcut:pkg/0/id/label%",
        ).forEach { assertNull(it, GestureAction.decode(it)) }
    }

    @Test fun lockAndRecents_alwaysNeedTheService_notificationsAndQuickSettings_onlyAsAFallback() {
        assertEquals(ServiceUse.ALWAYS, GestureAction.LockScreen.serviceUse)
        assertEquals(ServiceUse.ALWAYS, GestureAction.RecentApps.serviceUse)
        assertEquals(ServiceUse.FALLBACK, GestureAction.Notifications.serviceUse)
        assertEquals(ServiceUse.FALLBACK, GestureAction.QuickSettings.serviceUse)
        (GestureAction.builtIn - setOf(GestureAction.LockScreen, GestureAction.RecentApps, GestureAction.Notifications, GestureAction.QuickSettings) + camera + selfie)
            .forEach { assertEquals(it.toString(), ServiceUse.NONE, it.serviceUse) }
    }

    @Test fun the16Values_readBackAsTheSameActions() {
        // Swipe down was NOTIFICATIONS or SEARCH, double tap OFF or LOCK_SCREEN: enum names under the same keys.
        assertEquals(GestureAction.Notifications, HomeGesture.SWIPE_DOWN.read("NOTIFICATIONS"))
        assertEquals(GestureAction.Search, HomeGesture.SWIPE_DOWN.read("SEARCH"))
        assertEquals(GestureAction.None, HomeGesture.DOUBLE_TAP.read("OFF"))
        assertEquals(GestureAction.LockScreen, HomeGesture.DOUBLE_TAP.read("LOCK_SCREEN"))
        // Only those two settings had them.
        assertEquals(GestureAction.EditHome, HomeGesture.PINCH_IN.read("SEARCH"))
        assertEquals(GestureAction.None, HomeGesture.TWO_FINGER_SWIPE_UP.read("LOCK_SCREEN"))
    }

    @Test fun aStoredAction_readsAsItself_anythingElseAsTheDefault() {
        HomeGesture.entries.forEach { gesture ->
            assertEquals(camera, gesture.read(GestureAction.encode(camera)))
            assertEquals(GestureAction.None, gesture.read("none"))
            assertEquals(gesture.default, gesture.read(null))
            assertEquals(gesture.default, gesture.read(""))
            assertEquals(gesture.default, gesture.read("from a newer version"))
        }
    }

    @Test fun theDefaults_areAsBefore_andPinchIn_editsHome() {
        assertEquals(GestureAction.Notifications, HomeGesture.SWIPE_DOWN.default)
        assertEquals(GestureAction.None, HomeGesture.DOUBLE_TAP.default)
        assertEquals(GestureAction.EditHome, HomeGesture.PINCH_IN.default)
        assertEquals(GestureAction.None, HomeGesture.PINCH_OUT.default)
        assertEquals(GestureAction.None, HomeGesture.TWO_FINGER_SWIPE_UP.default)
        assertEquals(GestureAction.None, HomeGesture.TWO_FINGER_SWIPE_DOWN.default)
        assertEquals(GestureAction.Notifications, HomeGesture.SWIPE_DOWN_RIGHT.default)
    }

    @Test fun theRightHalfsSwipeDown_doesWhatTheLeftDoes_untilItsOwnIsChosen() {
        // L18: unchosen (missing, empty, unreadable) it follows swipe down; chosen, even as Nothing, it is its own.
        val right = HomeGesture.SWIPE_DOWN_RIGHT
        assertEquals(HomeGesture.SWIPE_DOWN, right.follows)
        assertEquals(GestureAction.Search, right.read(null, followed = GestureAction.Search))
        assertEquals(GestureAction.Search, right.read("", followed = GestureAction.Search))
        assertEquals(GestureAction.Search, right.read("from a newer version", followed = GestureAction.Search))
        assertEquals(GestureAction.QuickSettings, right.read(GestureAction.encode(GestureAction.QuickSettings), GestureAction.Search))
        assertEquals(GestureAction.None, right.read("none", followed = GestureAction.Search))
        // 1.6's values were only ever stored under swipe down's own key.
        assertEquals(GestureAction.Notifications, right.read("SEARCH", followed = GestureAction.Notifications))
    }

    @Test fun onlyTheRightHalfsSwipeDown_followsAnotherGesture_andAFollowedActionMeansNothingToTheRest() {
        assertEquals(listOf(HomeGesture.SWIPE_DOWN_RIGHT), HomeGesture.entries.filter { it.follows != null })
        HomeGesture.entries.filter { it.follows == null }.forEach { gesture ->
            assertEquals(gesture.default, gesture.read(null, followed = camera))
        }
    }
}
