package io.github.ninock.pocketlauncher.drawer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.apps.WorkToggleResult
import io.github.ninock.pocketlauncher.core.drawer.DrawerModel
import io.github.ninock.pocketlauncher.core.drawer.DrawerPage
import io.github.ninock.pocketlauncher.home.HomeViewModel

/**
 * The work-profile apps ([page]: in the drawer's sort, L11): greyed with a resume card while paused, otherwise with a
 * pause button at the end. [onWorkToggled] receives every pause/resume outcome, so the drawer can explain a refusal.
 */
@Composable
fun WorkTab(
    model: DrawerModel,
    page: DrawerPage,
    columns: Int,
    gridState: LazyGridState,
    vm: HomeViewModel,
    onLaunchFailed: () -> Unit,
    onWorkToggled: (WorkToggleResult) -> Unit,
    nestedScroll: NestedScrollConnection,
    modifier: Modifier = Modifier,
    letterBar: Boolean = true,
) {
    val paused = model.workPaused
    val toggle: (Boolean) -> Unit = { target -> onWorkToggled(vm.setWorkPaused(target)) }
    val currentToggle by rememberUpdatedState(toggle)
    val headers = remember(paused, vm) {
        GridHeaders(card = if (paused) ({ PausedCard(onResume = { currentToggle(false) }) }) else null)
    }
    AppGrid(
        items = page.items,
        columns = columns,
        sections = page.sections,
        gridState = gridState,
        vm = vm,
        onLaunchFailed = onLaunchFailed,
        nestedScroll = nestedScroll,
        modifier = modifier,
        headers = headers,
        greyAll = paused,
        footer = if (paused) null else ({ PauseButton(onPause = { toggle(true) }) }),
        // Every app here is a work app: no badge needed.
        workBadges = false,
        letterBar = letterBar,
    )
}

@Composable
private fun PausedCard(onResume: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.work_paused_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onResume) { Text(stringResource(R.string.work_resume)) }
        }
    }
}

@Composable
private fun PauseButton(onPause: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        TextButton(onClick = onPause) { Text(stringResource(R.string.work_pause)) }
    }
}
