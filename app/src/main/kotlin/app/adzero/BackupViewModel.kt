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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Export and restore on the settings screen (M5 lane LB). [prompt] drives the warning, summary and result dialogs. */
@HiltViewModel
class BackupViewModel @Inject constructor(
    app: Application,
    private val backups: BackupRepository,
    private val settings: SettingsRepository,
    private val schedule: ScheduleAlarm,
) : AndroidViewModel(app) {
    private val _prompt = MutableStateFlow<BackupPrompt?>(null)
    val prompt = _prompt.asStateFlow()

    fun export(uri: Uri) = viewModelScope.launch {
        _prompt.value = BackupPrompt.Exported(
            try {
                backups.export(uri)
                true
            } catch (e: IOException) {
                false
            } catch (e: SecurityException) {
                false
            },
        )
    }

    fun read(uri: Uri) = viewModelScope.launch {
        _prompt.value = try {
            BackupPrompt.Confirm(backups.read(uri))
        } catch (e: BackupException) {
            BackupPrompt.Rejected(e.errors)
        } catch (e: IOException) {
            BackupPrompt.Rejected(listOf(e.message ?: "The file could not be read."))
        } catch (e: SecurityException) {
            BackupPrompt.Rejected(listOf("AdZero is not allowed to read that file."))
        }
    }

    fun restore(backup: Backup) = viewModelScope.launch {
        val r = backups.restore(backup)
        // A restore replaces the update settings and the schedules: follow them now, not at the next trigger.
        ListUpdateJob.sync(getApplication(), settings.settings.first())
        schedule.sync()
        _prompt.value = BackupPrompt.Restored(r.fileLists, r.settingsSaved)
    }

    fun dismiss() {
        _prompt.value = null
    }
}
