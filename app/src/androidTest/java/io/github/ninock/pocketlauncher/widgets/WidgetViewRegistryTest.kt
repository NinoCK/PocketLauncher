package io.github.ninock.pocketlauncher.widgets

import android.view.View
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.home.widget.RegisteredView
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The widget view registry under real `AndroidView`s (spec §6.6): a widget's view is made once, re-attached after its
 * page was disposed (paging away beyond the kept pages and back) without "already has a parent", and never taken out
 * of the holder that took it over. Plain views stand in for widgets: no widget needs binding.
 */
class WidgetViewRegistryTest {
    @get:Rule val rule = createComposeRule()

    private val registry = WidgetViewRegistry<View>()
    private var made = 0

    private fun create(): View {
        made++
        // Widget views are made with the application context too.
        return TextView(ApplicationProvider.getApplicationContext()).apply { text = "widget" }
    }

    @Test fun pagingAwayAndBack_reattachesTheSameView_withoutThrowing() {
        lateinit var pager: PagerState
        rule.setContent {
            pager = rememberPagerState { 4 }
            // Only the page in view and one either side stay composed: page 0 is disposed from page 2 on.
            HorizontalPager(state = pager, beyondViewportPageCount = 1, modifier = Modifier.fillMaxSize()) { page ->
                Box(Modifier.fillMaxSize()) {
                    if (page == 0) RegisteredView(registry, WIDGET_ID, ::create, Modifier.size(100.dp))
                }
            }
        }
        rule.waitForIdle()
        val first = registry.peek(WIDGET_ID)
        assertNotNull(first)
        assertTrue(first!!.isAttachedToWindow)
        repeat(3) {
            rule.runOnIdle { runBlocking { pager.scrollToPage(3) } }
            rule.waitForIdle()
            assertTrue("page 0 was disposed: the view was let go", first.parent == null)
            rule.runOnIdle { runBlocking { pager.scrollToPage(0) } }
            rule.waitForIdle()
            assertTrue("shown again", first.isAttachedToWindow)
        }
        assertSame("the very same view", first, registry.peek(WIDGET_ID))
        assertEquals("made once", 1, made)
    }

    @Test fun recomposition_neverRecreatesTheView() {
        var tick by mutableIntStateOf(0)
        rule.setContent {
            Column {
                Text("tick $tick")
                RegisteredView(registry, WIDGET_ID, ::create, Modifier.size(100.dp)) { it.tag = tick }
            }
        }
        repeat(5) {
            rule.runOnIdle { tick++ }
            rule.waitForIdle()
        }
        assertEquals(1, made)
        assertEquals(5, registry.peek(WIDGET_ID)!!.tag)
    }

    @Test fun aViewTakenOverByANewHolder_staysThere_whenTheOldOneLetsGo() {
        var where by mutableStateOf(0)
        rule.setContent {
            Column {
                // The widget moves from one place to the other in a single frame (dropped on another page, say).
                Box(Modifier.size(100.dp)) { if (where == 0) RegisteredView(registry, WIDGET_ID, ::create, Modifier.size(100.dp)) }
                Box(Modifier.size(100.dp)) { if (where == 1) RegisteredView(registry, WIDGET_ID, ::create, Modifier.size(100.dp)) }
            }
        }
        rule.waitForIdle()
        val view = registry.peek(WIDGET_ID)!!
        val before = view.parent
        rule.runOnIdle { where = 1 }
        rule.waitForIdle()
        assertTrue("attached in its new place", view.isAttachedToWindow)
        assertTrue("under a new holder", view.parent != null && view.parent !== before)
        rule.runOnIdle { where = 0 }
        rule.waitForIdle()
        assertTrue(view.isAttachedToWindow)
        assertEquals(1, made)
    }

    @Test fun release_forgetsAndDetaches() {
        rule.setContent { RegisteredView(registry, WIDGET_ID, ::create, Modifier.size(100.dp)) }
        rule.waitForIdle()
        val view = registry.peek(WIDGET_ID)!!
        rule.runOnIdle { assertSame(view, registry.release(WIDGET_ID)) }
        assertTrue(view.parent == null)
        assertEquals(0, registry.size)
    }

    private companion object {
        const val WIDGET_ID = 7
    }
}
