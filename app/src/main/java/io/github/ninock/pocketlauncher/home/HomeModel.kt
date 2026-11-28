package io.github.ninock.pocketlauncher.home

import androidx.compose.runtime.Immutable
import io.github.ninock.pocketlauncher.apps.CatalogState
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.FittedLayout
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Span

/** A shortcut placed on home, as [io.github.ninock.pocketlauncher.actions.Action.LaunchShortcut] needs it. */
@Immutable
data class ShortcutRef(val packageName: String, val shortcutId: String, val userSerial: Long)

/**
 * One thing drawn on a home page or in the dock: an app, shortcut, folder or widget, at its fitted [cell] and [span].
 * [greyed] marks apps that are suspended, archived, disabled, missing, or in a paused work profile; they stay put.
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
    val greyed: Boolean = false,
) {
    /** The app icons this tile draws, so they can be warmed before home shows. */
    val iconKeys: List<AppKey> get() = listOfNotNull(app) + folderPreview
}

@Immutable
data class HomePage(val id: String, val tiles: List<HomeTile>)

/** Everything the home screen draws, built off the main thread from the fitted layout and the catalog. */
@Immutable
data class HomeModel(val geometry: HomeGeometry, val pages: List<HomePage>, val dock: List<HomeTile>)

/** How many folder members the folder icon previews. */
const val FOLDER_PREVIEW = 4

/**
 * Builds the [HomeModel] for [fitted] using [catalog] for labels and greying. Pure; runs on a background dispatcher.
 * Labels come from the user's override, then the app's label, then (for an app the catalog doesn't list) its package.
 */
fun buildHomeModel(fitted: FittedLayout, catalog: CatalogState): HomeModel {
    val layout = fitted.layout
    val apps = catalog.apps.associateBy { it.key }
    val packages = catalog.apps.groupBy { it.key.packageName to it.key.userSerial }
    val pausedSerial = catalog.work?.takeIf { it.paused }?.userSerial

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
                    label = item.label ?: entry?.label ?: target.packageName.orEmpty(),
                    app = key,
                    greyed = entry == null || entry.suspended || entry.archived ||
                        (entry.profile == ProfileKind.WORK && entry.key.userSerial == pausedSerial),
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
                    greyed = ref == null || ownerApps.isEmpty() || ownerApps.all { it.suspended || it.archived } || serial == pausedSerial,
                )
            }
            ItemKind.FOLDER -> HomeTile(
                id = item.id,
                kind = item.kind,
                cell = item.cell,
                span = Span.ONE,
                label = item.label.orEmpty(),
                folderPreview = layout.folderMembers(item.id).mapNotNull { it.target.appKey }.take(FOLDER_PREVIEW),
            )
            ItemKind.WIDGET -> HomeTile(id = item.id, kind = item.kind, cell = item.cell, span = item.span, label = "")
        }
    }

    val pages = layout.pages.map { page ->
        HomePage(page.id, layout.itemsOnPage(page.id).sortedWith(compareBy({ it.z }, { it.cell.y }, { it.cell.x })).map(::tile))
    }
    return HomeModel(fitted.geometry, pages, layout.dockItems().map(::tile))
}
