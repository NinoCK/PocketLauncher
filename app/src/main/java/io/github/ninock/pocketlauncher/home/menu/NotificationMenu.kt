package io.github.ninock.pocketlauncher.home.menu

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.notifications.ActiveNotification
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.notifications.LocalNotificationDots

/** Test tag of an app menu's notifications group (L1). */
const val MENU_NOTIFICATIONS_TAG = "menu_notifications"

/**
 * L1: the first group of [key]'s menu while notification dots are on and the app has notifications: a header (and how
 * many more there are past the ones shown), then its newest [MENU_NOTIFICATIONS], newest first, each its title and its
 * text on a line of their own. A tap opens one as the shade would (the menu closes); one that may be dismissed has a
 * button for it. It follows the notifications live: one that goes leaves the menu, and the group goes with the last.
 */
@Composable
fun MenuScope.NotificationsGroup(controller: HomeController, key: AppKey, icon: LayoutCoordinates?) {
    val source = LocalNotificationDots.current ?: return
    val shown by remember(source, key) { derivedStateOf { source.dots.value.newest(key, MENU_NOTIFICATIONS) } }
    val total by remember(source, key) { derivedStateOf { source.dots.value.size(key) } }
    if (shown.isEmpty()) return
    MenuGroup(Modifier.testTag(MENU_NOTIFICATIONS_TAG)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = NotificationsHeaderHeight)
                .padding(horizontal = MenuRowInset),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.menu_notifications),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val more = total - shown.size
            if (more > 0) {
                Text(
                    pluralStringResource(R.plurals.menu_notifications_more, more, more),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        shown.forEach { notification -> NotificationRow(controller, key, notification, icon) }
    }
}

/** One notification of an app's menu: its title and text; a tap opens it, its button (when clearable) dismisses it. */
@Composable
private fun MenuScope.NotificationRow(controller: HomeController, key: AppKey, notification: ActiveNotification, icon: LayoutCoordinates?) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = MenuItemHeight)
            .clickable(role = Role.Button) {
                dismiss()
                controller.openNotification(notification, key, icon)
            }
            .padding(start = MenuRowInset, end = if (notification.clearable) 4.dp else MenuRowInset, top = 6.dp, bottom = 6.dp)
            .testTag(MENU_ITEM_TAG_PREFIX + "notification"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (notification.title.isNotBlank()) {
                Text(
                    notification.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (notification.text.isNotBlank()) {
                Text(
                    notification.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (notification.clearable) {
            IconButton(onClick = { controller.dismissNotification(notification) }) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.menu_notification_dismiss, notification.title.ifBlank { notification.text }),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The most notifications an app's menu lists (L1): enough to see what waits, few enough to keep the menu small. */
private const val MENU_NOTIFICATIONS = 3

/** The header's least height, as the folder size group's. */
private val NotificationsHeaderHeight = 36.dp
