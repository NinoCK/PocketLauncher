package io.github.ninock.pocketlauncher.core.panel

import io.github.ninock.pocketlauncher.core.news.FeedContract

/** What the left panel shows (spec §5.4; Settings › Panel). */
enum class PanelMode { CARDS, NEWS, BOTH }

/** A tab of the left panel; both show only in [PanelMode.BOTH]. */
enum class PanelTab { CARDS, NEWS }

/**
 * How the News tab can reach PocketNews (spec §5.4, §6.9):
 * - [READY]: the provider answers with a contract version the launcher can use;
 * - [MISSING]: no provider (PocketNews isn't installed, or is older than 1.3.0), or it threw on the way;
 * - [TOO_OLD]: a provider whose `info` gives a version below [FeedContract.VERSION] (or no `info` at all);
 * - [NO_PERMISSION]: the provider is there, but the launcher doesn't hold its `READ_FEED` permission. A normal
 *   permission is granted at install time only, so PocketLauncher was installed before PocketNews 1.3.0 and needs
 *   reinstalling (or updating) to receive it.
 */
enum class FeedStatus { READY, MISSING, TOO_OLD, NO_PERMISSION }

/** What PocketNews's `info` call gave: a [Answered] version (0 when the bundle had none), a refusal, or a failure. */
sealed interface FeedInfo {
    /** `info` answered; [version] is its `contract_version`, 0 for no bundle or no key (a provider without `info`). */
    data class Answered(val version: Int) : FeedInfo

    /** The provider refused the launcher (a `SecurityException`): the permission is missing. */
    data object Refused : FeedInfo

    /** The call failed any other way (the provider died, threw): treated as missing, never a crash. */
    data object Failed : FeedInfo
}

/**
 * Where PocketNews stands for the launcher. [providerFound]: `resolveContentProvider` found the feed authority of a
 * PocketNews build; [permissionGranted]: the launcher holds that build's `READ_FEED`; [info]: what `info` answered, or
 * null when it wasn't asked (no provider, or no permission).
 */
fun feedStatus(providerFound: Boolean, permissionGranted: Boolean, info: FeedInfo?, minVersion: Int = FeedContract.VERSION): FeedStatus = when {
    !providerFound -> FeedStatus.MISSING
    !permissionGranted -> FeedStatus.NO_PERMISSION
    info == null || info is FeedInfo.Failed -> FeedStatus.MISSING
    info is FeedInfo.Refused -> FeedStatus.NO_PERMISSION
    (info as FeedInfo.Answered).version < minVersion -> FeedStatus.TOO_OLD
    else -> FeedStatus.READY
}

/** Why a News mode can't be chosen now: what its settings row says instead of its summary. */
enum class ModeBlock {
    /** PocketNews isn't installed: "Install PocketNews". */
    INSTALL_POCKETNEWS,

    /** PocketNews is too old for the contract: "Update PocketNews". */
    UPDATE_POCKETNEWS,

    /** PocketNews is there, but the launcher lacks its permission: "Reinstall PocketLauncher to connect to PocketNews". */
    REINSTALL_LAUNCHER,

    /** PocketNews hasn't been checked yet. */
    CHECKING,
}

/** One option of the panel-mode setting: whether it can be chosen, and if not, why. */
data class ModeChoice(val mode: PanelMode, val enabled: Boolean, val blockedBy: ModeBlock? = null)

/**
 * The panel-mode setting's options (spec §5.4): Cards can always be chosen; News and Both only while PocketNews is
 * [FeedStatus.READY]. Otherwise they say what is missing. [feed] null means not checked yet.
 */
fun panelModeChoices(feed: FeedStatus?): List<ModeChoice> {
    val block = when (feed) {
        FeedStatus.READY -> null
        FeedStatus.MISSING -> ModeBlock.INSTALL_POCKETNEWS
        FeedStatus.TOO_OLD -> ModeBlock.UPDATE_POCKETNEWS
        FeedStatus.NO_PERMISSION -> ModeBlock.REINSTALL_LAUNCHER
        null -> ModeBlock.CHECKING
    }
    return PanelMode.entries.map { mode ->
        if (mode == PanelMode.CARDS || block == null) ModeChoice(mode, enabled = true) else ModeChoice(mode, enabled = false, blockedBy = block)
    }
}

/**
 * The tabs the panel shows for [mode]: one in Cards or News mode, both in Both mode, except while PocketNews isn't
 * installed at all ([FeedStatus.MISSING]): Both then shows the Cards alone, without a tab row, rather than a News tab
 * that can only ask for an app the user never installed. A PocketNews that is too old or lacks the permission keeps
 * its tab, which says what to do. News only keeps its tab whatever the feed says (it was chosen while PocketNews
 * worked); the tab explains what changed.
 */
fun panelTabs(mode: PanelMode, feed: FeedStatus?): List<PanelTab> = when (mode) {
    PanelMode.CARDS -> listOf(PanelTab.CARDS)
    PanelMode.NEWS -> listOf(PanelTab.NEWS)
    PanelMode.BOTH -> if (feed == FeedStatus.MISSING) listOf(PanelTab.CARDS) else listOf(PanelTab.CARDS, PanelTab.NEWS)
}

/** The tab to show among [tabs]: the last one used when it is there, else the first. */
fun shownTab(tabs: List<PanelTab>, lastTab: PanelTab): PanelTab = if (lastTab in tabs) lastTab else tabs.first()
