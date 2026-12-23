package app.adzero.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/** The unattended update pass run by the list update job (M5, D2/D3). */
@Singleton
class ListUpdater @Inject constructor(private val filters: FilterRepository) {
    /**
     * Checks every enabled list that has a URL, one after another, through [FilterRepository.update] (so it shares
     * the manual button's lock). Never accepts a smaller list (D4). Returns how many checks failed; each failure is
     * recorded on its list and the list in use stays.
     */
    suspend fun updateAll(): Int = filters.blocklists.first().filter { it.enabled && it.url != null }.count {
        try {
            filters.update(it.id)
            false
        } catch (e: ImportException) {
            true
        }
    }
}
