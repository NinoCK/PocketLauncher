package io.github.ninock.pocketlauncher.core.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLockTest {
    @Test fun unlocked_everythingIsAllowed() {
        HomeAction.entries.forEach { assertTrue(it.name, homeAllows(it, locked = false)) }
    }

    @Test fun locked_onlyWhatLeavesTheLayoutAlone() {
        val allowed = HomeAction.entries.filter { homeAllows(it, locked = true) }.toSet()
        assertEquals(
            setOf(
                HomeAction.LAUNCH,
                HomeAction.OPEN_FOLDER,
                HomeAction.SHORTCUTS,
                HomeAction.APP_INFO,
                HomeAction.UNINSTALL,
                HomeAction.WIDGET_RECONFIGURE,
                HomeAction.PIN_REQUEST,
                HomeAction.STACK_SWIPE,
            ),
            allowed,
        )
    }

    @Test fun locked_refusesEveryLayoutChangeTheOwnerListed() {
        // The brief's list: no edit mode, no dragging, no Remove, Hide or Edit, no widget Resize, Padding or Remove, no
        // folder size or rename, no panel card reordering or removal.
        val listed = listOf(
            HomeAction.EDIT_MODE,
            HomeAction.DRAG,
            HomeAction.REMOVE,
            HomeAction.HIDE,
            HomeAction.RENAME,
            HomeAction.WIDGET_RESIZE,
            HomeAction.WIDGET_PADDING,
            HomeAction.FOLDER_SIZE,
            HomeAction.FOLDER_RENAME,
            HomeAction.PANEL_REORDER,
            HomeAction.PANEL_REMOVE,
        )
        listed.forEach { assertTrue("$it is refused", !homeAllows(it, locked = true)) }
        // And what follows from "no way to change the layout by accident".
        listOf(HomeAction.ADD_TO_HOME, HomeAction.PIN_SHORTCUT, HomeAction.MOVE, HomeAction.ADD_WIDGET, HomeAction.WIDGET_STACKING, HomeAction.PANEL_ADD, HomeAction.PANEL_RESIZE)
            .forEach { assertTrue("$it is refused", !homeAllows(it, locked = true)) }
    }

    @Test fun locked_addPageIsRefused() {
        // I fix wave: edit mode's add-page slot wrote to the layout whatever the lock said.
        assertTrue(HomeAction.ADD_PAGE.changesLayout)
        assertTrue(!homeAllows(HomeAction.ADD_PAGE, locked = true))
        assertTrue(homeAllows(HomeAction.ADD_PAGE, locked = false))
    }

    @Test fun lockingCloses_everyModeOpenOnlyToChangeTheLayout() {
        val all = LayoutMode.entries.toSet()
        assertEquals("edit mode, a drag, the resize frame, the picker, a card's resize, the panel's edit mode", all, lockCloses(all, locked = true))
        LayoutMode.entries.forEach { mode ->
            assertEquals("$mode alone", setOf(mode), lockCloses(setOf(mode), locked = true))
            assertTrue("$mode changes the layout", mode.action.changesLayout)
        }
    }

    @Test fun unlocked_orNothingOpen_closesNothing() {
        assertEquals(emptySet<LayoutMode>(), lockCloses(LayoutMode.entries.toSet(), locked = false))
        assertEquals(emptySet<LayoutMode>(), lockCloses(emptySet(), locked = true))
    }

    @Test fun aLongPressOnEmptySpace_isEditMode_orTheLockedMessage() {
        assertEquals(EmptySpacePress.EDIT_MODE, emptySpacePress(locked = false))
        assertEquals(EmptySpacePress.LOCKED_MESSAGE, emptySpacePress(locked = true))
    }
}
