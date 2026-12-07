package io.github.ninock.pocketlauncher.home

import androidx.compose.runtime.Immutable
import io.github.ninock.pocketlauncher.apps.CatalogState
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.backup.pendingWidgetSerial
import io.github.ninock.pocketlauncher.core.gestures.IconSwipes
import io.github.ninock.pocketlauncher.core.icons.IconRef
import io.github.ninock.pocketlauncher.core.icons.customIconOf
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.FittedLayout
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.shownMember

/** A shortcut placed on home, as [io.github.ninock.pocketlauncher.actions.Action.LaunchShortcut] needs it. */
@Immutable
data class ShortcutRef(val packageName: String, val shortcutId: String, val userSerial: Long)

/**
 * A widget placed on home: its bound [widgetId], its [provider] (a flattened `ComponentName`) and profile, and its
 * [padding] (I4: inset in its cells, or edge to edge).
 */
@Immutable
data class WidgetRef(val widgetId: Int, val provider: String, val userSerial: Long, val padding: Boolean = true)

/**
 * A restored widget's placeholder on home (L2): no widget yet, only its [provider] (a flattened `ComponentName`) and
 * the profile to add it in, [userSerial]. Tapping it runs the add flow for that provider.
 */
@Immutable
data class PendingWidgetRef(val provider: String, val userSerial: Long)

/**
 * One thing drawn on a home page, in the dock or inside a folder: an app, shortcut, folder, widget or widget stack, at
 * its fitted [cell] and [span] ([cell] is unused inside a folder, where [rank] orders the members). [greyed] marks apps
 * that are suspended, archived, disabled, missing, paused by Focus, or in a paused work profile; they stay put.
 * [container] is where it lives. [z] orders overlapping items on a page (higher draws on top).
 */
@Immutable
data class HomeTile(
    val id: String,
    val kind: ItemKind,
    val cell: Cell,
    val span: Span,
    val label: String,
    val app: AppKey? = null,
    val shortcut: ShortcutRef? = null,
    /** For a folder: the apps of its first members, for the preview. */
    val folderPreview: List<AppKey> = emptyList(),
    /** For a folder: how many apps it holds. */
    val folderSize: Int = 0,
    val greyed: Boolean = false,
    val container: Container = Container.Page(""),
    val rank: Int = 0,
    val widget: WidgetRef? = null,
    val z: Int = 0,
    /** An app or shortcut of the work profile: its icon carries the work badge. */
    val work: Boolean = false,
    /** For a folder: small (one cell) or large (2×2, its apps launched straight from it). */
    val folderStyle: FolderStyle = FolderStyle.SMALL,
    /** For a large folder: its members' tiles in rank order, which its grid shows (`largeFolderSlots`). */
    val folderMembers: List<HomeTile> = emptyList(),
    /** L1: for a folder, every app it holds, in rank order: a small folder's notification dot is theirs together. */
    val folderApps: List<AppKey> = emptyList(),
    /** L4: a shortcut's or a folder's own custom icon (a small folder draws it instead of its preview); null for none. */
    val customIcon: IconRef? = null,
    /** L6: an app's or shortcut's own swipe actions, on a page or in the dock; none anywhere else. */
    val swipes: IconSwipes = IconSwipes.NONE,
    /** For a restored widget not added again yet (L2): what its placeholder adds when tapped. */
    val pendingWidget: PendingWidgetRef? = null,
    /**
     * For a widget stack (L7): its widgets' tiles in rank order, each with the stack's span and Padding. The stack's
     * own [widget] is the one it shows, the one at [stackShown].
     */
    val stackMembers: List<HomeTile> = emptyList(),
    /** For a widget stack: the index in [stackMembers] of the widget it shows. */
    val stackShown: Int = 0,
) {
    /** The app icons this tile draws, so they can be warmed before home shows. */
    val iconKeys: List<AppKey> get() = listOfNotNull(app) + folderPreview
}

@Immutable
data class HomePage(val id: String, val tiles: List<HomeTile>)

/** An open folder's contents: its [title] (empty when it has no name) and its [members] in rank order. */
@Immutable
data class HomeFolder(val id: String, val title: String, val members: List<HomeTile>)

/**
 * Everything the home screen draws, built off the main thread from the fitted layout and the catalog. [layout] is the
 * fitted layout the tiles come from (what a drop is resolved against), and [source] the stored layout it was fitted
 * from: the very object the layout store holds, so a caller can wait for a write to show by identity.
 */
@Immutable
data class HomeModel(
    val geometry: HomeGeometry,
    val pages: List<HomePage>,
    val dock: List<HomeTile>,
    val folders: Map<String, HomeFolder> = emptyMap(),
    val layout: Layout = Layout.EMPTY,
    val source: Layout = Layout.EMPTY,
) {
    /** The tile [id] on a page, in the dock or in a folder; null when it isn't shown. */
    fun tile(id: String): HomeTile? =
        pages.firstNotNullOfOrNull { page -> page.tiles.firstOrNull { it.id == id } }
            ?: dock.firstOrNull { it.id == id }
            ?: folders.values.firstNotNullOfOrNull { folder -> folder.members.firstOrNull { it.id == id } }
}

/** How many folder members the folder icon previews. */
const val FOLDER_PREVIEW = 4

/**
 * Builds the [HomeModel] for [fitted] using [catalog] for labels and greying. Pure; runs on a background dispatcher.
 * Labels come from the item's own override, then the app's label override from the drawer ([labels], flattened
 * AppKey → label), then the app's label, then (for an app the catalog doesn't list) its package. [focusPaused] holds the
 * flattened keys of the apps Focus pauses now (L16), which draw greyed too, as do their shortcuts.
 */
fun buildHomeModel(
    fitted: FittedLayout,
    catalog: CatalogState,
    labels: Map<String, String> = emptyMap(),
    focusPaused: Set<String> = emptySet(),
): HomeModel {
    val layout = fitted.layout
    val apps = catalog.apps.associateBy { it.key }
    val packages = catalog.apps.groupBy { it.key.packageName to it.key.userSerial }
    val pausedSerial = catalog.work?.takeIf { it.paused }?.userSerial
    val workSerial = catalog.work?.userSerial
    val focusPausedKeys = focusPaused.mapNotNull(AppKey::parse)

    fun tile(item: LayoutItem): HomeTile {
        val target = item.target
        return when (item.kind) {
            ItemKind.APP -> {
                val key = target.appKey
                val entry = key?.let { apps[it] }
                HomeTile(
                    id = item.id,
                    kind = item.kind,
                    cell = item.cell,
                    span = item.span,
                    label = item.label ?: key?.let { labels[it.flatten()] } ?: entry?.label ?: target.packageName.orEmpty(),
                    app = key,
                    greyed = entry == null || entry.suspended || entry.archived || (key != null && key.flatten() in focusPaused) ||
                        (entry.profile == ProfileKind.WORK && entry.key.userSerial == pausedSerial),
                    container = item.container,
                    rank = item.rank,
                    work = entry?.profile == ProfileKind.WORK || (workSerial != null && key?.userSerial == workSerial),
                    swipes = IconSwipes.of(item),
                )
            }
            ItemKind.SHORTCUT -> {
                val owner = target.packageName
                val serial = target.userSerial
                val ref = if (owner != null && target.shortcutId != null && serial != null) ShortcutRef(owner, target.shortcutId!!, serial) else null
                val ownerApps = packages[owner to serial].orEmpty()
                HomeTile(
                    id = item.id,
                    kind = item.kind,
                    cell = item.cell,
                    span = item.span,
                    label = item.label.orEmpty(),
                    shortcut = ref,
                    greyed = ref == null || ownerApps.isEmpty() || ownerApps.all { it.suspended || it.archived } || serial == pausedSerial ||
                        focusPausedKeys.any { it.packageName == owner && it.userSerial == serial },
                    container = item.container,
                    rank = item.rank,
                    work = workSerial != null && serial == workSerial,
                    customIcon = customIconOf(item),
                    swipes = IconSwipes.of(item),
                )
            }
            ItemKind.FOLDER -> {
                val members = layout.folderMembers(item.id)
                // Only a folder on a page is drawn large; in the dock it is always one icon.
                val style = item.folderStyle.takeIf { item.container is Container.Page } ?: FolderStyle.SMALL
                HomeTile(
                    id = item.id,
                    kind = item.kind,
                    cell = item.cell,
                    span = if (style.isLarge) item.span else Span.ONE,
                    label = item.label.orEmpty(),
                    // The apps whose icons it draws, so they are warmed with the page.
                    folderPreview = members.mapNotNull { it.target.appKey }.take(if (style.isLarge) style.drawnApps else FOLDER_PREVIEW),
                    folderSize = members.size,
                    container = item.container,
                    z = item.z,
                    folderStyle = style,
                    folderMembers = if (style.isLarge) members.map(::tile) else emptyList(),
                    folderApps = members.mapNotNull { it.target.appKey },
                    customIcon = customIconOf(item),
                )
            }
            ItemKind.WIDGET -> {
                val provider = target.widgetProvider
                val owner = target.ownerPackage
                val serial = target.userSerial
                HomeTile(
                    id = item.id,
                    kind = item.kind,
                    cell = item.cell,
                    span = item.span,
                    // The app the widget belongs to names it for screen readers.
                    label = item.label ?: packages[owner to serial]?.firstOrNull()?.label ?: owner.orEmpty(),
                    widget = if (target.widgetId != null && provider != null) WidgetRef(target.widgetId!!, provider, serial ?: 0L, item.widgetPadding) else null,
                    container = item.container,
                    z = item.z,
                    greyed = serial != null && serial == pausedSerial,
                    pendingWidget = if (target.widgetId == null && provider != null) {
                        pendingWidgetSerial(item.extras)?.let { PendingWidgetRef(provider, it) }
                    } else {
                        null
                    },
                )
            }
            ItemKind.STACK -> {
                // Each widget at the stack's span and with its Padding; the stack reads as the widget it shows.
                val members = layout.stackMembers(item.id).map { member ->
                    tile(member).let { it.copy(span = item.span, widget = it.widget?.copy(padding = item.widgetPadding)) }
                }
                val shownId = shownMember(layout, item.id)?.id
                val shown = members.indexOfFirst { it.id == shownId }.coerceAtLeast(0)
                HomeTile(
                    id = item.id,
                    kind = item.kind,
                    cell = item.cell,
                    span = item.span,
                    label = members.getOrNull(shown)?.label.orEmpty(),
                    widget = members.getOrNull(shown)?.widget,
                    container = item.container,
                    z = item.z,
                    stackMembers = members,
                    stackShown = shown,
                )
            }
        }
    }

    val pages = layout.pages.map { page ->
        HomePage(page.id, layout.itemsOnPage(page.id).sortedWith(compareBy({ it.z }, { it.cell.y }, { it.cell.x })).map(::tile))
    }
    val folders = layout.items.filter { it.kind == ItemKind.FOLDER }.associate { folder ->
        folder.id to HomeFolder(folder.id, folder.label.orEmpty(), layout.folderMembers(folder.id).map(::tile))
    }
    return HomeModel(fitted.geometry, pages, layout.dockItems().map(::tile), folders, layout, fitted.source)
}
