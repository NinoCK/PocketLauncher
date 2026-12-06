package io.github.ninock.pocketlauncher.home.edit

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.core.look.AccentColor
import io.github.ninock.pocketlauncher.home.PillSidePadding
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * Edit mode's bar on a narrow phone (360 dp, narrower than the owner's), at the normal font size, in every language
 * the app speaks: each of the three buttons shows its icon over its whole label, in at most two lines, at the label
 * style's own size; the buttons are equally wide and tall, and well past 48 dp. The owner's phone showed "Wi…", "Wal…"
 * and "Ho…".
 */
class EditModeBarTest {
    @get:Rule val rule = createComposeRule()

    private val tags = listOf("widgets", "wallpaper", "settings")

    @Test fun everyLabel_showsInFull_inEveryLanguage() {
        var language by mutableStateOf("en")
        var labelSize = TextUnit.Unspecified
        rule.setContent {
            InLanguage(language) {
                PocketLauncherTheme(darkTheme = false, accent = AccentColor.INDIGO) {
                    labelSize = MaterialTheme.typography.labelMedium.fontSize
                    Box(Modifier.width(PHONE_WIDTH)) {
                        // The workspace's own side padding around the bar.
                        EditModeBar(ActionRunner { true }, onFailed = {}, modifier = Modifier.padding(horizontal = PillSidePadding))
                    }
                }
            }
        }
        for (each in listOf("en", "el", "fr")) {
            language = each
            rule.waitForIdle()
            tags.forEach { tag ->
                val layout = labelLayout(tag)
                val text = layout.layoutInput.text.text
                assertFalse("$each $tag \"$text\" overflows", layout.hasVisualOverflow)
                assertTrue("$each $tag \"$text\" takes ${layout.lineCount} lines", layout.lineCount <= 2)
                assertFalse("$each $tag \"$text\" is ellipsised", layout.isLineEllipsized(layout.lineCount - 1))
                assertEquals("$each $tag \"$text\" was set smaller to fit", labelSize, layout.layoutInput.style.fontSize)
            }
            val buttons = tags.map { rule.onNodeWithTag(EDIT_BUTTON_TAG_PREFIX + it).fetchSemanticsNode().boundsInRoot }
            val minTouch = with(rule.density) { 48.dp.toPx() }
            buttons.forEach { bounds ->
                assertEquals("$each: equal widths", buttons[0].width, bounds.width, 1f)
                assertEquals("$each: equal heights", buttons[0].height, bounds.height, 1f)
                assertTrue("$each: a 48 dp touch target", bounds.height >= minTouch && bounds.width >= minTouch)
            }
        }
    }

    private fun labelLayout(tag: String): TextLayoutResult {
        val node = rule.onNodeWithTag(EDIT_LABEL_TAG_PREFIX + tag, useUnmergedTree = true).fetchSemanticsNode()
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        assertNotNull("label $tag has no text layout", action)
        val results = mutableListOf<TextLayoutResult>()
        action!!(results)
        return results.single()
    }

    /** [content] in [language]'s strings, at the normal font size whatever the phone's is. */
    @Composable
    private fun InLanguage(language: String, content: @Composable () -> Unit) {
        val base = LocalContext.current
        val localized = remember(base, language) { localized(base, language) }
        CompositionLocalProvider(
            LocalContext provides localized,
            LocalResources provides localized.resources,
            LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f),
            content = content,
        )
    }

    /** [base] (the test's activity, with its theme) speaking [language], at the normal font size. */
    private fun localized(base: Context, language: String): Context {
        val config = Configuration(base.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(language))
            fontScale = 1f
        }
        return base.createConfigurationContext(config)
    }

    private companion object {
        val PHONE_WIDTH = 360.dp
    }
}
