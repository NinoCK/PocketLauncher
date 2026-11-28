package io.github.ninock.pocketlauncher.data

import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.Span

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

fun Page.toEntity() = PageEntity(id = id, position = position)

fun LayoutItem.toEntity(): ItemEntity {
    val (type, containerId) = when (val c = container) {
        is Container.Page -> CONTAINER_PAGE to c.pageId
        Container.Dock -> CONTAINER_DOCK to null
        is Container.Folder -> CONTAINER_FOLDER to c.folderId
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
    )
} catch (e: IllegalArgumentException) {
    throw LayoutDecodeException("Can't decode item $id: ${e.message}", e)
}
