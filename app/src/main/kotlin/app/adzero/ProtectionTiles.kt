package app.adzero

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.adzero.data.SettingsRepository
import app.adzero.firewall.FirewallSupport
import app.adzero.vpn.Protection
import app.adzero.vpn.ProtectionState
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What a tile shows; compared so per-lookup status updates do not redraw it. */
internal data class TileLook(val state: Int, val subtitle: String)

/** Shared tile plumbing: listens only while the panel shows the tile, as Android intends. */
abstract class AdZeroTile : TileService() {
    @Inject lateinit var protection: Protection
    @Inject lateinit var settings: SettingsRepository
    protected val scope = MainScope()
    private var listening: Job? = null

    internal abstract fun look(state: ProtectionState, firewallRunning: Boolean, firewallOn: Boolean, resolver: String): TileLook

    override fun onStartListening() {
        listening = scope.launch {
            combine(protection.status, settings.settings) { s, set ->
                look(s.state, s.firewall != null, set.firewallEnabled, set.primary.label)
            }.distinctUntilChanged().collect { l ->
                val tile = qsTile ?: return@collect
                tile.state = l.state
                tile.subtitle = l.subtitle
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tile.stateDescription = l.subtitle
                tile.updateTile()
            }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** Changing protection from the lock screen needs an unlock first. */
    protected fun unlocked(action: () -> Unit) = if (isLocked) unlockAndRun(action) else action()

    protected fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}

/** "AdZero protection" (M7): shows what the service reports, not the last tap. */
@AndroidEntryPoint
class ProtectionTileService : AdZeroTile() {
    override fun look(state: ProtectionState, firewallRunning: Boolean, firewallOn: Boolean, resolver: String) = when (state) {
        ProtectionState.ON -> TileLook(Tile.STATE_ACTIVE, getString(R.string.tile_on, resolver))
        ProtectionState.STARTING -> TileLook(Tile.STATE_ACTIVE, getString(R.string.tile_starting))
        ProtectionState.RECOVERING -> TileLook(Tile.STATE_ACTIVE, getString(R.string.tile_recovering))
        ProtectionState.BLOCKED -> TileLook(Tile.STATE_ACTIVE, getString(R.string.tile_blocked))
        ProtectionState.PAUSED -> TileLook(Tile.STATE_ACTIVE, getString(R.string.tile_paused))
        ProtectionState.STOPPING -> TileLook(Tile.STATE_INACTIVE, getString(R.string.tile_stopping))
        ProtectionState.OFF -> TileLook(Tile.STATE_INACTIVE, getString(R.string.tile_off))
        ProtectionState.OFF_REVOKED -> TileLook(Tile.STATE_INACTIVE, getString(R.string.tile_revoked))
        ProtectionState.OFF_FAILED -> TileLook(Tile.STATE_INACTIVE, getString(R.string.tile_failed))
    }

    override fun onClick() = unlocked {
        when (protection.status.value.state) {
            ProtectionState.ON, ProtectionState.STARTING, ProtectionState.RECOVERING, ProtectionState.BLOCKED, ProtectionState.PAUSED -> protection.stop()
            ProtectionState.STOPPING -> Unit
            // prepare() != null: no consent yet. Another VPN: prepare() would silently disconnect it. Both need the app.
            else -> if (VpnService.prepare(this) != null || protection.anotherVpnIsActive()) {
                openApp()
            } else {
                try {
                    protection.start()
                } catch (_: IllegalStateException) {
                    openApp() // Android refused a foreground service start from here
                }
            }
        }
    }
}

/** "AdZero firewall" (M7): the firewall mode switch. Unavailable on 32-bit phones. */
@AndroidEntryPoint
class FirewallTileService : AdZeroTile() {
    override fun look(state: ProtectionState, firewallRunning: Boolean, firewallOn: Boolean, resolver: String) = when {
        !FirewallSupport.available -> TileLook(Tile.STATE_UNAVAILABLE, getString(R.string.tile_fw_unsupported))
        !firewallOn -> TileLook(Tile.STATE_INACTIVE, getString(R.string.tile_off))
        firewallRunning -> TileLook(Tile.STATE_ACTIVE, getString(R.string.tile_fw_running))
        state == ProtectionState.ON || state == ProtectionState.STARTING || state == ProtectionState.RECOVERING ->
            TileLook(Tile.STATE_ACTIVE, getString(R.string.tile_starting))
        else -> TileLook(Tile.STATE_ACTIVE, getString(R.string.tile_fw_waiting))
    }

    override fun onClick() {
        if (!FirewallSupport.available) return
        unlocked {
            scope.launch {
                // The service rebuilds the tunnel on its own when this setting changes.
                settings.setFirewallEnabled(!settings.settings.first().firewallEnabled)
                protection.refreshTiles()
            }
        }
    }
}
