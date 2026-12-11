package io.github.ninock.pocketlauncher.core.panel

import io.github.ninock.pocketlauncher.core.news.FeedContract

/**
 * What the left panel shows (spec §5.4; Settings › Panel). [GOOGLE] is Google's own Discover panel (L19), drawn by the
 * Google app; while it can't be reached, our panel shows its Cards instead.
 */
enum class PanelMode { CARDS, NEWS, BOTH, GOOGLE }

/** A tab of the left panel; both show only in [PanelMode.BOTH]. */
enum class PanelTab { CARDS, NEWS }

/**
 * How the News tab can reach PocketNews (spec §5.4, §6.9):
 * - [READY]: the provider answers with a contract version the launcher can use;
 * - [MISSING]: no PocketNews package is installed at all, or its provider threw on the way;
 * - [TOO_OLD]: PocketNews is installed but has no feed provider (it is older than 1.3.0, which added it), or its
 *   `info` gives a version below [FeedContract.VERSION] (or no `info` at all): "Update PocketNews";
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
 * null when it wasn't asked (no provider, or no permission); [packageInstalled]: without a provider, whether a
 * PocketNews package is installed all the same (`getPackageInfo`), which makes it a PocketNews too old to share its
 * feed rather than a missing one.
 */
fun feedStatus(
    providerFound: Boolean,
    permissionGranted: Boolean,
    info: FeedInfo?,
    packageInstalled: Boolean = false,
    minVersion: Int = FeedContract.VERSION,
): FeedStatus = when {
    !providerFound -> if (packageInstalled) FeedStatus.TOO_OLD else FeedStatus.MISSING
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

    /** Not checked yet (PocketNews for the News modes, the Google app and the bridge for Google). */
    CHECKING,

    /** The Google app (its overlay service) isn't there: "Install the Google app". */
    INSTALL_GOOGLE_APP,

    /** The launcher needs PocketLauncher Feed, the bridge, signed with its own key: "Install PocketLauncher Feed". */
    INSTALL_FEED_BRIDGE,
}

/** One option of the panel-mode setting: whether it can be chosen, and if not, why. */
data class ModeChoice(val mode: PanelMode, val enabled: Boolean, val blockedBy: ModeBlock? = null)

/**
 * The panel-mode setting's options (spec §5.4): Cards can always be chosen; News and Both only while PocketNews is
 * [FeedStatus.READY]; Google only while its panel is [GoogleFeedStatus.AVAILABLE]. Otherwise they say what is missing.
 * [feed] and [google] null mean not checked yet.
 */
fun panelModeChoices(feed: FeedStatus?, google: GoogleFeedStatus?): List<ModeChoice> {
    val newsBlock = when (feed) {
        FeedStatus.READY -> null
        FeedStatus.MISSING -> ModeBlock.INSTALL_POCKETNEWS
        FeedStatus.TOO_OLD -> ModeBlock.UPDATE_POCKETNEWS
        FeedStatus.NO_PERMISSION -> ModeBlock.REINSTALL_LAUNCHER
        null -> ModeBlock.CHECKING
    }
    val googleBlock = when (google) {
        GoogleFeedStatus.AVAILABLE -> null
        GoogleFeedStatus.NO_GOOGLE_APP -> ModeBlock.INSTALL_GOOGLE_APP
        GoogleFeedStatus.NO_BRIDGE -> ModeBlock.INSTALL_FEED_BRIDGE
        null -> ModeBlock.CHECKING
    }
    return PanelMode.entries.map { mode ->
        val block = when (mode) {
            PanelMode.CARDS -> null
            PanelMode.NEWS, PanelMode.BOTH -> newsBlock
            PanelMode.GOOGLE -> googleBlock
        }
        if (block == null) ModeChoice(mode, enabled = true) else ModeChoice(mode, enabled = false, blockedBy = block)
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
    // Our panel shows in Google mode only while Google's can't be reached: its Cards.
    PanelMode.CARDS, PanelMode.GOOGLE -> listOf(PanelTab.CARDS)
    PanelMode.NEWS -> listOf(PanelTab.NEWS)
    PanelMode.BOTH -> if (feed == FeedStatus.MISSING) listOf(PanelTab.CARDS) else listOf(PanelTab.CARDS, PanelTab.NEWS)
}

/** The tab to show among [tabs]: the last one used when it is there, else the first. */
fun shownTab(tabs: List<PanelTab>, lastTab: PanelTab): PanelTab = if (lastTab in tabs) lastTab else tabs.first()

/**
 * PocketNews as the News tab knows it: its [status] (null: not known yet), the build it is ([packageName]), and
 * whether that status is what the provider's own `info` said ([fromInfo]), rather than what a presence check made of
 * the provider being absent or the permission missing.
 */
data class FeedSeen(val status: FeedStatus?, val packageName: String?, val fromInfo: Boolean = false)

/**
 * What the News tab keeps after the presence check home runs on every resume ([found]: `resolveContentProvider`,
 * the build's permission, and whether a PocketNews package is installed; no provider call) when it knew [current]:
 * - **found ready** (a provider, and permitted) for the same build: [current] is kept when the provider's own `info`
 *   said ready or too old ([FeedSeen.fromInfo]), and whenever the tab is [connected] (its session's check is the one
 *   that counts: a provider that resolves but throws stays missing until the tab connects again);
 * - **found ready** otherwise (another build, a verdict no `info` gave, such as too old because no provider existed
 *   then, or missing, no permission, or unknown): the status becomes unknown, for the tab to check `info` when it
 *   connects;
 * - **anything else** (missing, too old, no permission): that is the status now.
 */
fun mergePresence(current: FeedSeen, found: FeedSeen, connected: Boolean): FeedSeen {
    if (found.status != FeedStatus.READY) return found
    val sameBuild = current.packageName == found.packageName
    val infoSaid = current.fromInfo && (current.status == FeedStatus.READY || current.status == FeedStatus.TOO_OLD)
    val keep = sameBuild && (connected || infoSaid)
    return if (keep) current else FeedSeen(null, found.packageName)
}
