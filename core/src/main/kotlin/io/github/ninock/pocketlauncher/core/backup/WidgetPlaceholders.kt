package io.github.ninock.pocketlauncher.core.backup

import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind

/**
 * The extras key that marks a restored widget's placeholder (L2): a WIDGET item or a widget panel card with no widget
 * id yet, whose provider is to be added again with the add flow when it is tapped. Its value is the user serial of the
 * profile to add it in, on this phone; a panel card has no profile of its own, so it is kept here.
 */
const val PENDING_WIDGET_KEY = "backup.pending"

/** The profile a placeholder's widget is to be added in, or null when [extras] marks no placeholder (or a bad one). */
fun pendingWidgetSerial(extras: Map<String, String>): Long? = extras[PENDING_WIDGET_KEY]?.toLongOrNull()

/**
 * [layout] with the placeholder [itemId] holding [widgetId], the widget just bound for it: everything else about the
 * item (its spot, span, Padding and other extras) stays. Null when [itemId] is no longer an unfilled placeholder (it
 * was removed, or filled meanwhile).
 */
fun fillWidgetPlaceholder(layout: Layout, itemId: String, widgetId: Int): Layout? {
    val item = layout.item(itemId) ?: return null
    if (item.kind != ItemKind.WIDGET || item.target.widgetId != null || pendingWidgetSerial(item.extras) == null) return null
    val filled = item.copy(target = item.target.copy(widgetId = widgetId), extras = item.extras - PENDING_WIDGET_KEY)
    return layout.copy(items = layout.items.map { if (it.id == itemId) filled else it })
}

/** Like [fillWidgetPlaceholder], for the placeholder panel card [cardId]. */
fun fillPanelPlaceholder(cards: List<PanelCard>, cardId: String, widgetId: Int): List<PanelCard>? {
    val card = cards.firstOrNull { it.id == cardId } ?: return null
    if (card.kind != PanelCardKind.WIDGET || card.widgetId != null || pendingWidgetSerial(card.extras) == null) return null
    val filled = card.copy(widgetId = widgetId, extras = card.extras - PENDING_WIDGET_KEY)
    return cards.map { if (it.id == cardId) filled else it }
}
