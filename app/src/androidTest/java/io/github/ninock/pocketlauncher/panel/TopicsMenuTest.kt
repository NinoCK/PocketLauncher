package io.github.ninock.pocketlauncher.panel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.core.news.Topic
import io.github.ninock.pocketlauncher.core.news.TopicChoice
import io.github.ninock.pocketlauncher.core.news.inOrder
import io.github.ninock.pocketlauncher.core.news.withTopic
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MenuLayer
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import io.github.ninock.pocketlauncher.home.rememberHomeState
import io.github.ninock.pocketlauncher.news.NewsState
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/** The News tab's topic picker, in its menu: topics are switched, dragged by their handles, and synced or not. */
class TopicsMenuTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var state: HomeState

    private var news by mutableStateOf(
        NewsState(
            choices = listOf("Top stories", "World", "Politics", "Business", "Technology", "Science & environment", "Health", "Sports", "Culture")
                .mapIndexed { i, label -> TopicChoice(Topic("T$i", label, i), enabled = i != 2) },
        ),
    )

    private fun order() = news.choices.map { it.topic.id }

    private fun row(tag: String) = rule.onNodeWithTag(MENU_ITEM_TAG_PREFIX + tag)

    private fun show() {
        rule.setContent {
            PocketLauncherTheme(darkTheme = true) {
                state = rememberHomeState()
                Box(Modifier.fillMaxSize()) { MenuLayer(state) }
            }
        }
        rule.runOnIdle {
            state.openMenu(
                MenuRequest(Rect(950f, 300f, 1080f, 430f), width = TopicsMenuWidth) {
                    TopicsMenu(
                        news,
                        onSynced = { news = news.copy(synced = it) },
                        onTopic = { id, on -> news = news.copy(choices = withTopic(news.choices, id, on)) },
                        onOrder = { news = news.copy(choices = inOrder(news.choices, it)) },
                    )
                },
            )
        }
        rule.waitForIdle()
    }

    @Test fun topicsAreSwitched_draggedAndSynced() {
        show()
        row("topic_T0").performTouchInput {
            down(Offset(28.dp.toPx(), centerY))
            repeat(12) { moveBy(Offset(0f, height * 2.3f / 12)) }
        }
        rule.waitForIdle()
        assertEquals("nothing is saved until it is let go", "T0", order().first())
        row("topic_T0").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(listOf("T1", "T2", "T0", "T3"), order().take(4))
        row("topic_T2").performClick()
        rule.runOnIdle { assertEquals(true, news.choices.first { it.topic.id == "T2" }.enabled) }
        row("topics_sync").performClick()
        rule.runOnIdle { assertFalse(news.synced) }
    }
}
