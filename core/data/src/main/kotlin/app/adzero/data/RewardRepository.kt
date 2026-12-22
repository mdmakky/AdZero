package app.adzero.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

/** Read models of stored ad activity for the "Ads & rewards" screens. Times are wall-clock milliseconds. */
@Singleton
class RewardRepository @Inject constructor(private val dao: RewardDao) {
    /** Sessions started at or after [from], newest first; [DomainStat.NO_UID] rows are the "App not recorded" bucket. */
    fun recent(from: Long): Flow<List<AdSession>> = dao.sessions(from)

    fun ofApp(uid: Int, from: Long): Flow<List<AdSession>> = dao.sessionsOf(uid, from)

    /** Null once "Clear" or the retention removed it. */
    fun session(id: Long): Flow<AdSession?> = dao.session(id)

    /** Blocked rows first, then the busiest. */
    fun domains(id: Long): Flow<List<AdSessionDomain>> = dao.domains(id)
}
