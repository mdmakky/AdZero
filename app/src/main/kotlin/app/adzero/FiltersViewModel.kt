package app.adzero

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.EventLog
import app.adzero.data.FilterRepository
import app.adzero.data.ImportError
import app.adzero.data.ImportException
import app.adzero.data.SettingsRepository
import app.adzero.vpn.ListUpdateJob
import app.adzero.engine.Category
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Adding and updating lists. App-wide, not per screen: a download started on one screen goes on when the user leaves it,
 * and every screen shows that it is still running.
 */
@Singleton
class ListImports @Inject constructor() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val working = MutableStateFlow(false)
    val error = MutableStateFlow<ImportError?>(null)

    fun start(block: suspend () -> Unit) {
        scope.launch {
            working.value = true
            error.value = null
            try {
                block()
            } catch (e: ImportException) {
                error.value = e.error
            } finally {
                working.value = false
            }
        }
    }
}

/** Backs the activity screen and the blocklists and rules screen. */
@HiltViewModel
class FiltersViewModel @Inject constructor(
    private val filters: FilterRepository,
    private val log: EventLog,
    private val settings: SettingsRepository,
    private val imports: ListImports,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val whileShown = SharingStarted.WhileSubscribed(5_000)

    val blocklists = filters.blocklists.stateIn(viewModelScope, whileShown, emptyList())
    val rules = filters.rules.stateIn(viewModelScope, whileShown, emptyList())
    val working = imports.working.asStateFlow()
    val error = imports.error.asStateFlow()
    val progress = filters.progress.asStateFlow()

    /** M8: notes on the user's rules. Collecting compiles the enabled lists, shared with the service. */
    val ruleNotes = filters.ruleNotes.stateIn(viewModelScope, whileShown, emptyMap())

    /** M8: null until the user asks; cleared when the lists change, since the numbers would be stale. */
    val overlap = MutableStateFlow<Map<Long, Int>?>(null)

    fun checkOverlap() = run {
        imports.working.value = true
        try {
            overlap.value = filters.overlap()
        } finally {
            imports.working.value = false
        }
    }

    val blockedOnly = MutableStateFlow(false)

    @OptIn(ExperimentalCoroutinesApi::class)
    val events = blockedOnly.flatMapLatest(log::recent).stateIn(viewModelScope, whileShown, emptyList())

    fun clearLog() = run { log.clear() }
    fun setRule(domain: String, allow: Boolean) = run { filters.setRule(domain, allow) }
    fun deleteRule(domain: String) = run { filters.deleteRule(domain) }
    fun setListEnabled(id: Long, enabled: Boolean) = run { overlap.value = null; filters.setEnabled(id, enabled) }
    fun removeList(id: Long) = run { overlap.value = null; filters.delete(id) }

    fun updateList(id: Long) = import { filters.update(id) }

    /** Updates every list in turn; one failure doesn't stop the rest, and the first one is reported. */
    fun updateAll(ids: List<Long>) = import {
        var first: ImportException? = null
        ids.forEach { id -> try { filters.update(id) } catch (e: ImportException) { first = first ?: e } }
        first?.let { throw it }
    }
    fun acceptSmaller(id: Long) = import { filters.update(id, acceptSmaller = true) }

    fun setAutoUpdate(on: Boolean) = schedule { settings.setAutoUpdate(on) }
    fun setUpdateInterval(hours: Long) = schedule { settings.setUpdateIntervalHours(hours) }
    fun setUnmeteredOnly(on: Boolean) = schedule { settings.setUpdateUnmeteredOnly(on) }

    /** Saves an update setting, then makes the scheduled job match (M5, D2). */
    private fun schedule(save: suspend () -> Unit) = run {
        save()
        ListUpdateJob.sync(context, settings.settings.first())
    }
    fun addUrl(url: String, category: Category) = import { filters.addFromUrl(url, category) }
    fun addFile(uri: Uri, category: Category) = import { filters.addFromFile(uri, category) }
    fun addPreset(url: String) = import { FilterRepository.PRESETS.find { it.url == url }?.let { filters.addPreset(it) } }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private fun import(block: suspend () -> Unit) {
        overlap.value = null
        imports.start(block)
    }
}
