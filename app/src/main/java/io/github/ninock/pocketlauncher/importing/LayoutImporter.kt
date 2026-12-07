package io.github.ninock.pocketlauncher.importing

import android.net.Uri
import android.os.Process
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.importing.BackupException
import io.github.ninock.pocketlauncher.core.importing.BackupProblem
import io.github.ninock.pocketlauncher.core.importing.ImportPlan
import io.github.ninock.pocketlauncher.core.importing.ImportTargets
import io.github.ninock.pocketlauncher.core.importing.planImport
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.settings.resetToFirstPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * L3: Settings › Home › Import from another launcher. Reads a Nova Launcher or Lawnchair backup into an [ImportPlan]
 * for this home ([preview]), and replaces home with it once the user has seen it ([apply]).
 */
class LayoutImporter(private val graph: AppGraph) {
    private val reader = BackupReader(graph.app)

    /**
     * The plan for the backup at [uri] on [geometry]: its apps matched to those installed, its deep shortcuts to those
     * this launcher may pin, its widgets named as the widget list names them. Throws a [BackupException] when the file
     * can't be read as a backup.
     */
    suspend fun preview(uri: Uri, geometry: HomeGeometry): ImportPlan {
        val apps = graph.catalog.state.first { it.loaded }.apps
        return withContext(Dispatchers.IO) {
            val backup = reader.read(uri)
            val profiles = graph.catalog.profiles()
            val personal = profiles.firstOrNull { it.user == Process.myUserHandle() }?.serial
                ?: profiles.firstOrNull { it.kind == ProfileKind.PERSONAL }?.serial
                ?: PERSONAL_SERIAL
            // Asked only for what the backup holds: one shortcut query per app with deep shortcuts, the widget list
            // only when there are widgets.
            val pinnable = HashMap<Pair<String, Long>, Map<String, String>>()
            val widgetNames by lazy(LazyThreadSafetyMode.NONE) { widgetNames() }
            val targets = ImportTargets(
                apps = apps.map { it.key },
                personalSerial = personal,
                profiles = profiles.mapTo(HashSet()) { it.serial },
                shortcutLabel = { pkg, id, serial -> pinnable.getOrPut(pkg to serial) { graph.shortcuts.pinnable(pkg, serial) }[id] },
                widgetLabel = { provider, serial -> widgetNames[provider to serial] },
            )
            planImport(backup, targets, geometry) { UUID.randomUUID().toString() }
        }
    }

    /**
     * Replaces home with [plan]'s layout, as Reset home layout does: a snapshot of the current layout first, the deep
     * shortcuts pinned for this launcher, the old widgets' ids freed, the default page back to the first. False, with
     * nothing changed, when it was refused.
     */
    suspend fun apply(plan: ImportPlan): Boolean = resetToFirstPage(graph.settings) { graph.editor.reset(plan.layout) }

    /** Every widget the widget list offers, by provider and profile, named "Widget (App)" when the two differ. */
    private fun widgetNames(): Map<Pair<String, Long>, String> = graph.widgets.providers().associate { provider ->
        val choice = provider.choice
        val name = if (choice.label == choice.appLabel) choice.label else graph.app.getString(R.string.import_widget_name, choice.label, choice.appLabel)
        (choice.provider to choice.userSerial) to name
    }

    private companion object {
        /** The personal profile's serial number when the system lists no profile at all. */
        const val PERSONAL_SERIAL = 0L
    }
}

/** What the import screen shows. */
sealed interface ImportState {
    /** Waiting for a file. */
    data object Idle : ImportState

    /** Reading the file the user picked. */
    data object Reading : ImportState

    /** The file couldn't be read: [message] (a string resource) says why. */
    data class Failed(@param:StringRes val message: Int) : ImportState

    /** The preview of [plan]; [importing] while home is being replaced, [failed] when that was refused. */
    data class Ready(val plan: ImportPlan, val importing: Boolean = false, val failed: Boolean = false) : ImportState

    /** Home was replaced. */
    data object Done : ImportState
}

/** The import screen's state, kept across rotations; reading and replacing run in its scope. */
class LayoutImportModel(private val graph: AppGraph) : ViewModel() {
    private val importer = LayoutImporter(graph)
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state.asStateFlow()
    private var reading: Job? = null

    /**
     * Reads the backup at [uri] into a preview, for home's grid ([fallback], the settings preview's grid, when home
     * hasn't measured itself in this process). A file picked while another is read replaces it.
     */
    fun read(uri: Uri, fallback: HomeGeometry?) {
        if ((_state.value as? ImportState.Ready)?.importing == true) return
        reading?.cancel()
        _state.value = ImportState.Reading
        reading = viewModelScope.launch {
            val geometry = graph.layout.geometry.value ?: fallback
            _state.value = if (geometry == null) {
                ImportState.Failed(R.string.import_no_grid)
            } else {
                try {
                    ImportState.Ready(importer.preview(uri, geometry))
                } catch (e: BackupException) {
                    Log.w(TAG, "Backup not read: ${e.message}", e.cause)
                    ImportState.Failed(messageOf(e.problem))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Backup not read", e)
                    ImportState.Failed(R.string.import_unreadable)
                }
            }
        }
    }

    /** Replaces home with the previewed layout. */
    fun import() {
        val ready = _state.value as? ImportState.Ready ?: return
        if (ready.importing || !ready.plan.hasItems) return
        _state.value = ready.copy(importing = true, failed = false)
        viewModelScope.launch {
            val replaced = try {
                importer.apply(ready.plan)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Import failed", e)
                false
            }
            _state.value = if (replaced) ImportState.Done else ready.copy(importing = false, failed = true)
        }
    }

    private fun messageOf(problem: BackupProblem): Int = when (problem) {
        BackupProblem.NOT_A_BACKUP -> R.string.import_not_a_backup
        BackupProblem.TOO_LARGE -> R.string.import_too_large
        BackupProblem.UNREADABLE -> R.string.import_unreadable
    }

    private companion object {
        const val TAG = "LayoutImport"
    }
}
