package io.github.ninock.pocketlauncher.home.search

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.github.ninock.pocketlauncher.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** The height of search fields, and of the drawer's search button, which looks the same. */
val SearchFieldHeight: Dp = 56.dp

/**
 * Built-in search's field: a pill with the search pill's cookie badge, so it reads as the pill grown into a field.
 * Single line, no autocorrect; Enter (the keyboard's Search key, or a hardware Enter) runs [onSearch]. A clear button
 * shows while there is text. A field that isn't [enabled] can't take focus (the drawer's, while the drawer is away).
 */
@Composable
fun SearchField(
    state: TextFieldState,
    placeholder: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
) {
    TextField(
        state = state,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .height(SearchFieldHeight)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
        placeholder = { Text(placeholder, maxLines = 1) },
        leadingIcon = { SearchBadge() },
        trailingIcon = if (state.text.isEmpty()) {
            null
        } else {
            {
                IconButton(onClick = { state.clearText() }) {
                    Icon(rememberVectorPainter(Icons.Rounded.Close), contentDescription = stringResource(R.string.search_clear))
                }
            }
        },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Search,
        ),
        onKeyboardAction = { onSearch() },
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/**
 * Looks like [SearchField] but doesn't edit: the drawer's field while search goes to PocketSearch, where a tap opens
 * the overlay ([onClick]).
 */
@Composable
fun SearchFieldButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .fillMaxWidth()
            .height(SearchFieldHeight)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(Modifier.padding(start = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchBadge()
            Spacer(Modifier.width(12.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** The search pill's badge: the magnifier on a cookie-shaped plate. */
@Composable
private fun SearchBadge() {
    Box(
        Modifier
            .size(36.dp)
            .clip(MaterialShapes.Cookie4Sided.toShape())
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_search),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Keeps the keyboard up for the field behind [focusRequester] while [open], and puts it away as soon as [open] turns
 * false. Keyboards don't always come up when asked (a window that hasn't got focus yet, a keyboard that says yes and
 * stays down), so once the window has focus and the keyboard has had a moment, it checks that the keyboard is really
 * showing, and asks once more if not.
 */
@Composable
fun KeyboardWhileOpen(focusRequester: FocusRequester, open: Boolean) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val window = LocalWindowInfo.current
    val view = LocalView.current
    LaunchedEffect(open) {
        if (!open) {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
            return@LaunchedEffect
        }
        // The field is attached from the next frame on.
        withFrameNanos { }
        focusRequester.requestFocus()
        keyboard?.show()
        snapshotFlow { window.isWindowFocused }.first { it }
        delay(KEYBOARD_CHECK_MS)
        if (!imeShowing(view)) {
            focusRequester.requestFocus()
            val shown = view.context.findActivity()?.window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.ime()) }
            if (shown == null) keyboard?.show()
        }
    }
}

private fun imeShowing(view: View): Boolean = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** How long the keyboard gets to come up before it is checked. */
private const val KEYBOARD_CHECK_MS = 350L
