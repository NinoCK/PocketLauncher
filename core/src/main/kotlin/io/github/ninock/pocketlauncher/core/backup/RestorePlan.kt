package io.github.ninock.pocketlauncher.core.backup

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.normalizeFolders
import io.github.ninock.pocketlauncher.core.layout.normalizeStacks
import io.github.ninock.pocketlauncher.core.layout.removeEmptyPages
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind

/** Why a restore left part of a backup out (L2). */
enum class LeftOutReason {
    /** An app or shortcut whose app isn't installed here, in the profile it maps to. */
    NOT_INSTALLED,

    /** A widget whose provider isn't installed here, in the profile it maps to. */
    WIDGET_UNAVAILABLE,

    /** Something in a profile this phone doesn't have: the backup's work profile, on a phone without one. */
    NO_PROFILE,
}

/** One thing a restore left out, for [reason]: an item of [kind] named by [name], its app's package or its widget's provider. */
data class LeftOut(val reason: LeftOutReason, val kind: ItemKind, val name: String)

/** A widget [provider] (a flattened `ComponentName`) installed in the profile [userSerial]. */
data class ProviderKey(val provider: String, val userSerial: Long)

/**
 * What this phone has, as a restore checks a backup against it (L2): the launchable activities of each profile
 * ([apps]), the widget [providers] installed, and the profiles that can't be checked now ([unchecked]: a paused work
 * profile), whose items are kept as they are, exactly as they would be if they had been placed here.
 */
class InstalledHere(apps: Collection<AppKey>, val providers: Set<ProviderKey>, val unchecked: Set<Long> = emptySet()) {
    private val keys: Set<AppKey> = apps.toHashSet()

    private val activities: Map<Pair<String, Long>, List<String>> =
        apps.groupBy({ it.packageName to it.userSerial }, { it.activityName }).mapValues { (_, names) -> names.sorted() }

    /** True when [key]'s activity is listed here. */
    fun has(key: AppKey): Boolean = key in keys

    /** The launchable activities of [packageName] in the profile [userSerial], sorted; empty when it isn't installed there. */
    fun activitiesOf(packageName: String, userSerial: Long): List<String> = activities[packageName to userSerial].orEmpty()
}

/**
 * A backup made ready to restore on this phone (L2): the [layout] and the panel's [cards] to store, and what was
 * [leftOut]. Widgets in both are placeholders ([PENDING_WIDGET_KEY]), with no widget id.
 */
data class RestorePlan(val layout: Layout, val cards: List<PanelCard>, val leftOut: List<LeftOut>) {
    /** How many home pages it restores. */
    val pages: Int get() = layout.pages.size

    /** How many apps it puts on home, in the dock and in folders (shortcuts not counted). */
    val apps: Int get() = layout.items.count { it.kind == ItemKind.APP }

    /** How many widgets it brings back as placeholders, on home and in the panel. */
    val widgets: Int get() = layout.items.count { it.kind == ItemKind.WIDGET } + cards.count { it.kind == PanelCardKind.WIDGET }
}

/**
 * Plans restoring a backup's [layout] and panel [cards] on this phone (L2, spec §6.6's restore path):
 * - **Profiles:** every item moves to this phone's profile by [mapping]; one in a profile this phone doesn't have is
 *   left out ([LeftOutReason.NO_PROFILE]). A widget card's profile is [cardProfiles]' (by card id), else the personal one.
 * - **Apps not installed here** are left out ([LeftOutReason.NOT_INSTALLED]), not kept as placeholders: an item whose
 *   package isn't installed in its profile is exactly what the startup check removes as uninstalled (spec §6.4), so a
 *   placeholder would go at the next start anyway. An app whose activity isn't listed, while its package is, points
 *   at the package's first listed activity instead (an app that renamed its launcher activity). A shortcut is kept
 *   while its app's package is installed.
 * - **Widgets** come back as placeholders at their spot, with no widget id and [PENDING_WIDGET_KEY] holding the
 *   profile to add them in, when their provider is installed in it; otherwise they are left out
 *   ([LeftOutReason.WIDGET_UNAVAILABLE]).
 * - Items of a profile in [InstalledHere.unchecked] are kept as they are. Extras and settings-like values naming apps
 *   are moved by [SerialMapping.extras]. Folders and widget stacks (L7) follow their rules afterwards (one left
 *   becomes its app or widget; an empty one goes), and pages the restore emptied go; pages that were empty in the
 *   backup stay.
 */
fun planRestore(
    layout: Layout,
    cards: List<PanelCard>,
    cardProfiles: Map<String, Long>,
    mapping: SerialMapping,
    here: InstalledHere,
): RestorePlan {
    val leftOut = ArrayList<LeftOut>()
    val items = layout.items.mapNotNull { item ->
        val extras = mapping.extras(item.extras)
        if (item.kind == ItemKind.FOLDER || item.kind == ItemKind.STACK) return@mapNotNull item.copy(extras = extras)
        val name = (if (item.kind == ItemKind.WIDGET) item.target.widgetProvider else item.target.packageName).orEmpty()
        val serial = item.target.userSerial?.let(mapping::serial)
        val restored = if (serial == null) {
            null
        } else {
            restoredItem(item.copy(target = item.target.copy(userSerial = serial), extras = extras), serial, here)
        }
        if (restored == null) {
            val reason = when {
                item.target.userSerial != null && serial == null -> LeftOutReason.NO_PROFILE
                item.kind == ItemKind.WIDGET -> LeftOutReason.WIDGET_UNAVAILABLE
                else -> LeftOutReason.NOT_INSTALLED
            }
            leftOut += LeftOut(reason, item.kind, name)
        }
        restored
    }
    val emptyInBackup = layout.pages.filter { page -> layout.itemsOnPage(page.id).isEmpty() }.mapTo(HashSet()) { it.id }
    val restoredLayout = removeEmptyPages(normalizeStacks(normalizeFolders(Layout(layout.pages, items))), keep = emptyInBackup)

    val restoredCards = cards.sortedBy { it.position }.mapNotNull { card ->
        val moved = card.copy(extras = mapping.extras(card.extras))
        if (card.kind != PanelCardKind.WIDGET) return@mapNotNull moved
        val provider = card.widgetProvider
        val serial = (cardProfiles[card.id] ?: mapping.personal)?.let(mapping::serial)
        when {
            serial == null -> leftOut += LeftOut(LeftOutReason.NO_PROFILE, ItemKind.WIDGET, provider.orEmpty())
            provider != null && (serial in here.unchecked || ProviderKey(provider, serial) in here.providers) ->
                return@mapNotNull moved.copy(widgetId = null, extras = moved.extras + (PENDING_WIDGET_KEY to serial.toString()))
            else -> leftOut += LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, provider.orEmpty())
        }
        null
    }.mapIndexed { i, card -> if (card.position == i) card else card.copy(position = i) }

    return RestorePlan(restoredLayout, restoredCards, leftOut)
}

/** [item], already in this phone's profile [serial], as restored here; null when it can't be. */
private fun restoredItem(item: LayoutItem, serial: Long, here: InstalledHere): LayoutItem? {
    val target = item.target
    val checked = serial !in here.unchecked
    return when (item.kind) {
        ItemKind.APP -> {
            val packageName = target.packageName ?: return null
            val activity = target.className ?: return null
            when {
                !checked || here.has(AppKey(packageName, activity, serial)) -> item
                else -> here.activitiesOf(packageName, serial).firstOrNull()?.let { item.copy(target = target.copy(className = it)) }
            }
        }
        ItemKind.SHORTCUT -> {
            val packageName = target.packageName ?: return null
            if (target.shortcutId == null) return null
            item.takeIf { !checked || here.activitiesOf(packageName, serial).isNotEmpty() }
        }
        ItemKind.WIDGET -> {
            val provider = target.widgetProvider ?: return null
            if (checked && ProviderKey(provider, serial) !in here.providers) return null
            item.copy(target = target.copy(widgetId = null), extras = item.extras + (PENDING_WIDGET_KEY to serial.toString()))
        }
        ItemKind.FOLDER, ItemKind.STACK -> item
    }
}

/**
 * Whether a backup's [layout] and panel [cards] hold together as the app's own edits always keep them (L2): at least
 * one page, no page, item or card id used twice, every page item on one of the pages, and every folder member an app
 * or shortcut in a folder that is itself on a page or in the dock, and every widget stack member (L7) a widget in a
 * stack on a page. A file that fails this is damaged: nothing of it is restored.
 */
fun isWellFormed(layout: Layout, cards: List<PanelCard>): Boolean {
    if (layout.pages.isEmpty()) return false
    val pageIds = layout.pages.mapTo(HashSet()) { it.id }
    val byId = layout.items.associateBy { it.id }
    if (pageIds.size != layout.pages.size || byId.size != layout.items.size) return false
    if (cards.mapTo(HashSet()) { it.id }.size != cards.size) return false
    return layout.items.all { item ->
        when (val container = item.container) {
            is Container.Page -> container.pageId in pageIds
            Container.Dock -> true
            is Container.Folder -> item.isIcon &&
                byId[container.folderId]?.let { it.kind == ItemKind.FOLDER && it.container !is Container.Folder } == true
            is Container.Stack -> item.kind == ItemKind.WIDGET &&
                byId[container.stackId]?.let { it.kind == ItemKind.STACK && it.container is Container.Page } == true
        }
    }
}
