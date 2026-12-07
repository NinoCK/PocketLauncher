package io.github.ninock.pocketlauncher.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.backup.HomeBackups
import io.github.ninock.pocketlauncher.backup.PreparedRestore
import io.github.ninock.pocketlauncher.backup.RestoreOutcome
import io.github.ninock.pocketlauncher.backup.RestoreProblem
import io.github.ninock.pocketlauncher.backup.RestoreRead
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings › Backup & restore (L2): one thing at a time, saving a backup, reading one, or restoring it after the
 * user confirmed its summary. Each outcome is told once through [messages] (string resources), which the rows pass
 * to the settings screen's snackbar. Writing a file and applying a restore run to their end even if the screen goes.
 */
class BackupViewModel(private val backups: HomeBackups) : ViewModel() {
    /** Where Backup & restore is. */
    sealed interface State {
        /** Nothing running: both rows can be used. */
        data object Idle : State

        /** A backup file is being written. */
        data object Saving : State

        /** A picked file is being read and planned. */
        data object Reading : State

        /** A backup was read: its [restore] waits for the user's yes. */
        data class Confirm(val restore: PreparedRestore) : State

        /** The confirmed [restore] is being applied. */
        data class Restoring(val restore: PreparedRestore) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)

    val state: StateFlow<State> = _state.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)

    /** Outcomes to show, as string resources, each delivered to one collector. */
    val messages: Flow<Int> = _messages.receiveAsFlow()

    /** Writes a backup to [uri], the document the user just created. */
    fun backUp(uri: Uri) {
        if (_state.value != State.Idle) return
        _state.value = State.Saving
        viewModelScope.launch {
            val saved = withContext(NonCancellable) { backups.backUp(uri) }
            _state.value = State.Idle
            _messages.send(if (saved) R.string.backup_saved else R.string.backup_save_failed)
        }
    }

    /** Reads the backup at [uri], the file the user just picked, and asks to confirm its restore (or says what's wrong). */
    fun open(uri: Uri) {
        if (_state.value != State.Idle) return
        _state.value = State.Reading
        viewModelScope.launch {
            when (val read = backups.prepare(uri)) {
                is RestoreRead.Ready -> _state.value = State.Confirm(read.restore)
                is RestoreRead.Problem -> {
                    _state.value = State.Idle
                    _messages.send(
                        when (read.problem) {
                            RestoreProblem.UNREADABLE -> R.string.backup_unreadable
                            RestoreProblem.NOT_A_BACKUP -> R.string.backup_not_a_backup
                            RestoreProblem.TOO_NEW -> R.string.backup_too_new
                            RestoreProblem.DAMAGED -> R.string.backup_damaged
                        },
                    )
                }
            }
        }
    }

    /** The user confirmed the restore shown: applies it. */
    fun confirm() {
        val confirm = _state.value as? State.Confirm ?: return
        _state.value = State.Restoring(confirm.restore)
        viewModelScope.launch {
            val outcome = withContext(NonCancellable) { backups.restore(confirm.restore) }
            _state.value = State.Idle
            _messages.send(
                when (outcome) {
                    RestoreOutcome.RESTORED -> R.string.backup_restored
                    RestoreOutcome.HOME_FAILED -> R.string.backup_restore_failed
                    RestoreOutcome.SETTINGS_FAILED -> R.string.backup_restore_settings_failed
                },
            )
        }
    }

    /** The user said no to the restore shown. */
    fun dismiss() {
        if (_state.value is State.Confirm) _state.value = State.Idle
    }
}
