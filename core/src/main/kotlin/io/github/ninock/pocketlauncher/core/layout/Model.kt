package io.github.ninock.pocketlauncher.core.layout

import io.github.ninock.pocketlauncher.core.apps.AppKey

/** What a placed item is. A STACK is one spot on a page holding several widgets of its span, one shown at a time. */
enum class ItemKind { APP, SHORTCUT, FOLDER, WIDGET, STACK }

/** Where an item lives. */
sealed interface Container {
    /** A home page, by [Page.id]. Items here use [LayoutItem.cell] and [LayoutItem.span]. */
    data class Page(val pageId: String) : Container

    /** The dock. Items here sit in slot [Cell.x]; [Cell.y] is always 0 and the span is 1×1. */
    data object Dock : Container

    /** Inside the folder item with id [folderId]. Members are ordered by [LayoutItem.rank]; cell and span are unused. */
    data class Folder(val folderId: String) : Container

    /**
     * Inside the stack item with id [stackId]: only widgets. Members are ordered by [LayoutItem.rank] and take the
     * stack's span; their cell is unused.
     */
    data class Stack(val stackId: String) : Container
}

/** A grid cell: column [x] and row [y], both counted from 0 at the top left. */
data class Cell(val x: Int, val y: Int) {
    companion object {
        val ORIGIN = Cell(0, 0)
    }
}

/** A size in cells; both sides are at least 1. */
data class Span(val w: Int, val h: Int) {
    init {
        require(w >= 1 && h >= 1) { "Span must be at least 1×1, was ${w}×$h" }
    }

    companion object {
        val ONE = Span(1, 1)
    }
}

/**
 * What an item opens or shows. Each [ItemKind] uses some of the fields:
 * - APP: [packageName], [className], [userSerial];
 * - SHORTCUT: [packageName], [shortcutId], [userSerial];
 * - WIDGET: [widgetId], [widgetProvider] (a flattened `ComponentName`), [userSerial] and [minSpan], the smallest
 *   span the widget declares it can shrink to (null: it can't shrink below its span);
 * - FOLDER: none;
 * - STACK: [minSpan] only, the largest of its members' minimums (kept by the stack rules).
 *
 * Profiles are always identified by user serial number, never by `UserHandle`.
 */
data class ItemTarget(
    val packageName: String? = null,
    val className: String? = null,
    val userSerial: Long? = null,
    val shortcutId: String? = null,
    val widgetId: Int? = null,
    val widgetProvider: String? = null,
    val minSpan: Span? = null,
) {
    /** The launchable activity this target names, or null when it isn't an app. */
    val appKey: AppKey?
        get() = if (packageName != null && className != null && userSerial != null) {
            AppKey(packageName, className, userSerial)
        } else {
            null
        }

    /** The package that owns this target: the app's, the shortcut's, or the widget provider's. */
    val ownerPackage: String?
        get() = packageName ?: widgetProvider?.substringBefore('/')?.takeIf { it.isNotEmpty() }

    companion object {
        val NONE = ItemTarget()

        fun app(key: AppKey) = ItemTarget(packageName = key.packageName, className = key.activityName, userSerial = key.userSerial)

        fun shortcut(packageName: String, shortcutId: String, userSerial: Long) =
            ItemTarget(packageName = packageName, shortcutId = shortcutId, userSerial = userSerial)

        fun widget(widgetId: Int, provider: String, userSerial: Long, minSpan: Span? = null) =
            ItemTarget(widgetId = widgetId, widgetProvider = provider, userSerial = userSerial, minSpan = minSpan)
    }
}

/**
 * One placed thing: an app, shortcut, folder, widget or stack of widgets on a page, in the dock, inside a folder, or
 * (a widget) inside a stack.
 *
 * @property id a UUID string, stable for the item's whole life.
 * @property rank the order inside a folder or a stack; 0 elsewhere.
 * @property z stacking order on a page; higher draws on top. Only overlapping widgets need it.
 * @property label the user's label override, or a folder's name; null shows the app's own label.
 * @property folderStyle how a folder is drawn on a page: [FolderStyle.SMALL] (1×1) or a large one (2×2, its span).
 *   Always SMALL for everything else.
 * @property widgetPadding for a widget or a stack: drawn inset inside its cells (true, the default) or edge to edge
 *   (false; its menu's Padding). A stack's own applies to all its members. Always true for everything else.
 * @property extras small per-item values that only some features use (schema 4), as a string map. Each feature owns
 *   its keys, named `feature.key`, and reads a missing or unreadable value as its default. Every transform carries
 *   extras over unchanged, and a key this version doesn't know is kept as it is.
 */
data class LayoutItem(
    val id: String,
    val kind: ItemKind,
    val container: Container,
    val cell: Cell = Cell.ORIGIN,
    val span: Span = Span.ONE,
    val rank: Int = 0,
    val z: Int = 0,
    val target: ItemTarget = ItemTarget.NONE,
    val label: String? = null,
    val folderStyle: FolderStyle = FolderStyle.SMALL,
    val widgetPadding: Boolean = true,
    val extras: Map<String, String> = emptyMap(),
) {
    /** Apps and shortcuts can go into folders; folders, widgets and stacks can't. */
    val isIcon: Boolean get() = kind == ItemKind.APP || kind == ItemKind.SHORTCUT

    /** A widget or a stack of widgets: sized in cells, never in the dock or a folder. */
    val showsWidget: Boolean get() = kind == ItemKind.WIDGET || kind == ItemKind.STACK
}

/** A home page; [position] is its index in [Layout.pages]. */
data class Page(val id: String, val position: Int)

/**
 * The whole home layout: pages in position order (0, 1, 2…) and a flat list of items.
 * Every transform in this package keeps that page order and returns a new value; none mutates.
 */
data class Layout(val pages: List<Page>, val items: List<LayoutItem>) {
    fun item(id: String): LayoutItem? = items.firstOrNull { it.id == id }

    fun page(id: String): Page? = pages.firstOrNull { it.id == id }

    fun pageIndex(id: String): Int = pages.indexOfFirst { it.id == id }

    /** Items placed directly on [pageId] (not folder or stack members). */
    fun itemsOnPage(pageId: String): List<LayoutItem> = items.filter { (it.container as? Container.Page)?.pageId == pageId }

    fun dockItems(): List<LayoutItem> = items.filter { it.container == Container.Dock }.sortedBy { it.cell.x }

    /** The members of [folderId], in rank order. */
    fun folderMembers(folderId: String): List<LayoutItem> =
        items.filter { (it.container as? Container.Folder)?.folderId == folderId }.sortedBy { it.rank }

    /** The widgets of stack [stackId], in rank order. */
    fun stackMembers(stackId: String): List<LayoutItem> =
        items.filter { (it.container as? Container.Stack)?.stackId == stackId }.sortedBy { it.rank }

    companion object {
        val EMPTY = Layout(emptyList(), emptyList())
    }
}

/** The home page grid: [columns] across, [rows] down. */
data class Grid(val columns: Int, val rows: Int) {
    init {
        require(columns >= 1 && rows >= 1) { "Grid must be at least 1×1, was ${columns}×$rows" }
    }
}

/** The dock: one row of [slots]. */
data class DockSpec(val slots: Int) {
    init {
        require(slots >= 1) { "Dock needs at least one slot, was $slots" }
    }
}

/** Everything that decides where items go on screen: the page grid and the dock. */
data class HomeGeometry(val grid: Grid, val dock: DockSpec)
