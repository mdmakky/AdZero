package app.adzero

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.UiModeManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.adzero.data.Settings
import app.adzero.data.ThemeMode
import app.adzero.design.AdZeroTheme
import app.adzero.feature.activity.ActivityScreen
import app.adzero.feature.filters.FiltersScreen
import app.adzero.feature.firewall.AppDetailScreen
import app.adzero.feature.firewall.FirewallDefaultsScreen
import app.adzero.feature.firewall.FirewallScreen
import app.adzero.feature.home.HomeScreen
import app.adzero.feature.onboarding.OnboardingScreen
import app.adzero.feature.settings.SettingsScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            settings?.let { App(it) }
        }
    }

    @Composable
    private fun App(settings: Settings) {
        val dark = when (settings.themeMode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        LaunchedEffect(dark) {
            val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
            enableEdgeToEdge(bars, bars)
        }
        LaunchedEffect(settings.themeMode) { applyToLaunchWindow(settings.themeMode) }

        AdZeroTheme(dark) {
            Surface {
                if (settings.onboardingComplete) {
                    Destinations(settings)
                } else {
                    OnboardingScreen(onDone = viewModel::completeOnboarding)
                }
            }
        }
    }

    @Composable
    private fun Destinations(settings: Settings) {
        val nav = rememberNavController()
        val back: () -> Unit = { nav.popBackStack(HOME, inclusive = false) }
        fun open(route: String) = nav.navigate(route) { launchSingleTop = true }

        NavHost(nav, startDestination = HOME) {
            composable(HOME) { Home(settings, onOpen = ::open) }
            composable(ACTIVITY) { Activity(settings, back) }
            composable(FILTERS) { Filters(back) }
            composable(FIREWALL) { Firewall(settings, onOpen = ::open, onBack = back) }
            // Firewall sub-screens go back to the app list, not home.
            composable(FIREWALL_APP, listOf(navArgument("uid") { type = NavType.IntType })) {
                AppDetail(it.arguments!!.getInt("uid"), settings, onBack = { nav.popBackStack() })
            }
            composable(FIREWALL_DEFAULTS) { FirewallDefaults(settings, onOpen = ::open, onBack = { nav.popBackStack() }) }
            composable(SETTINGS) {
                SettingsScreen(
                    settings = settings,
                    onDnsProviderChange = viewModel::setDnsProvider,
                    onLogActivityChange = viewModel::setLogActivity,
                    onThemeModeChange = viewModel::setThemeMode,
                    versionName = BuildConfig.VERSION_NAME,
                    // Also opened from the firewall settings; from home this is the same as `back`.
                    onBack = { nav.popBackStack() },
                )
            }
        }
    }

    @Composable
    private fun Home(settings: Settings, onOpen: (String) -> Unit) {
        val status by viewModel.protectionStatus.collectAsStateWithLifecycle()
        var consentDenied by rememberSaveable { mutableStateOf(false) }
        val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            consentDenied = it.resultCode != RESULT_OK
            if (!consentDenied) viewModel.startProtection()
        }

        fun turnOn() {
            val request = VpnService.prepare(this)
            if (request != null) {
                consent.launch(request)
            } else {
                consentDenied = false
                viewModel.startProtection()
            }
        }
        // Protection runs either way; without this permission its notification is hidden.
        val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { turnOn() }

        HomeScreen(
            status = status,
            consentDenied = consentDenied,
            dnsProvider = settings.dnsProvider.label,
            onTurnOn = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    checkSelfPermission(POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifications.launch(POST_NOTIFICATIONS)
                } else {
                    turnOn()
                }
            },
            onTurnOff = viewModel::stopProtection,
            onOpenActivity = { onOpen(ACTIVITY) },
            onOpenFilters = { onOpen(FILTERS) },
            onOpenFirewall = { onOpen(FIREWALL) },
            onOpenSettings = { onOpen(SETTINGS) },
        )
    }

    @Composable
    private fun Activity(settings: Settings, onBack: () -> Unit) {
        val model: FiltersViewModel = hiltViewModel()
        val events by model.events.collectAsStateWithLifecycle()
        val blockedOnly by model.blockedOnly.collectAsStateWithLifecycle()
        ActivityScreen(
            events = events,
            loggingEnabled = settings.logActivity,
            blockedOnly = blockedOnly,
            onBlockedOnlyChange = { model.blockedOnly.value = it },
            onSetRule = model::setRule,
            onClear = model::clearLog,
            onBack = onBack,
        )
    }

    @Composable
    private fun Filters(onBack: () -> Unit) {
        val model: FiltersViewModel = hiltViewModel()
        val blocklists by model.blocklists.collectAsStateWithLifecycle()
        val rules by model.rules.collectAsStateWithLifecycle()
        val working by model.working.collectAsStateWithLifecycle()
        val error by model.error.collectAsStateWithLifecycle()
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            it?.let(model::addFile)
        }
        FiltersScreen(
            blocklists = blocklists,
            rules = rules,
            working = working,
            error = error,
            onToggleList = model::setListEnabled,
            onUpdateList = model::updateList,
            onRemoveList = model::removeList,
            onAddUrl = model::addUrl,
            onAddFile = { picker.launch(arrayOf("*/*")) },
            onSetRule = model::setRule,
            onDeleteRule = model::deleteRule,
            onBack = onBack,
        )
    }

    @Composable
    private fun Firewall(settings: Settings, onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: FirewallViewModel = hiltViewModel()
        val groups by model.groups.collectAsStateWithLifecycle()
        val orphans by model.orphans.collectAsStateWithLifecycle()
        val unruled by model.unruled.collectAsStateWithLifecycle()
        val lastActive by model.lastActive.collectAsStateWithLifecycle()
        val status by viewModel.protectionStatus.collectAsStateWithLifecycle()
        FirewallScreen(
            groups = groups,
            orphans = orphans,
            unruled = unruled,
            lastActive = lastActive,
            firewallEnabled = settings.firewallEnabled,
            status = status,
            icon = model::icon,
            onOpenApp = { onOpen("$FIREWALL/app/$it") },
            onSetRule = model::setRule,
            onRemoveOrphan = model::removeOrphan,
            onFirewallEnabledChange = model::setFirewallEnabled,
            onOpenDefaults = { onOpen(FIREWALL_DEFAULTS) },
            onBack = onBack,
        )
    }

    @Composable
    private fun AppDetail(uid: Int, settings: Settings, onBack: () -> Unit) {
        val model: FirewallViewModel = hiltViewModel()
        val groups by model.groups.collectAsStateWithLifecycle()
        val unruled by model.unruled.collectAsStateWithLifecycle()
        val flows by remember(uid) { model.recentFor(uid) }.collectAsStateWithLifecycle(emptyList())
        AppDetailScreen(
            group = groups?.find { it.uid == uid },
            loading = groups == null,
            unruled = unruled,
            flows = flows,
            loggingEnabled = settings.logActivity,
            icon = model::icon,
            onSetRule = { model.setRule(uid, it) },
            onUseDefault = { model.clearRule(uid) },
            onBack = onBack,
        )
    }

    @Composable
    private fun FirewallDefaults(settings: Settings, onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: FirewallViewModel = hiltViewModel()
        val unruled by model.unruled.collectAsStateWithLifecycle()
        val status by viewModel.protectionStatus.collectAsStateWithLifecycle()
        FirewallDefaultsScreen(
            settings = settings,
            unruled = unruled,
            status = status,
            onFirewallEnabledChange = model::setFirewallEnabled,
            onUnruledChange = model::setUnruledDefault,
            onBlockUnknownChange = model::setBlockUnknownTraffic,
            onOpenSettings = { onOpen(SETTINGS) },
            onOpenVpnSettings = { startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS)) },
            onBack = onBack,
        )
    }

    /** Makes the system splash match the chosen theme on the next cold start (Android 12+). */
    private fun applyToLaunchWindow(mode: ThemeMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (mode) {
                ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }

    private companion object {
        const val HOME = "home"
        const val ACTIVITY = "activity"
        const val FILTERS = "filters"
        const val SETTINGS = "settings"
        const val FIREWALL = "firewall"
        const val FIREWALL_APP = "firewall/app/{uid}"
        const val FIREWALL_DEFAULTS = "firewall/defaults"
    }
}
