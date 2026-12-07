package io.github.ninock.pocketlauncher.settings

import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ListItemShapes
import androidx.compose.runtime.Composable
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.core.settings.IntScale
import io.github.ninock.pocketlauncher.prefs.BoolSetting
import io.github.ninock.pocketlauncher.prefs.IntSetting
import io.github.ninock.pocketlauncher.prefs.Setting

/*
 * The settings catalogue's building blocks. A setting is declared once in `Prefs`; showing it is one row entry in
 * `SettingsCatalog`, which picks the row type and its texts. Screens, search and navigation are all derived from the
 * catalogue, so a new row or a new section needs no other change.
 */

/** Always available. */
val Always: () -> Boolean = { true }

/**
 * One row of a section. [title] and [summary] are what the settings search matches. [available] hides the row where
 * it can't work (an API level, say, or a missing app); hidden rows are not searchable either.
 *
 * [available] is observable: the root list, the section screens and the search read it in composition or in
 * `derivedStateOf`, so a row whose [available] reads snapshot state (a [ResumedCheck], say) appears and disappears
 * live, without the screen being reopened.
 */
sealed class SettingRow(
    val id: String,
    @param:StringRes val title: Int,
    @param:StringRes val summary: Int?,
    val available: () -> Boolean,
)

/** An on/off setting. */
class SwitchRow(
    id: String,
    @StringRes title: Int,
    @StringRes summary: Int?,
    val setting: BoolSetting,
    available: () -> Boolean = Always,
) : SettingRow(id, title, summary, available)

/**
 * A number on a stepped slider, with its value shown next to the title by [valueLabel]. While the slider is dragged
 * the value is a draft (see [SettingsViewModel.drafts]): it is shown, and previewed, but stored only on release.
 * A [scale] with an Auto value draws Auto as a chip of its own, not a stop of the slider; [resolved] is what Auto
 * stands for now (null while that isn't known), where the slider's thumb sits while Auto is on.
 */
class SliderRow(
    id: String,
    @StringRes title: Int,
    @StringRes summary: Int?,
    val setting: IntSetting,
    val scale: IntScale,
    val valueLabel: @Composable (Int) -> String,
    available: () -> Boolean = Always,
    val resolved: (@Composable () -> Int?)? = null,
) : SettingRow(id, title, summary, available)

/**
 * One option of a [ChoiceRow]. An option that can't be chosen here is shown with [enabled] false and, in place of its
 * summary, [disabledReason] (for example "Install PocketNews"); the user can't select it, though it may still be the
 * stored value. [icon], when given, is drawn at the option's end (L4: an icon pack's own icon).
 */
class ChoiceOption<T>(
    val value: T,
    val label: String,
    val summary: String? = null,
    val enabled: Boolean = true,
    val disabledReason: String? = null,
    val icon: (@Composable () -> Unit)? = null,
)

/**
 * Exactly one of [options], as a radio list. [options] is composable so it can depend on state (pages, say).
 * [shownAs] maps the stored value to the option that is in effect, for settings clamped when used. [onChosen] runs
 * after the user picks an option (once it is being stored); a target it returns is opened, such as an explanation of
 * what the choice needs.
 */
class ChoiceRow<T>(
    id: String,
    @StringRes title: Int,
    @StringRes summary: Int?,
    val setting: Setting<T>,
    val options: @Composable () -> List<ChoiceOption<T>>,
    val shownAs: (stored: T, options: List<ChoiceOption<T>>) -> T = { stored, _ -> stored },
    available: () -> Boolean = Always,
    val onChosen: (T) -> SettingsTarget? = { null },
) : SettingRow(id, title, summary, available)

/**
 * A row that leads somewhere: another settings page, another app's screen, or an action. [state], when given, is a
 * short current value shown at the end of the row (for example whether a permission is granted).
 */
class NavRow(
    id: String,
    @StringRes title: Int,
    @StringRes summary: Int?,
    val target: SettingsTarget,
    val state: (@Composable () -> String?)? = null,
    available: () -> Boolean = Always,
) : SettingRow(id, title, summary, available)

/** A read-only fact, such as the version. */
class InfoRow(
    id: String,
    @StringRes title: Int,
    @StringRes summary: Int?,
    val value: @Composable () -> String,
    available: () -> Boolean = Always,
) : SettingRow(id, title, summary, available)

/**
 * Anything else, as one or more list items of its own ([cells]); each cell is drawn with the rounded corners of its
 * place in the group. [cells] is composable, so it can follow state: a list of apps with a switch each, say, one cell
 * per app (each a lazy list item). Searchable by [title] and [summary] like any other row. [edits] names the settings
 * the row changes, so the catalogue's checks know every setting has a row.
 */
class CustomRow(
    id: String,
    @StringRes title: Int,
    @StringRes summary: Int?,
    val cells: @Composable () -> List<CustomCell>,
    available: () -> Boolean = Always,
    val edits: List<Setting<*>> = emptyList(),
) : SettingRow(id, title, summary, available) {
    companion object {
        /** A custom row that is a single list item. */
        fun single(
            id: String,
            @StringRes title: Int,
            @StringRes summary: Int?,
            available: () -> Boolean = Always,
            content: @Composable (shapes: ListItemShapes, highlighted: Boolean) -> Unit,
        ): CustomRow = CustomRow(id, title, summary, cells = { listOf(CustomCell(id, content)) }, available = available)
    }
}

/** One list item of a [CustomRow]; [key] must be unique within the row. */
class CustomCell(val key: String, val content: @Composable (shapes: ListItemShapes, highlighted: Boolean) -> Unit)

/** Where a [NavRow] leads. */
sealed interface SettingsTarget {
    /** Another settings screen, declared in [SettingsCatalog.pages]. */
    data class Page(val id: String) : SettingsTarget

    /** Another app's screen (a system settings page, or a browser for a link); [intent] is built on tap. */
    class External(val intent: (Context, SettingsViewModel) -> Intent) : SettingsTarget

    /**
     * Runs [action] once the user has accepted [confirmation]. [action] returns the message to show afterwards, as
     * a string resource.
     */
    class Run(val confirmation: Confirmation, val action: suspend (SettingsViewModel) -> Int) : SettingsTarget

    /** Explains something in [confirmation]'s dialog; going ahead opens [then] (another app's screen). */
    class Explain(val confirmation: Confirmation, val then: External) : SettingsTarget
}

/** A confirmation dialog: [title], [text], and the label of the button that goes ahead. */
class Confirmation(
    @param:StringRes val title: Int,
    @param:StringRes val text: Int,
    @param:StringRes val confirm: Int,
)

/** Rows shown together in one rounded group, under an optional [title]. */
class RowGroup(@param:StringRes val title: Int?, val rows: List<SettingRow>)

/**
 * One section of the settings screen. It appears on the root, and can be opened with
 * `Action.OpenSettings(section)`, once it has an available row. [header] is pinned above the rows (the home
 * preview, for example).
 */
class SectionSpec(
    val section: SettingsSection,
    @param:StringRes val title: Int,
    @param:StringRes val summary: Int,
    val groups: List<RowGroup>,
    val header: (@Composable () -> Unit)? = null,
) {
    val rows: List<SettingRow> get() = groups.flatMap { it.rows }

    fun availableGroups(): List<RowGroup> =
        groups.map { RowGroup(it.title, it.rows.filter { row -> row.available() }) }.filter { it.rows.isNotEmpty() }

    /** Shown on the root (and reachable) once some row is available. */
    val isShown: Boolean get() = rows.any { it.available() }
}

/** A settings screen below a section, such as a license text. [content] gets the padding of the top bar. */
class PageSpec(
    val id: String,
    @param:StringRes val title: Int,
    val content: @Composable (PaddingValues) -> Unit,
)
