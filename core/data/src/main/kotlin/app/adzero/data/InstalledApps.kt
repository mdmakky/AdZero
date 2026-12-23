package app.adzero.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** One installed package as PackageManager reports it. [category] is the app's ApplicationInfo.category, -1 when unset. */
data class InstalledPackage(val packageName: String, val uid: Int, val label: String, val system: Boolean, val category: Int = -1)

/**
 * Installed packages, from PackageManager.
 *
 * Sees only what package visibility allows: the app must hold `QUERY_ALL_PACKAGES` (added to the `:vpn`
 * manifest by the integration lane) to list packages without a launcher activity; without it those UIDs
 * show as unknown apps. Nothing here listens for installs: the service's package receiver calls [refresh].
 */
@Singleton
class InstalledApps internal constructor(
    private val load: () -> List<InstalledPackage>,
    private val scope: CoroutineScope,
) {
    @Inject constructor(@ApplicationContext context: Context) : this(
        { query(context.packageManager, own = context.packageName) },
        // One thread, so overlapping refreshes finish in order and the newest list wins.
        CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1)),
    )

    private val current = MutableStateFlow(emptyList<InstalledPackage>())

    /** Empty until the first load finishes; a loaded device always has packages. Refreshed by [refresh]. */
    val packages: StateFlow<List<InstalledPackage>> = current

    init {
        refresh()
    }

    /** Reloads the list in the background. Safe to call from the main thread. */
    fun refresh() {
        scope.launch { current.value = load() }
    }

    private companion object {
        fun query(pm: PackageManager, own: String): List<InstalledPackage> {
            val apps = if (Build.VERSION.SDK_INT >= 33) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
            // AdZero itself is left out: its own connections are protected and never pass the firewall.
            return apps.filter { it.packageName != own }.map {
                InstalledPackage(it.packageName, it.uid, it.loadLabel(pm).toString(), it.flags and ApplicationInfo.FLAG_SYSTEM != 0, it.category)
            }
        }
    }
}
