package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuEntry.ADD_TO_STACK
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuEntry.EDIT_STACK
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuEntry.PADDING
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuEntry.RECONFIGURE
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuEntry.REMOVE
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuEntry.RESIZE
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuEntry.TO_BACK
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuEntry.TO_FRONT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetMenuTest {
    private fun entries(facts: WidgetMenuFacts) = widgetMenuRows(facts).map { it.entry }

    @Test fun aResizableWidget_offersResizePaddingAndRemove() {
        val rows = widgetMenuRows(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = false))
        assertEquals(listOf(RESIZE, PADDING, REMOVE), rows.map { it.entry })
        assertTrue(rows.all { it.enabled })
    }

    @Test fun resize_isAlwaysThere_greyedForAWidgetOfOneSize() {
        val rows = widgetMenuRows(WidgetMenuFacts(bound = true, resizable = false, reconfigurable = false))
        assertEquals(listOf(RESIZE, PADDING, REMOVE), rows.map { it.entry })
        assertFalse(rows.first { it.entry == RESIZE }.enabled)
    }

    @Test fun reconfigure_andStacking_whenTheyApply() {
        assertEquals(
            listOf(RESIZE, PADDING, RECONFIGURE, TO_FRONT, TO_BACK, REMOVE),
            entries(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = true, overlapping = true)),
        )
    }

    @Test fun aWidgetWhoseProviderIsGone_canOnlyBeRemoved() {
        assertEquals(listOf(REMOVE), entries(WidgetMenuFacts(bound = false, resizable = true, reconfigurable = true, overlapping = true)))
    }

    @Test fun locked_leavesOnlyReconfigure() {
        assertEquals(listOf(RECONFIGURE), entries(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = true, overlapping = true, locked = true)))
        assertEquals("nothing to show: home says it is locked instead", emptyList<WidgetMenuEntry>(), entries(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = false, locked = true)))
        assertEquals(emptyList<WidgetMenuEntry>(), entries(WidgetMenuFacts(bound = false, resizable = false, reconfigurable = false, locked = true)))
    }

    @Test fun aWidgetOnAPage_canBeStacked_aStackAlsoEdited() {
        assertEquals(
            listOf(RESIZE, PADDING, RECONFIGURE, ADD_TO_STACK, REMOVE),
            entries(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = true, stackable = true)),
        )
        assertEquals(
            listOf(RESIZE, PADDING, ADD_TO_STACK, EDIT_STACK, TO_FRONT, TO_BACK, REMOVE),
            entries(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = false, overlapping = true, stackable = true, stack = true)),
        )
        assertEquals("a placeholder joins nothing", listOf(REMOVE), entries(WidgetMenuFacts(bound = false, resizable = false, reconfigurable = false, stackable = true)))
    }

    @Test fun locked_aStackKeepsOnlyReconfigure() {
        assertEquals(
            listOf(RECONFIGURE),
            entries(WidgetMenuFacts(bound = true, resizable = true, reconfigurable = true, stackable = true, stack = true, locked = true)),
        )
    }

    @Test fun reconfigurable_withAConfigureActivity_declaredOrBeforeAndroid12() {
        assertTrue(widgetReconfigurable(hasConfigureActivity = true, declaresReconfigurable = true, sdk = 35))
        assertFalse("Android 12+: only when declared", widgetReconfigurable(hasConfigureActivity = true, declaresReconfigurable = false, sdk = 31))
        assertTrue("older versions: any configure activity", widgetReconfigurable(hasConfigureActivity = true, declaresReconfigurable = false, sdk = 30))
        assertFalse("no configure activity, nothing to show", widgetReconfigurable(hasConfigureActivity = false, declaresReconfigurable = true, sdk = 35))
        assertFalse(widgetReconfigurable(hasConfigureActivity = false, declaresReconfigurable = false, sdk = 29))
    }
}
