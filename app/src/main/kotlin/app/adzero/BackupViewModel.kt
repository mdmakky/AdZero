package app.adzero

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.Backup
import app.adzero.data.BackupException
import app.adzero.data.BackupRepository
import app.adzero.data.SettingsRepository
import app.adzero.feature.settings.BackupPrompt
import app.adzero.vpn.ListUpdateJob
import app.adzero.vpn.ScheduleAlarm
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Export and restore on the settings screen (M5 lane LB, M8 encryption). [prompt] drives the password, summary and
 * result dialogs.
 */
@HiltViewModel
class BackupViewModel @Inject constructor(
    app: Application,
    private val backups: BackupRepository,
    private val settings: SettingsRepository,
    private val schedule: ScheduleAlarm,
) : AndroidViewModel(app) {
    private val _prompt = MutableStateFlow<BackupPrompt?>(null)
    val prompt = _prompt.asStateFlow()

    /** Held only between the password dialog and the file picker, then wiped. Never stored. */
    private var password: CharArray? = null

    /** Before the file picker opens: null exports without encryption. */
    fun prepareExport(password: CharArray?) {
        wipe()
        this.password = password
    }

    /** [uri] null: the picker was cancelled. */
    fun export(uri: Uri?) = viewModelScope.launch {
        if (uri == null) return@launch wipe()
        // Taken over, so that onCleared cannot wipe it while the export is still encrypting with it.
        val key = password.also { password = null }
        val encrypted = key != null
        if (encrypted) _prompt.value = BackupPrompt.Working
        val saved = withContext(NonCancellable) {
            try {
                backups.export(uri, key)
                true
            } catch (e: IOException) {
                false
            } catch (e: SecurityException) {
                false
            } finally {
                key?.fill('\u0000')
            }
        }
        _prompt.value = BackupPrompt.Exported(saved, encrypted)
    }

    private fun wipe() {
        password?.fill('\u0000')
        password = null
    }

    override fun onCleared() = wipe()

    fun read(uri: Uri) = viewModelScope.launch {
        _prompt.value = try {
            when (val r = backups.read(uri)) {
                is BackupRepository.ReadResult.Plain -> BackupPrompt.Confirm(r.backup)
                is BackupRepository.ReadResult.Locked -> BackupPrompt.Locked(r.bytes)
            }
        } catch (e: BackupException) {
            BackupPrompt.Rejected(e.errors)
        } catch (e: IOException) {
            BackupPrompt.Rejected(listOf(e.message ?: "The file could not be read."))
        } catch (e: SecurityException) {
            BackupPrompt.Rejected(listOf("AdZero is not allowed to read that file."))
        }
    }

    /** The password is wiped here whatever happens. A wrong one asks again. */
    fun unlock(bytes: ByteArray, password: CharArray) = viewModelScope.launch {
        _prompt.value = BackupPrompt.Working
        _prompt.value = try {
            BackupPrompt.Confirm(backups.unlock(bytes, password), encrypted = true)
        } catch (e: BackupException) {
            if (e.errors.singleOrNull()?.startsWith("Wrong password") == true) BackupPrompt.Locked(bytes, wrong = true)
            else BackupPrompt.Rejected(e.errors)
        } finally {
            password.fill('\u0000')
        }
    }

    fun restore(backup: Backup) = viewModelScope.launch {
        // Not cancellable: leaving the screen must not leave half a backup restored.
        withContext(NonCancellable) {
            val r = backups.restore(backup)
            // A restore replaces the update settings and the schedules: follow them now, not at the next trigger.
            ListUpdateJob.sync(getApplication(), settings.settings.first())
            schedule.sync()
            _prompt.value = BackupPrompt.Restored(r.fileLists, r.settingsSaved)
        }
    }

    fun dismiss() {
        _prompt.value = null
    }
}
