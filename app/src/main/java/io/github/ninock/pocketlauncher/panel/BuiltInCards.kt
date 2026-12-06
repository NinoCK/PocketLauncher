package io.github.ninock.pocketlauncher.panel

import android.Manifest
import android.text.format.DateUtils
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.UpcomingEvent
import io.github.ninock.pocketlauncher.core.panel.dayOf
import io.github.ninock.pocketlauncher.core.panel.dayOffset
import java.time.ZoneId

const val MEDIA_ACCESS_TAG = "media_access"
const val CALENDAR_ACCESS_TAG = "calendar_access"

/**
 * The media card (spec §6.7): what plays, with its artwork, title, artist and controls; a tap on it opens the
 * player. Without notification access (which reading media sessions needs) it explains, and its button opens the
 * system's notification access settings. Its source connects only while [active].
 */
@Composable
internal fun MediaCard(
    controller: PanelController,
    card: PanelCard,
    active: Boolean,
    onLongPress: (PanelCard, LayoutCoordinates) -> Unit,
    moves: List<CustomAccessibilityAction>,
) {
    val media = controller.sources.media
    ConnectWhileShown(active, media, media::connect, media::disconnect)
    val state by media.state.collectAsStateWithLifecycle()
    PanelCardFrame(card, onLongPress, moves) {
        when (val shown = state) {
            MediaState.NoAccess -> Column(Modifier.padding(CardPadding)) {
                CardHeading(painterResource(R.drawable.ic_music_note), stringResource(R.string.panel_card_media))
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.panel_media_access_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = { controller.run(Action.OpenNotificationAccess, R.string.settings_no_app) },
                    modifier = Modifier.testTag(MEDIA_ACCESS_TAG),
                ) { Text(stringResource(R.string.panel_media_access_button)) }
            }
            is MediaState.Active -> PlayingRow(controller, shown.info)
            MediaState.Idle, MediaState.Unknown -> Row(Modifier.padding(CardPadding), verticalAlignment = Alignment.CenterVertically) {
                Artwork(null)
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.panel_media_idle), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PlayingRow(controller: PanelController, info: MediaInfo) {
    val media = controller.sources.media
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.panel_media_open)) { controller.run(Action.OpenMediaSession, R.string.launch_failed) }
            .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(info)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                info.title ?: info.appLabel ?: stringResource(R.string.panel_media_unknown_title),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = listOfNotNull(info.artist, info.appLabel?.takeIf { info.title != null }).joinToString(" · ")
            if (subtitle.isNotEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = media::previous, enabled = info.canPrevious) {
            Icon(painterResource(R.drawable.ic_skip_previous), contentDescription = stringResource(R.string.panel_media_previous))
        }
        FilledIconButton(
            onClick = media::playPause,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()),
        ) {
            if (info.playing) {
                Icon(painterResource(R.drawable.ic_pause), contentDescription = stringResource(R.string.panel_media_pause))
            } else {
                Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.panel_media_play))
            }
        }
        IconButton(onClick = media::next, enabled = info.canNext) {
            Icon(painterResource(R.drawable.ic_skip_next), contentDescription = stringResource(R.string.panel_media_next))
        }
    }
}

/** The artwork, or a soft Expressive cookie with a note when there is none. */
@Composable
private fun Artwork(info: MediaInfo?) {
    val art = info?.artwork
    if (art != null) {
        Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(ArtSize).clip(MaterialTheme.shapes.large))
    } else {
        Box(
            Modifier.size(ArtSize).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_music_note), contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

/**
 * The calendar card (spec §6.7): the next 7 days, at most 5 events, under day headings; a tap on an event opens it,
 * a tap on the heading opens the calendar. Without `READ_CALENDAR` it explains, and its button asks for it (or, once
 * refused for good, opens the launcher's App info, where it can still be given). Its source connects only while
 * [active].
 */
@Composable
internal fun CalendarCard(
    controller: PanelController,
    card: PanelCard,
    active: Boolean,
    onLongPress: (PanelCard, LayoutCoordinates) -> Unit,
    moves: List<CustomAccessibilityAction>,
) {
    val calendar = controller.sources.calendar
    ConnectWhileShown(active, calendar, calendar::connect, calendar::disconnect)
    val state by calendar.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    var refusedForGood by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            calendar.refresh()
        } else {
            // Asked and refused, and Android won't ask again: only App info can give it now.
            refusedForGood = activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_CALENDAR)
        }
    }
    PanelCardFrame(card, onLongPress, moves) {
        Column(Modifier.padding(CardPadding)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClickLabel = stringResource(R.string.panel_calendar_open)) {
                        controller.run(Action.OpenCalendar(System.currentTimeMillis()), R.string.settings_no_app)
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CardHeading(rememberVectorPainter(Icons.Rounded.DateRange), stringResource(R.string.panel_card_calendar))
            }
            when (val shown = state) {
                CalendarState.NoPermission -> {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.panel_calendar_access_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(
                        onClick = {
                            if (refusedForGood) {
                                controller.run(Action.OpenLauncherAppInfo, R.string.settings_no_app)
                            } else {
                                request.launch(Manifest.permission.READ_CALENDAR)
                            }
                        },
                        modifier = Modifier.testTag(CALENDAR_ACCESS_TAG),
                    ) {
                        Text(stringResource(if (refusedForGood) R.string.panel_calendar_access_settings else R.string.panel_calendar_access_button))
                    }
                }
                is CalendarState.Events -> if (shown.events.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.panel_calendar_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    EventList(controller, shown.events, shown.now, shown.zone)
                }
                CalendarState.Unreadable -> {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.panel_calendar_unreadable), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                CalendarState.Unknown -> Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun EventList(controller: PanelController, events: List<UpcomingEvent>, now: Long, zone: ZoneId) {
    val context = LocalContext.current
    val byDay = events.groupBy { dayOffset(it, now, zone) }.toSortedMap()
    for ((offset, day) in byDay) {
        val label = when (offset) {
            0 -> stringResource(R.string.panel_calendar_today)
            1 -> stringResource(R.string.panel_calendar_tomorrow)
            else -> {
                val millis = dayOf(now, zone, offset).atStartOfDay(zone).toInstant().toEpochMilli()
                DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR or DateUtils.FORMAT_ABBREV_ALL)
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
        )
        for (event in day) {
            val time = if (event.allDay) {
                stringResource(R.string.panel_calendar_all_day)
            } else {
                DateUtils.formatDateRange(context, event.start, event.end, DateUtils.FORMAT_SHOW_TIME)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { controller.run(Action.OpenCalendarEvent(event), R.string.settings_no_app) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(event.color?.let { Color(it) } ?: MaterialTheme.colorScheme.primary),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        event.title.ifEmpty { stringResource(R.string.panel_calendar_no_title) },
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val detail = listOfNotNull(time, event.location).joinToString(" · ")
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A card's heading: its icon and name. */
@Composable
internal fun CardHeading(icon: Painter, title: String) {
    Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
    }
}

internal val CardPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 16.dp)
private val ArtSize = 56.dp
