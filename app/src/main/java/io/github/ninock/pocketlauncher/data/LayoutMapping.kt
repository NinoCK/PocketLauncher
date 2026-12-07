package io.github.ninock.pocketlauncher.data

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind

/**
 * The stored layout can't be read and never will be as it is: a corrupt file, a schema from a newer version, a row
 * that doesn't decode. [LayoutRepository] moves such a database aside and restores a snapshot. Anything else a read
 * throws (disk full, locked, can't open right now) is treated as passing and never quarantines the file.
 */
open class LayoutUnreadableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** A stored row that can't be turned back into the layout model: an unknown kind, a missing id, a bad span. */
class LayoutDecodeException(message: String, cause: Throwable? = null) : LayoutUnreadableException(message, cause)

internal const val CONTAINER_PAGE = "PAGE"
internal const val CONTAINER_DOCK = "DOCK"
internal const val CONTAINER_FOLDER = "FOLDER"

/**
 * A widget stack's member (L7). Versions before stacks don't know it: they read such a row as damaged, like any
 * container type from a newer version.
 */
internal const val CONTAINER_STACK = "STACK"

fun Page.toEntity() = PageEntity(id = id, position = position)

fun LayoutItem.toEntity(): ItemEntity {
    val (type, containerId) = when (val c = container) {
        is Container.Page -> CONTAINER_PAGE to c.pageId
        Container.Dock -> CONTAINER_DOCK to null
        is Container.Folder -> CONTAINER_FOLDER to c.folderId
        is Container.Stack -> CONTAINER_STACK to c.stackId
    }
    return ItemEntity(
        id = id,
        kind = kind.name,
        containerType = type,
        containerId = containerId,
        cellX = cell.x,
        cellY = cell.y,
        spanW = span.w,
        spanH = span.h,
        rank = rank,
        z = z,
        packageName = target.packageName,
        className = target.className,
        userSerial = target.userSerial,
        shortcutId = target.shortcutId,
        widgetId = target.widgetId,
        widgetProvider = target.widgetProvider,
        minSpanW = target.minSpan?.w,
        minSpanH = target.minSpan?.h,
        label = label,
        folderStyle = folderStyle.takeIf { kind == ItemKind.FOLDER && it.isLarge }?.name,
        widgetPadding = storedPadding(showsWidget, widgetPadding),
        extras = extras.takeIf { it.isNotEmpty() },
    )
}

/** Turns stored rows back into a [Layout], pages in position order. Throws [LayoutDecodeException] on any bad row. */
fun decodeLayout(pages: List<PageEntity>, items: List<ItemEntity>): Layout =
    Layout(pages.sortedBy { it.position }.mapIndexed { i, p -> Page(p.id, i) }, items.map { it.toModel() })

fun ItemEntity.toModel(): LayoutItem = try {
    val container = when (containerType) {
        CONTAINER_PAGE -> Container.Page(requireNotNull(containerId) { "page item without a page id" })
        CONTAINER_DOCK -> Container.Dock
        CONTAINER_FOLDER -> Container.Folder(requireNotNull(containerId) { "folder member without a folder id" })
        CONTAINER_STACK -> Container.Stack(requireNotNull(containerId) { "stack member without a stack id" })
        else -> throw IllegalArgumentException("unknown container type $containerType")
    }
    val minSpan = if (minSpanW != null && minSpanH != null) Span(minSpanW, minSpanH) else null
    LayoutItem(
        id = id,
        kind = ItemKind.valueOf(kind),
        container = container,
        cell = Cell(cellX, cellY),
        span = Span(spanW, spanH),
        rank = rank,
        z = z,
        target = ItemTarget(
            packageName = packageName,
            className = className,
            userSerial = userSerial,
            shortcutId = shortcutId,
            widgetId = widgetId,
            widgetProvider = widgetProvider,
            minSpan = minSpan,
        ),
        label = label,
        folderStyle = folderStyleOf(folderStyle),
        widgetPadding = widgetPadding != false,
        extras = extras.orEmpty(),
    )
} catch (e: IllegalArgumentException) {
    throw LayoutDecodeException("Can't decode item $id: ${e.message}", e)
}

/**
 * A stored folder style: null (rows and snapshots from before large folders, and small folders) and a name this
 * version doesn't know read as [FolderStyle.SMALL], never as a damaged row.
 */
internal fun folderStyleOf(stored: String?): FolderStyle =
    stored?.let { name -> FolderStyle.entries.firstOrNull { it.name == name } } ?: FolderStyle.SMALL

/**
 * A widget's or a stack's Padding as stored: false when it is off, null when it is on (and for everything else), so
 * rows and snapshots from before it was kept, which have none, read as on.
 */
internal fun storedPadding(isWidget: Boolean, padding: Boolean): Boolean? = if (isWidget && !padding) false else null

/** A panel card's row. */
fun PanelCard.toEntity() = PanelCardEntity(
    id = id,
    type = kind.name,
    widgetId = widgetId,
    widgetProvider = widgetProvider,
    height = heightDp,
    position = position,
    widgetPadding = storedPadding(kind == PanelCardKind.WIDGET, padding),
    extras = extras.takeIf { it.isNotEmpty() },
)

/**
 * A panel card from its row. A type this version doesn't know (written by a newer one) reads as a widget card when the
 * row holds a widget, so its widget id stays referenced and the orphan sweep keeps it; otherwise as a media card.
 */
fun PanelCardEntity.toModel(): PanelCard = PanelCard(
    id = id,
    kind = PanelCardKind.entries.firstOrNull { it.name == type } ?: if (widgetId != null) PanelCardKind.WIDGET else PanelCardKind.MEDIA,
    widgetId = widgetId,
    widgetProvider = widgetProvider,
    heightDp = height,
    position = position,
    padding = widgetPadding != false,
    extras = extras.orEmpty(),
)
