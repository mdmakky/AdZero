package app.adzero

import android.content.Context
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.adzero.data.FirewallRepository
import app.adzero.data.FlowLog
import app.adzero.data.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Backs the firewall screens. Firewall on/off lives in settings; the service rebuilds the tunnel when it changes.
 * Under a `profiles/{id}/…` route the rules are profile `id`'s; everywhere else they are the active profile's.
 */
@HiltViewModel
class FirewallViewModel @Inject constructor(
    private val firewall: FirewallRepository,
    private val flows: FlowLog,
    private val settings: SettingsRepository,
    @ApplicationContext private val context: Context,
    saved: SavedStateHandle,
) : ViewModel() {
    private val whileShown = SharingStarted.WhileSubscribed(5_000)
    private val profileId: Long? = saved[PROFILE_ARG]

    /** Null until the package catalogue has loaded. */
    val groups = (profileId?.let(firewall::groupsIn) ?: firewall.groups).stateIn(viewModelScope, whileShown, null)
    val orphans = (profileId?.let(firewall::orphansIn) ?: firewall.orphans).stateIn(viewModelScope, whileShown, emptyList())
    val unruled = (profileId?.let(firewall::unruledIn) ?: firewall.activeProfile.map { it.blockUnruled })
        .stateIn(viewModelScope, whileShown, 0)
    val lastActive = flows.lastActive().stateIn(viewModelScope, whileShown, emptyMap())

    fun recentFor(uid: Int) = flows.recentFor(uid)

    fun setRule(uid: Int, mask: Int) = run { firewall.setRule(uid, mask, profileId) }
    fun clearRule(uid: Int) = run { firewall.clearRule(uid, profileId) }
    fun removeOrphan(packageName: String) = run { firewall.removeUninstalled(packageName) }
    fun setFirewallEnabled(enabled: Boolean) = run { settings.setFirewallEnabled(enabled) }
    fun setUnruledDefault(mask: Int) = run { firewall.setUnruledDefault(mask, profileId) }
    fun setBlockUnknownTraffic(block: Boolean) = run { settings.setBlockUnknownTraffic(block) }

    // ponytail: keyed by package only, so an app update shows the old icon until the process restarts;
    // key by lastUpdateTime if that matters.
    private val icons = LruCache<String, ImageBitmap>(256)

    /** At most 96 px square (about 36 KB each), so the cache stays under 10 MB. */
    suspend fun icon(packageName: String): ImageBitmap? = icons[packageName] ?: withContext(Dispatchers.IO) {
        try {
            context.packageManager.getApplicationIcon(packageName).toBitmap(ICON_PX, ICON_PX).asImageBitmap()
                .also { icons.put(packageName, it) }
        } catch (_: PackageManager.NameNotFoundException) {
            null // uninstalled since the list was read
        }
    }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    companion object {
        /** The navigation argument that scopes this model to one profile. */
        const val PROFILE_ARG = "id"
        private const val ICON_PX = 96
    }
}
