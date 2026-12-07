package io.github.ninock.pocketlauncher.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.icons.InstalledIconPack
import io.github.ninock.pocketlauncher.icons.rememberPackageIcon
import io.github.ninock.pocketlauncher.prefs.Prefs

/**
 * L4: Settings › Icons & look › Icon pack's options: System icons (stored as an empty package), then each installed
 * icon pack with its own icon, by label; checked again on every resume, so a pack just installed is there. None while
 * the first check runs. Whenever another pack is chosen, [styles] (whether it can style the apps it has no icon for)
 * is checked again, so the row that offers that follows the choice at once.
 */
@Composable
internal fun iconPackOptions(styles: ResumedCheck<Boolean>): List<ChoiceOption<String>> {
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val packs = rememberResumedCheck<List<InstalledIconPack>?>(null) { it.iconPacks.installed() }
    val stored = rememberStored(Prefs.IconPack)
    LaunchedEffect(stored) { if (stored != null) styles.refresh(graph) }
    packs ?: return emptyList()
    val system = ChoiceOption(
        "",
        stringResource(R.string.settings_icon_pack_system),
        stringResource(if (packs.isEmpty()) R.string.settings_icon_pack_none else R.string.settings_icon_pack_system_summary),
    )
    return listOf(system) + packs.map { pack -> ChoiceOption(pack.packageName, pack.label, icon = { PackIcon(pack.packageName) }) }
}

/** A pack's own icon at the end of its option. */
@Composable
private fun PackIcon(packageName: String) {
    val icon = rememberPackageIcon(packageName)
    Box(Modifier.size(40.dp)) { if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(40.dp)) }
}
