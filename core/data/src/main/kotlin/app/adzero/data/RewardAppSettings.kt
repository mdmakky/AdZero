package app.adzero.data

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Per-app ad activity choices. An app with no row has the defaults: monitor on, notify off. */
@Singleton
class RewardAppSettings @Inject constructor(private val dao: RewardDao) {
    /** Only apps the user changed; look up others with `getOrElse { RewardApp(packageName) }`. */
    val apps: Flow<Map<String, RewardApp>> = dao.apps().map { rows -> rows.associateBy { it.packageName } }

    /** Off: the app's ad activity is still classified, but never stored. */
    suspend fun setMonitor(packageName: String, monitor: Boolean) = dao.editApp(packageName) { it.copy(monitor = monitor) }

    suspend fun setNotify(packageName: String, notify: Boolean) = dao.editApp(packageName) { it.copy(notify = notify) }
}
