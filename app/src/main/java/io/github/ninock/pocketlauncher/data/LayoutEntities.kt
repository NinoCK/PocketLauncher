package io.github.ninock.pocketlauncher.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * One row shape serves both the Room tables and the JSON snapshots, so a snapshot is exactly what the database held.
 * New columns need a default value here, so older snapshots still decode.
 */

/** A home page. */
@Serializable
@Entity(tableName = "pages")
data class PageEntity(
    @PrimaryKey val id: String,
    val position: Int,
)

/**
 * One placed item: every field of `LayoutItem`, flattened. [containerType] is PAGE, DOCK, FOLDER or STACK (a widget
 * stack's member, no schema change) and [containerId] the page, folder or stack id (null for the dock). Profiles are
 * stored as user serial numbers, never `UserHandle`s.
 * [folderStyle] (schema 2) is a large folder's style, LARGE_4 or LARGE_9; null for a small folder and everything else,
 * so rows and snapshots from before it read as small folders. [widgetPadding] (schema 3) is false for a widget or a
 * stack whose Padding is off; null otherwise, so rows and snapshots from before it read as Padding on. [extras]
 * (schema 4) is the item's extras (`LayoutItem.extras`), null when it has none.
 */
@Serializable
@Entity(tableName = "items", indices = [Index(value = ["container_type", "container_id"])])
data class ItemEntity(
    @PrimaryKey val id: String,
    val kind: String,
    @ColumnInfo(name = "container_type") @SerialName("container_type") val containerType: String,
    @ColumnInfo(name = "container_id") @SerialName("container_id") val containerId: String? = null,
    @ColumnInfo(name = "cell_x") @SerialName("cell_x") val cellX: Int = 0,
    @ColumnInfo(name = "cell_y") @SerialName("cell_y") val cellY: Int = 0,
    @ColumnInfo(name = "span_w") @SerialName("span_w") val spanW: Int = 1,
    @ColumnInfo(name = "span_h") @SerialName("span_h") val spanH: Int = 1,
    val rank: Int = 0,
    val z: Int = 0,
    @ColumnInfo(name = "package_name") @SerialName("package_name") val packageName: String? = null,
    @ColumnInfo(name = "class_name") @SerialName("class_name") val className: String? = null,
    @ColumnInfo(name = "user_serial") @SerialName("user_serial") val userSerial: Long? = null,
    @ColumnInfo(name = "shortcut_id") @SerialName("shortcut_id") val shortcutId: String? = null,
    @ColumnInfo(name = "widget_id") @SerialName("widget_id") val widgetId: Int? = null,
    @ColumnInfo(name = "widget_provider") @SerialName("widget_provider") val widgetProvider: String? = null,
    @ColumnInfo(name = "min_span_w") @SerialName("min_span_w") val minSpanW: Int? = null,
    @ColumnInfo(name = "min_span_h") @SerialName("min_span_h") val minSpanH: Int? = null,
    val label: String? = null,
    @ColumnInfo(name = "folder_style") @SerialName("folder_style") val folderStyle: String? = null,
    @ColumnInfo(name = "widget_padding") @SerialName("widget_padding") val widgetPadding: Boolean? = null,
    val extras: Map<String, String>? = null,
)

/**
 * A card in the left panel (milestone F): [type] is MEDIA, CALENDAR or WIDGET; widget cards carry [widgetId] and
 * [widgetProvider], and [height] in dp when the user set one. [widgetPadding] (schema 3) is false for a widget card
 * whose Padding is off; null otherwise, so rows and snapshots from before it read as Padding on. [extras] (schema 4) is
 * the card's extras (`PanelCard.extras`), null when it has none.
 */
@Serializable
@Entity(tableName = "panel_cards")
data class PanelCardEntity(
    @PrimaryKey val id: String,
    val type: String,
    @ColumnInfo(name = "widget_id") @SerialName("widget_id") val widgetId: Int? = null,
    @ColumnInfo(name = "widget_provider") @SerialName("widget_provider") val widgetProvider: String? = null,
    val height: Int? = null,
    val position: Int,
    @ColumnInfo(name = "widget_padding") @SerialName("widget_padding") val widgetPadding: Boolean? = null,
    val extras: Map<String, String>? = null,
)

/**
 * How Room stores `extras` (schema 4): a JSON object of strings in a TEXT column, null for none. Text that doesn't
 * decode reads as no extras rather than a damaged row: extras only ever hold optional values with defaults.
 */
class ExtrasConverters {
    @TypeConverter
    fun fromExtras(extras: Map<String, String>?): String? = extras?.takeIf { it.isNotEmpty() }?.let { Json.encodeToString(it) }

    @TypeConverter
    fun toExtras(text: String?): Map<String, String>? =
        text?.let { runCatching { Json.decodeFromString<Map<String, String>>(it) }.getOrNull() }?.takeIf { it.isNotEmpty() }
}
