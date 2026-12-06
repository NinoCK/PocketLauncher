package io.github.ninock.pocketlauncher.core.icons

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem

/*
 * Custom icons (L4): an icon chosen from an installed pack in place of an item's own. An app's is stored per app, a
 * setting keyed by the flattened AppKey (like label overrides), so it shows on home, in the dock, in folders and in the
 * drawer alike; a folder's or a pinned shortcut's is the item's own, in its extras (L0) under [CUSTOM_ICON_EXTRA].
 */

/** A custom icon: the drawable [drawable] of the icon pack [pack] (its package name). */
data class IconRef(val pack: String, val drawable: String) {
    /** `pack/drawable`, as it is stored; [parse] reads it back. */
    fun encode(): String = "$pack/$drawable"

    companion object {
        /** Inverse of [encode]; null for a missing or malformed value (never a pack or a drawable that can't exist). */
        fun parse(value: String?): IconRef? {
            val slash = value?.indexOf('/') ?: return null
            if (slash <= 0) return null
            val pack = value.substring(0, slash)
            val drawable = value.substring(slash + 1)
            if (!isPackageName(pack) || !isDrawableName(drawable)) return null
            return IconRef(pack, drawable)
        }
    }
}

/** The extras key (decision L0) of a folder's or a pinned shortcut's custom icon, an [IconRef.encode]d value. */
const val CUSTOM_ICON_EXTRA = "icons.custom"

/** Whether an item of [kind] keeps a custom icon of its own: folders and pinned shortcuts (an app's is per app). */
fun hasOwnCustomIcon(kind: ItemKind): Boolean = kind == ItemKind.FOLDER || kind == ItemKind.SHORTCUT

/** [item]'s own custom icon; null when it has none, can't have one, or its value can't be read. */
fun customIconOf(item: LayoutItem): IconRef? =
    if (hasOwnCustomIcon(item.kind)) IconRef.parse(item.extras[CUSTOM_ICON_EXTRA]) else null

/**
 * Sets the custom icon of the folder or shortcut [itemId] to [icon], or removes it with null; its other extras are
 * kept. The layout is returned unchanged when the item is missing, can't have one, or already shows [icon].
 */
fun setItemCustomIcon(layout: Layout, itemId: String, icon: IconRef?): Layout {
    val item = layout.item(itemId) ?: return layout
    val wanted = icon?.encode()
    if (!hasOwnCustomIcon(item.kind) || item.extras[CUSTOM_ICON_EXTRA] == wanted) return layout
    val extras = if (wanted == null) item.extras - CUSTOM_ICON_EXTRA else item.extras + (CUSTOM_ICON_EXTRA to wanted)
    return layout.copy(items = layout.items.map { if (it.id == itemId) it.copy(extras = extras) else it })
}

/** [icons] (flattened AppKey → encoded [IconRef]) with [key]'s custom icon set to [icon], or removed with null. */
fun setCustomIcon(icons: Map<String, String>, key: AppKey, icon: IconRef?): Map<String, String> =
    if (icon == null) icons - key.flatten() else icons + (key.flatten() to icon.encode())

/** [key]'s custom icon in [icons]; null when it has none or its value can't be read. */
fun customIconFor(icons: Map<String, String>, key: AppKey): IconRef? = IconRef.parse(icons[key.flatten()])

/**
 * The packages whose apps' custom icons differ between [before] and [after] (set, changed or reset): the icon cache
 * draws those again, and nothing else.
 */
fun customIconChanges(before: Map<String, String>, after: Map<String, String>): Set<String> =
    (before.keys + after.keys)
        .filter { before[it] != after[it] }
        .mapNotNullTo(LinkedHashSet()) { AppKey.parse(it)?.packageName }

/** The packages of the apps in [icons] whose custom icon comes from [pack]: drawn again when that pack changes. */
fun packagesUsingPack(icons: Map<String, String>, pack: String): Set<String> =
    icons.entries
        .filter { IconRef.parse(it.value)?.pack == pack }
        .mapNotNullTo(LinkedHashSet()) { AppKey.parse(it.key)?.packageName }
