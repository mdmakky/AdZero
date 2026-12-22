package app.adzero

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.adzero.data.ProfileRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** "AdZero profile" (decision D6): a tap switches to the next profile; a long press opens the list (MainActivity). */
@AndroidEntryPoint
class ProfileTileService : TileService() {
    @Inject lateinit var profiles: ProfileRepository
    private val scope = MainScope()
    private var listening: Job? = null

    override fun onStartListening() {
        listening = scope.launch {
            profiles.profiles().collect { all ->
                val tile = qsTile ?: return@collect
                tile.subtitle = all.find { it.active }?.name
                // Active while there is another profile to switch to.
                tile.state = if (all.size > 1) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.updateTile()
            }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
    }

    override fun onClick() {
        scope.launch {
            val all = profiles.profiles().first()
            if (all.size < 2) return@launch
            val next = all[(all.indexOfFirst { it.active } + 1) % all.size]
            profiles.setActive(next.id)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
