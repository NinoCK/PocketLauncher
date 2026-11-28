package io.github.ninock.pocketlauncher.core.home

import org.junit.Assert.assertEquals
import org.junit.Test

class LayerStackTest {
    @Test fun backClosesTopOnly() {
        val s = LayerStack().push(Layer.DRAWER).push(Layer.MENU)
        assertEquals(listOf(Layer.DRAWER), s.back().layers)
        assertEquals(emptyList<Layer>(), LayerStack().back().layers)
    }
    @Test fun pushExistingMovesToTop() =
        assertEquals(listOf(Layer.PANEL, Layer.DRAWER), LayerStack().push(Layer.DRAWER).push(Layer.PANEL).push(Layer.DRAWER).layers)
    @Test fun homePressedClosesTop_returnClearsAll() {
        val s = LayerStack().push(Layer.DRAWER).push(Layer.FOLDER)
        assertEquals(listOf(Layer.DRAWER), s.home(HomeEvent.PRESSED_ON_HOME).layers)
        assertEquals(emptyList<Layer>(), s.home(HomeEvent.RETURNED_TO_HOME).layers)
    }
}
