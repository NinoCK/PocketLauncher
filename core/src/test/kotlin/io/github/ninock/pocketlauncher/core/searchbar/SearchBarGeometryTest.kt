package io.github.ninock.pocketlauncher.core.searchbar

import io.github.ninock.pocketlauncher.core.home.PagePoint
import io.github.ninock.pocketlauncher.core.home.pagesRaise
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchBarGeometryTest {
    private val slot = 228f

    @Test fun theSlot_isAboveThePagesAtTheTop_belowTheDockAtTheBottom_andNowhereWhenHidden() {
        assertEquals(BarSlots(above = slot, below = 0f), barSlots(SearchBarPosition.TOP, shown = true, slot))
        assertEquals(BarSlots(above = 0f, below = slot), barSlots(SearchBarPosition.BOTTOM, shown = true, slot))
        assertEquals(BarSlots(0f, 0f), barSlots(SearchBarPosition.TOP, shown = false, slot))
        assertEquals(BarSlots(0f, 0f), barSlots(SearchBarPosition.BOTTOM, shown = false, slot))
    }

    @Test fun theSlotTakesTheSameRoom_whereverItIs_soTheGridNeverChanges() {
        val top = barSlots(SearchBarPosition.TOP, true, slot)
        val bottom = barSlots(SearchBarPosition.BOTTOM, true, slot)
        assertEquals(top.above + top.below, bottom.above + bottom.below, 0f)
    }

    @Test fun editModesBar_takesTheSearchBarsPlace_orTheBottomWhileItIsHidden() {
        assertEquals(SearchBarPosition.TOP, editBarPosition(SearchBarPosition.TOP, shown = true))
        assertEquals(SearchBarPosition.BOTTOM, editBarPosition(SearchBarPosition.BOTTOM, shown = true))
        assertEquals(SearchBarPosition.BOTTOM, editBarPosition(SearchBarPosition.TOP, shown = false))
    }

    @Test fun aDrag_needsLessClearance_underABarAtTheTop() {
        // 60 dp of clearance under the Remove and Uninstall targets, a 76 dp slot at the top: nothing more needed.
        assertEquals(0f, dragClearance(SearchBarPosition.TOP, true, slot = 76f, clearance = 60f), 0f)
        assertEquals(20f, dragClearance(SearchBarPosition.TOP, true, slot = 40f, clearance = 60f), 0f)
        assertEquals(60f, dragClearance(SearchBarPosition.BOTTOM, true, slot = 76f, clearance = 60f), 0f)
        assertEquals(60f, dragClearance(SearchBarPosition.TOP, false, slot = 76f, clearance = 60f), 0f)
    }

    @Test fun aTallEditBar_liftsTheDockAtTheBottom_andHangsOverThePagesAtTheTop() {
        assertEquals(EditBarRoom(dockLift = 24f, hang = 0f), editBarRoom(SearchBarPosition.BOTTOM, overflow = 24f, progress = 1f))
        assertEquals(EditBarRoom(dockLift = 0f, hang = 24f), editBarRoom(SearchBarPosition.TOP, overflow = 24f, progress = 1f))
        assertEquals(EditBarRoom(dockLift = 0f, hang = 12f), editBarRoom(SearchBarPosition.TOP, overflow = 24f, progress = 0.5f))
        // Never below nothing: a bar no taller than its slot, or no progress.
        assertEquals(EditBarRoom(0f, 0f), editBarRoom(SearchBarPosition.TOP, overflow = -5f, progress = 1f))
        assertEquals(EditBarRoom(0f, 0f), editBarRoom(SearchBarPosition.BOTTOM, overflow = 24f, progress = -0.1f))
    }

    @Test fun thePages_moveDownOnlyWhenTheHangOutgrowsTheirShrink_mirroringTheirRise() {
        val origin = PagePoint(0.5f, 0.3f)
        // 1600 px of pages at 85 %: their top edge comes 72 px down by itself.
        assertEquals(0f, pagesDrop(0.85f, origin, 1600f, hang = 60f), 0.01f)
        assertEquals(28f, pagesDrop(0.85f, origin, 1600f, hang = 100f), 0.01f)
        // At full size the whole hang moves them.
        assertEquals(40f, pagesDrop(1f, origin, 1600f, hang = 40f), 0.01f)
        // The mirror of the bottom: about a pivot at 0.7 the drop equals the rise about 0.3.
        assertEquals(pagesRaise(0.85f, origin, 1600f, 200f), pagesDrop(0.85f, PagePoint(0.5f, 0.7f), 1600f, 200f), 0.01f)
    }
}
