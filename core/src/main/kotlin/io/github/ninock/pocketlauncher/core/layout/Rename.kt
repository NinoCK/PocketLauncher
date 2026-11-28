package io.github.ninock.pocketlauncher.core.layout

/**
 * Sets the label override of item [itemId] (an app's or shortcut's own label on home, or a folder's name) to [label],
 * trimmed. A blank label, or one equal to [original] (the label the item shows without an override), removes the
 * override. The layout is returned unchanged when the item is missing or a widget.
 */
fun renameItem(layout: Layout, itemId: String, label: String?, original: String? = null): Layout {
    val item = layout.item(itemId) ?: return layout
    if (item.kind == ItemKind.WIDGET) return layout
    val clean = label?.trim()?.takeIf { it.isNotEmpty() && it != original }
    if (clean == item.label) return layout
    return layout.copy(items = layout.items.map { if (it.id == itemId) it.copy(label = clean) else it })
}
