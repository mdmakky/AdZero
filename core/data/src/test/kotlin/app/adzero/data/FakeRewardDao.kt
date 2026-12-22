package app.adzero.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory [RewardDao] for JVM tests; the SQL itself is covered by `RewardDaoTest` on a device. */
internal class FakeRewardDao : RewardDao {
    val sessions = MutableStateFlow(emptyList<AdSession>())
    val sessionDomains = MutableStateFlow(emptyList<AdSessionDomain>())
    val allowanceRows = MutableStateFlow(emptyList<AdAllowance>())
    val appRows = MutableStateFlow(emptyList<RewardApp>())
    private var nextId = 1L

    override suspend fun insertSession(session: AdSession): Long {
        val id = nextId++
        sessions.value += session.copy(id = id)
        return id
    }

    override suspend fun updateSession(session: AdSession): Int {
        if (sessions.value.none { it.id == session.id }) return 0
        sessions.value = sessions.value.map { if (it.id == session.id) session else it }
        return 1
    }

    override suspend fun upsertDomains(domains: List<AdSessionDomain>) {
        val keys = domains.map { Triple(it.sessionId, it.domain, it.blocked) }.toSet()
        sessionDomains.value = sessionDomains.value.filter { Triple(it.sessionId, it.domain, it.blocked) !in keys } + domains
    }

    override fun sessions(from: Long): Flow<List<AdSession>> = sessions.map { all -> all.filter { it.startedAt >= from }.sortedByDescending { it.startedAt } }
    override fun sessionsOf(uid: Int, from: Long): Flow<List<AdSession>> = sessions(from).map { all -> all.filter { it.uid == uid } }
    override fun session(id: Long): Flow<AdSession?> = sessions.map { all -> all.find { it.id == id } }
    override fun domains(id: Long): Flow<List<AdSessionDomain>> = sessionDomains.map { all -> all.filter { it.sessionId == id } }

    override suspend fun trimAge(before: Long) = removeSessions { it.startedAt < before }

    override suspend fun trimRows(keep: Int) {
        val drop = sessions.value.sortedBy { it.startedAt }.take(maxOf(0, sessions.value.size - keep)).toSet()
        removeSessions { it in drop }
    }

    override suspend fun clearSessions() = removeSessions { true }

    private fun removeSessions(which: (AdSession) -> Boolean) {
        val gone = sessions.value.filter(which).map { it.id }.toSet()
        sessions.value = sessions.value.filter { it.id !in gone }
        sessionDomains.value = sessionDomains.value.filter { it.sessionId !in gone } // the foreign key cascade
    }

    override fun allowances(now: Long): Flow<List<AdAllowance>> = allowanceRows.map { all -> all.filter { it.until > now }.sortedBy { it.until } }

    override suspend fun upsertAllowance(allowance: AdAllowance) {
        allowanceRows.value = allowanceRows.value.filter { it.packageName != allowance.packageName } + allowance
    }

    override suspend fun deleteAllowance(packageName: String) {
        allowanceRows.value = allowanceRows.value.filter { it.packageName != packageName }
    }

    override suspend fun deleteExpiredAllowances(now: Long) {
        allowanceRows.value = allowanceRows.value.filter { it.until > now }
    }

    override fun apps(): Flow<List<RewardApp>> = appRows

    override suspend fun upsertApp(app: RewardApp) {
        appRows.value = appRows.value.filter { it.packageName != app.packageName } + app
    }

    override suspend fun app(packageName: String): RewardApp? = appRows.value.find { it.packageName == packageName }
}

/** Settings without a file, so tests can run on virtual time. */
internal fun memorySettings() = SettingsRepository(object : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) = transform(state.value).also { state.value = it }
})
