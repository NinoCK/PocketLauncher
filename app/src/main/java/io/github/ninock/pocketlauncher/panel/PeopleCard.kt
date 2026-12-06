package io.github.ninock.pocketlauncher.panel

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.ContactsContract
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.panel.MAX_PEOPLE
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.Person
import io.github.ninock.pocketlauncher.core.panel.firstName
import io.github.ninock.pocketlauncher.core.panel.initialOf
import io.github.ninock.pocketlauncher.core.panel.peopleOf
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MenuGroup
import io.github.ninock.pocketlauncher.home.menu.MenuItem
import io.github.ninock.pocketlauncher.home.menu.MenuScope

/** Test tag of a person on a people card: this prefix plus the person's id. */
const val PERSON_TAG_PREFIX = "person:"

/** Test tag of a people card's "Add person" button. */
const val PEOPLE_ADD_TAG = "people_add"

/**
 * The people card (L14): up to eight people as avatars with their first names, four to a row; a tap on one opens a
 * menu to call, message or open the contact. People come from the system's contact picker (see [PeopleStore]), so the
 * launcher holds no contacts permission. An empty card says so and has an "Add person" button; once it has people,
 * adding, removing and reordering them is in the card's edit mode, in the strip under it, like a widget's height bar.
 */
@Composable
internal fun PeopleCard(
    controller: PanelController,
    card: PanelCard,
    onLongPress: (PanelCard, LayoutCoordinates) -> Unit,
    moves: List<CustomAccessibilityAction>,
) {
    val people = remember(card.extras) { peopleOf(card) }
    val editing = LocalCardEdit.current?.editing == true
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.let { controller.addPerson(card.id, it) }
    }
    val pick = {
        try {
            // The reply grants this app that one phone row, until it is done with it: no READ_CONTACTS.
            picker.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
        } catch (_: ActivityNotFoundException) {
            controller.pickerMissing()
        }
    }
    PanelCardFrame(
        card,
        onLongPress,
        moves,
        footer = if (editing) {
            { PeopleEditor(controller, card, people, pick) }
        } else {
            null
        },
    ) {
        Column(Modifier.padding(CardPadding)) {
            CardHeading(rememberVectorPainter(Icons.Rounded.Person), stringResource(R.string.panel_card_people))
            if (people.isEmpty()) {
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.people_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (controller.state.allows(HomeAction.PANEL_ADD)) {
                    Spacer(Modifier.size(12.dp))
                    AddPersonButton(pick)
                }
            } else {
                Spacer(Modifier.size(4.dp))
                for (row in people.chunked(PEOPLE_PER_ROW)) {
                    Row(Modifier.fillMaxWidth()) {
                        for (person in row) PersonCell(controller, person, Modifier.weight(1f))
                        repeat(PEOPLE_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddPersonButton(onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.testTag(PEOPLE_ADD_TAG)) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.people_add))
    }
}

/** One person: the avatar over the first name; a tap opens their menu. */
@Composable
private fun PersonCell(controller: PanelController, person: Person, modifier: Modifier) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .testTag(PERSON_TAG_PREFIX + person.id)
            .onPlaced { coordinates[0] = it }
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.people_open_menu, person.name)) {
                coordinates[0]?.let(::rootBounds)?.let { controller.state.openMenu(controller.personMenu(person, it)) }
            }
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PersonAvatar(controller, person, AvatarSize)
        Spacer(Modifier.size(6.dp))
        Text(
            firstName(person.name),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** A person's saved photo in a circle, or their initial on a tonal circle when there is none. */
@Composable
private fun PersonAvatar(controller: PanelController, person: Person, size: Dp) {
    val photo: ImageBitmap? by produceState<ImageBitmap?>(null, person.id, person.hasPhoto) {
        value = if (person.hasPhoto) controller.sources.people.loadPhoto(person.id) else null
    }
    val shown = photo
    if (shown != null) {
        Image(shown, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size).clip(CircleShape))
    } else {
        Box(
            Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                initialOf(person.name),
                style = if (size >= AvatarSize) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/**
 * The people card's edit strip, under it while the panel is in edit mode: each person with a handle to drag them by
 * and a Remove, then "Add person" (until the card holds [MAX_PEOPLE]).
 */
@Composable
private fun PeopleEditor(
    controller: PanelController,
    card: PanelCard,
    people: List<Person>,
    pick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 12.dp)) {
        ReorderColumn(
            ids = remember(people) { people.map { it.id } },
            moveUp = stringResource(R.string.a11y_card_move_up),
            moveDown = stringResource(R.string.a11y_card_move_down),
            onReorder = { controller.reorderPeople(card.id, it) },
        ) { id, reorder ->
            val person = people.firstOrNull { it.id == id } ?: return@ReorderColumn
            Row(
                (if (reorder.lifted) reorder.row.background(MaterialTheme.colorScheme.surfaceContainerHighest) else reorder.row)
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(reorder.handle.requiredSize(48.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_drag_indicator), contentDescription = null)
                }
                PersonAvatar(controller, person, EditAvatarSize)
                Text(
                    person.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                )
                IconButton(onClick = { controller.removePerson(card.id, person.id) }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.people_remove, person.name))
                }
            }
        }
        if (people.size < MAX_PEOPLE && controller.state.allows(HomeAction.PANEL_ADD)) {
            Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) { AddPersonButton(pick) }
        }
    }
}

/** A person's menu: Call and Message with the number shown, and Contact when the picker gave a lookup URI. */
@Composable
fun MenuScope.PersonMenu(controller: PanelController, person: Person) {
    MenuGroup {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
            Text(person.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(person.number, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MenuItem(
            stringResource(R.string.people_call),
            rememberVectorPainter(Icons.Rounded.Call),
            onClick = {
                dismiss()
                controller.call(person)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "call"),
        )
        MenuItem(
            stringResource(R.string.people_message),
            painterResource(R.drawable.ic_message),
            onClick = {
                dismiss()
                controller.message(person)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "message"),
        )
        if (person.lookupUri != null) {
            MenuItem(
                stringResource(R.string.people_contact),
                rememberVectorPainter(Icons.Rounded.Person),
                onClick = {
                    dismiss()
                    controller.openContact(person)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "contact"),
            )
        }
    }
}

private const val PEOPLE_PER_ROW = 4
private val AvatarSize = 56.dp
private val EditAvatarSize = 36.dp
