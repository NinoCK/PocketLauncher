package io.github.ninock.pocketlauncher.drawer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R

/**
 * The drawer's "new" mark (L9): a small dot in the theme's colour that sits before an app's label, for an app
 * installed in the last few days and not opened since. Beside the label, never on the icon, whose corner belongs to
 * the notification dot. A screen reader says "new" after the app's name.
 */
@Composable
fun NewAppDot(modifier: Modifier = Modifier) {
    val description = stringResource(R.string.a11y_new_app)
    Box(
        modifier
            .size(NewDotSize)
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .semantics { contentDescription = description },
    )
}

private val NewDotSize = 6.dp
