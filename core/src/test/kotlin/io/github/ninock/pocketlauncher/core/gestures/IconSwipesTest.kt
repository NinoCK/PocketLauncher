package io.github.ninock.pocketlauncher.core.gestures

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class IconSwipesTest {
    private val maps = GestureAction.OpenApp(AppKey("com.example.maps", "com.example.maps.Main", 0))
    private val page = Container.Page("p1")
    private val app = LayoutItem("a", ItemKind.APP, page, target = ItemTarget.app(AppKey("com.example.mail", "Main", 0)))
    private val shortcut = LayoutItem("s", ItemKind.SHORTCUT, Container.Dock, target = ItemTarget.shortcut("com.example.mail", "inbox", 0))
    private val folder = LayoutItem("f", ItemKind.FOLDER, page)
    private val member = app.copy(id = "m", container = Container.Folder("f"))
    private val widget = LayoutItem("w", ItemKind.WIDGET, page)
    private val layout = Layout(listOf(Page("p1", 0)), listOf(app, shortcut, folder, member, widget))

    @Test fun anIconWithoutExtras_hasNone() {
        assertEquals(IconSwipes.NONE, IconSwipes.of(app))
        assertTrue(IconSwipes.of(app).isEmpty)
        SwipeDirection.entries.forEach { assertEquals(GestureAction.None, IconSwipes.NONE.action(it)) }
    }

    @Test fun setting_storesUnderItsKey_andReadsBack() {
        val up = setIconSwipe(layout, "a", SwipeDirection.UP, maps)
        val item = up.item("a")!!
        assertEquals(GestureAction.encode(maps), item.extras[IconSwipes.UP_KEY])
        assertEquals(IconSwipes(up = maps), IconSwipes.of(item))
        assertEquals(maps, IconSwipes.of(item).action(SwipeDirection.UP))
        assertEquals(GestureAction.None, IconSwipes.of(item).action(SwipeDirection.DOWN))
        assertFalse(IconSwipes.of(item).isEmpty)
        val both = setIconSwipe(up, "a", SwipeDirection.DOWN, GestureAction.Flashlight)
        assertEquals(IconSwipes(maps, GestureAction.Flashlight), IconSwipes.of(both.item("a")!!))
        // The dock's shortcut too.
        assertEquals(IconSwipes(down = GestureAction.Search), IconSwipes.of(setIconSwipe(layout, "s", SwipeDirection.DOWN, GestureAction.Search).item("s")!!))
    }

    @Test fun nothing_removesTheKey_andKeepsEveryOtherOne() {
        val other = layout.copy(items = layout.items.map { if (it.id == "a") it.copy(extras = mapOf("dots.off" to "1")) else it })
        val set = setIconSwipe(other, "a", SwipeDirection.UP, maps)
        assertEquals(setOf("dots.off", IconSwipes.UP_KEY), set.item("a")!!.extras.keys)
        val cleared = setIconSwipe(set, "a", SwipeDirection.UP, GestureAction.None)
        assertEquals(mapOf("dots.off" to "1"), cleared.item("a")!!.extras)
    }

    @Test fun nothingToChange_returnsTheSameLayout() {
        assertSame(layout, setIconSwipe(layout, "a", SwipeDirection.UP, GestureAction.None))
        assertSame(layout, setIconSwipe(layout, "missing", SwipeDirection.UP, maps))
        assertSame(layout, setIconSwipe(layout, "a", SwipeDirection.LEFT, maps))
        val set = setIconSwipe(layout, "a", SwipeDirection.UP, maps)
        assertSame(set, setIconSwipe(set, "a", SwipeDirection.UP, maps))
    }

    @Test fun foldersWidgetsAndFolderMembers_haveNone() {
        listOf("f", "w", "m").forEach { assertSame(it, layout, setIconSwipe(layout, it, SwipeDirection.UP, maps)) }
        // A member keeps what it had on home, unused until it leaves the folder.
        val stored = member.copy(extras = mapOf(IconSwipes.UP_KEY to GestureAction.encode(maps)))
        assertEquals(IconSwipes.NONE, IconSwipes.of(stored))
        assertEquals(IconSwipes(up = maps), IconSwipes.of(stored.copy(container = page)))
    }

    @Test fun anUnreadableValue_isNone() {
        val bad = app.copy(extras = mapOf(IconSwipes.UP_KEY to "teleport", IconSwipes.DOWN_KEY to "app:"))
        assertEquals(IconSwipes.NONE, IconSwipes.of(bad))
    }

    @Test fun anIconIsNotEmpty_withEitherSwipeSetAlone() {
        assertFalse(IconSwipes(down = GestureAction.Search).isEmpty)
        assertFalse(IconSwipes(up = GestureAction.Search).isEmpty)
        assertTrue(IconSwipes(GestureAction.None, GestureAction.None).isEmpty)
    }

    @Test fun sidewaysSwipes_haveNoActionOfTheirOwn_whateverIsSet() {
        val both = IconSwipes(maps, GestureAction.Flashlight)
        assertEquals(GestureAction.None, both.action(SwipeDirection.LEFT))
        assertEquals(GestureAction.None, both.action(SwipeDirection.RIGHT))
        assertEquals(maps, both.action(SwipeDirection.UP))
        assertEquals(GestureAction.Flashlight, both.action(SwipeDirection.DOWN))
    }

    @Test fun theActionsOfAnExtrasMap_areReadEachOnItsOwn_theOtherKeysIgnored() {
        val extras = mapOf(IconSwipes.DOWN_KEY to GestureAction.encode(maps), "dots.off" to "1")
        assertEquals(IconSwipes(down = maps), IconSwipes.of(extras))
        assertEquals(IconSwipes.NONE, IconSwipes.of(emptyMap()))
        assertEquals(IconSwipes(up = maps), IconSwipes.of(mapOf(IconSwipes.UP_KEY to GestureAction.encode(maps), IconSwipes.DOWN_KEY to "")))
    }

    @Test fun anIconInTheDockOrOnAPage_canHaveSwipes_aFolderMemberOrAWidgetCant() {
        assertTrue(IconSwipes.canHave(app))
        assertTrue(IconSwipes.canHave(shortcut))
        assertFalse(IconSwipes.canHave(member))
        assertFalse(IconSwipes.canHave(folder))
        assertFalse(IconSwipes.canHave(widget))
        assertTrue(IconSwipes.canHave(app.copy(container = Container.Dock)))
    }

    @Test fun withAction_forSidewaysDirections_returnsTheExtrasUntouched() {
        val extras = mapOf("a" to "b")
        assertSame(extras, IconSwipes.withAction(extras, SwipeDirection.LEFT, maps))
        assertSame(extras, IconSwipes.withAction(extras, SwipeDirection.RIGHT, GestureAction.None))
    }

    @Test fun withAction_storesEachDirectionUnderItsKey_andRemovesOnlyThatKey() {
        val both = IconSwipes.withAction(IconSwipes.withAction(emptyMap(), SwipeDirection.UP, maps), SwipeDirection.DOWN, GestureAction.Flashlight)
        assertEquals(setOf(IconSwipes.UP_KEY, IconSwipes.DOWN_KEY), both.keys)
        assertEquals(setOf(IconSwipes.DOWN_KEY), IconSwipes.withAction(both, SwipeDirection.UP, GestureAction.None).keys)
        assertEquals(setOf(IconSwipes.UP_KEY), IconSwipes.withAction(both, SwipeDirection.DOWN, GestureAction.None).keys)
    }

    @Test fun anotherActionReplacesTheFirst_onlyForThatItem() {
        val first = setIconSwipe(layout, "a", SwipeDirection.UP, maps)
        val second = setIconSwipe(first, "a", SwipeDirection.UP, GestureAction.Search)
        assertEquals(IconSwipes(up = GestureAction.Search), IconSwipes.of(second.item("a")!!))
        assertEquals(layout.item("s"), second.item("s"))
        assertEquals(layout.items.size, second.items.size)
    }
}
