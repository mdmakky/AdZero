package app.adzero

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.UiModeManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import androidx.annotation.RequiresApi
import android.os.Bundle
import android.service.quicksettings.TileService
import androidx.activity.ComponentActivity
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.ui.Modifier
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import app.adzero.data.InstalledPackage
import app.adzero.feature.network.AppUsageScreen
import app.adzero.feature.settings.BankingScreen
import app.adzero.feature.settings.KillSwitchScreen
import app.adzero.firewall.FirewallSupport
import app.adzero.feature.settings.EncryptedDnsScreen
import app.adzero.feature.firewall.AutomationScreen
import app.adzero.feature.filters.ThreatScreen
import app.adzero.feature.network.ProtectionHealthScreen
import app.adzero.vpn.HealthAction
import app.adzero.feature.network.ConnectionsMode
import app.adzero.feature.network.ConnectionsScreen
import app.adzero.feature.network.DataUsageScreen
import app.adzero.feature.network.NetRange
import app.adzero.feature.network.NetworkDiagnosticsScreen
import app.adzero.feature.network.NetworkScreen
import app.adzero.feature.network.ReportsScreen
import app.adzero.vpn.NetAction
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.adzero.data.Settings
import app.adzero.data.ThemeMode
import app.adzero.design.AdZeroTheme
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NavBackStackEntry
import app.adzero.design.Motion
import app.adzero.feature.activity.ActivityScreen
import app.adzero.feature.filters.CatalogScreen
import app.adzero.feature.filters.FiltersScreen
import app.adzero.feature.filters.ListPreset
import app.adzero.feature.firewall.AppDetailScreen
import app.adzero.feature.firewall.FirewallDefaultsScreen
import app.adzero.feature.firewall.FirewallScreen
import app.adzero.feature.firewall.ProfileChip
import app.adzero.feature.firewall.ProfileEditorScreen
import app.adzero.feature.firewall.ProfilesScreen
import app.adzero.feature.firewall.SchedulesScreen
import app.adzero.feature.privacy.AppPrivacyScreen
import app.adzero.feature.privacy.ChecksScreen
import app.adzero.feature.privacy.DomainScreen
import app.adzero.feature.privacy.FirewallNow
import app.adzero.feature.privacy.PrivacyScreen
import app.adzero.data.FilterRepository
import app.adzero.engine.Category
import app.adzero.engine.CheckId
import app.adzero.engine.CheckResult
import app.adzero.engine.ScoreResult
import app.adzero.vpn.Fix
import app.adzero.vpn.ProtectionState
import android.net.Uri
import app.adzero.feature.home.HomeScreen
import app.adzero.feature.reward.RewardAppScreen
import app.adzero.feature.reward.RewardHowScreen
import app.adzero.feature.reward.RewardLabScreen
import app.adzero.feature.reward.RewardScreen
import app.adzero.feature.reward.RewardSessionScreen
import app.adzero.vpn.AdNotices
import app.adzero.feature.onboarding.OnboardingScreen
import app.adzero.feature.settings.DnsSection
import app.adzero.feature.settings.SettingsScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    /** A screen the "Ads blocked" notification asked for; only reward sessions are accepted from an intent. */
    private val pendingRoute = mutableStateOf<String?>(null)

    private fun routeOf(intent: Intent?) = intent?.getStringExtra(AdNotices.EXTRA_ROUTE)?.takeIf { SESSION_ROUTE.matches(it) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingRoute.value = routeOf(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) pendingRoute.value = routeOf(intent)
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
        val entry by nav.currentBackStackEntryAsState()
        val tab = tabOf(entry?.destination?.route)
        // "Back" from a tab's first screen returns to that tab's root; from a tab root, to Home.
        val back: () -> Unit = {
            val root = tabOf(nav.currentDestination?.route).root
            if (nav.currentDestination?.route == root || !nav.popBackStack(root, inclusive = false)) nav.popBackStack(HOME, inclusive = false)
        }
        fun open(route: String) = nav.navigate(route) { launchSingleTop = true }

        // ponytail: one back stack; a tab tap starts that tab fresh. Per-tab saved stacks if people miss their place.
        fun select(t: Tab) {
            nav.popBackStack(HOME, inclusive = false)
            if (t != Tab.Home) open(t.root)
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0),
            bottomBar = { AdZeroNavBar(tab, ::select) },
        ) { pad ->
        // Push/pop: 280 ms shared-axis slide. Tab to tab: a plain fade. The system animation scale (0 = reduced motion) applies.
        fun AnimatedContentTransitionScope<NavBackStackEntry>.tabSwitch() =
            Tab.entries.any { it.root == initialState.destination.route } && Tab.entries.any { it.root == targetState.destination.route }
        val slide = tween<IntOffset>(Motion.MEDIUM, easing = Motion.Emphasized)
        NavHost(
            nav, startDestination = HOME, modifier = Modifier.padding(pad).consumeWindowInsets(pad),
            enterTransition = { if (tabSwitch()) fadeIn(tween(Motion.MEDIUM)) else slideInHorizontally(slide) { it / 10 } + fadeIn(tween(Motion.MEDIUM)) },
            exitTransition = { if (tabSwitch()) fadeOut(tween(Motion.FAST)) else slideOutHorizontally(slide) { -it / 10 } + fadeOut(tween(Motion.FAST)) },
            popEnterTransition = { if (tabSwitch()) fadeIn(tween(Motion.MEDIUM)) else slideInHorizontally(slide) { -it / 10 } + fadeIn(tween(Motion.MEDIUM)) },
            popExitTransition = { if (tabSwitch()) fadeOut(tween(Motion.FAST)) else slideOutHorizontally(slide) { it / 10 } + fadeOut(tween(Motion.FAST)) },
        ) {
            composable(HOME) { Home(settings, onOpen = ::open, onOpenActivity = { select(Tab.Activity) }) }
            composable(PROTECTION) {
                BlockingHub(onOpen = ::open) { DnsSection(settings, viewModel::setDnsProvider) { open(ENCRYPTED_DNS) } }
            }
            composable(INSIGHTS) {
                // One tab, switched between the privacy report and the log.
                var segment by rememberSaveable { mutableIntStateOf(0) }
                val top: @Composable () -> Unit = { ActivityHeader(segment) { segment = it } }
                if (segment == 0) Privacy(settings, onOpen = ::open, onBack = back, top = top) else Activity(settings, back, top)
            }
            composable(ADVANCED) {
                val profiles: ProfilesViewModel = hiltViewModel()
                val all by profiles.all.collectAsStateWithLifecycle()
                val status by viewModel.protectionStatus.collectAsStateWithLifecycle()
                val speed by viewModel.speed.collectAsStateWithLifecycle()
                AdvancedHub(
                    firewallOn = settings.firewallEnabled,
                    activeProfile = all?.firstOrNull { it.active }?.name,
                    bankingOn = settings.bankingEnabled,
                    pausedFor = status.pausedFor,
                    killSwitchOn = settings.killSwitchEnabled,
                    blocked = status.state == ProtectionState.BLOCKED,
                    speedOn = settings.liveSpeed,
                    speed = speed?.text(this@MainActivity),
                    onSpeedChange = viewModel::setLiveSpeed,
                    onOpen = ::open,
                )
            }
            composable(ACTIVITY) { Activity(settings, back) }
            composable(FILTERS) { Filters(settings, onOpen = ::open, onBack = back) }
            composable(FIREWALL) { Firewall(settings, onOpen = ::open, onBack = { nav.popBackStack() }) }
            // Sub-screens go back one step, not home.
            val pop: () -> Unit = { nav.popBackStack() }
            composable(THREATS) { Threats(settings, onBack = pop) }
            composable(FILTERS_CATALOG) {
                val model: FiltersViewModel = hiltViewModel()
                val blocklists by model.blocklists.collectAsStateWithLifecycle()
                val working by model.working.collectAsStateWithLifecycle()
                val error by model.error.collectAsStateWithLifecycle()
                val progress by model.progress.collectAsStateWithLifecycle()
                CatalogScreen(blocklists, PRESETS, working, error, onAdd = { model.addPreset(it.url) }, onBack = pop, progress = progress)
            }
            composable(HEALTH) { HealthOverview(onOpen = ::open, back = back, onBack = pop) }
            val uid = navArgument("uid") { type = NavType.IntType }
            val id = navArgument(FirewallViewModel.PROFILE_ARG) { type = NavType.LongType }
            composable(FIREWALL_APP, listOf(uid)) { AppDetail(it.arguments!!.getInt("uid"), settings, onBack = pop) }
            composable(PRIVACY) { Privacy(settings, onOpen = ::open, onBack = back) }
            composable(PRIVACY_DOMAIN, listOf(navArgument("name") { type = NavType.StringType })) {
                Domain(it.arguments!!.getString("name")!!, settings, onOpen = ::open, onBack = pop)
            }
            composable(PRIVACY_APP, listOf(uid)) { AppPrivacy(it.arguments!!.getInt("uid"), settings, onOpen = ::open, onBack = pop) }
            composable(PRIVACY_CHECKS) { Checks(onOpen = ::open, onBack = pop) }
            composable(REWARD) { Reward(settings, onOpen = ::open, onBack = pop) }
            composable(REWARD_HOW) { RewardHowScreen(onBack = pop) }
            composable(REWARD_LAB) { RewardLab(settings, onBack = pop) }
            composable(REWARD_APP, listOf(uid)) { RewardApp(it.arguments!!.getInt("uid"), settings, onOpen = ::open, onBack = pop) }
            composable(REWARD_SESSION, listOf(navArgument("id") { type = NavType.LongType })) {
                RewardSession(it.arguments!!.getLong("id"), onBack = pop)
            }
            composable(ENCRYPTED_DNS) { EncryptedDns(settings, onBack = pop) }
            composable(NETWORK) { Network(onOpen = ::open, onBack = pop) }
            composable(NETWORK_USAGE) { DataUsage(onOpen = ::open, onBack = pop) }
            composable(NETWORK_USAGE_APP, listOf(uid)) { AppUsage(it.arguments!!.getInt("uid"), onBack = pop) }
            composable(NETWORK_CONNECTIONS) { Connections(onOpen = ::open, onBack = pop) }
            composable(NETWORK_DIAGNOSTICS) { NetDiagnostics(onOpen = ::open, back = back, onBack = pop) }
            composable(NETWORK_REPORTS) { Reports(onOpen = ::open, onBack = pop) }
            composable(PROFILES) { Profiles(onOpen = ::open, onBack = pop) }
            composable(SCHEDULES) { Schedules(onBack = pop) }
            composable(BANKING) { Banking(settings, onBack = pop) }
            composable(KILL_SWITCH) { KillSwitch(settings, onBack = pop) }
            composable(AUTOMATION) { Automation(onBack = pop) }
            composable(PROFILE, listOf(id)) { ProfileEditor(it.arguments!!.getLong(FirewallViewModel.PROFILE_ARG), onOpen = ::open, onBack = pop) }
            composable(PROFILE_APPS, listOf(id)) {
                Firewall(settings, onOpen = ::open, onBack = pop, editing = it.arguments!!.getLong(FirewallViewModel.PROFILE_ARG))
            }
            composable(PROFILE_APP, listOf(id, uid)) { AppDetail(it.arguments!!.getInt("uid"), settings, onBack = pop) }
            composable(FIREWALL_DEFAULTS) { FirewallDefaults(settings, onOpen = ::open, onBack = { nav.popBackStack() }) }
            // Also opened from the firewall settings; from home `popBackStack` is the same as `back`.
            composable(SETTINGS) { Settings(settings, viewModel, onOpen = ::open, onBack = { nav.popBackStack() }) }
        }
        }
        // The profile tile's long press (QS_TILE_PREFERENCES) opens the profile list, after the graph is set.
        val fromTile = intent?.action == TileService.ACTION_QS_TILE_PREFERENCES
        val tile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, android.content.ComponentName::class.java)
        } else {
            @Suppress("DEPRECATION") intent?.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME)
        }
        LaunchedEffect(fromTile) {
            if (fromTile) when (tile?.className) {
                ProtectionTileService::class.java.name -> Unit // Home is already showing
                FirewallTileService::class.java.name -> {
                    select(Tab.Advanced)
                    open(FIREWALL)
                }
                else -> {
                    select(Tab.Advanced)
                    open(PROFILES)
                }
            }
        }
        val route = pendingRoute.value
        LaunchedEffect(route) { route?.let { open(it); pendingRoute.value = null } }
    }

    @Composable
    private fun Home(settings: Settings, onOpen: (String) -> Unit, onOpenActivity: () -> Unit) {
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

        val profiles: ProfilesViewModel = hiltViewModel()
        val all by profiles.all.collectAsStateWithLifecycle()
        HomeScreen(
            status = status,
            consentDenied = consentDenied,
            dnsProvider = settings.primary.label,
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
            onOpenSettings = { onOpen(SETTINGS) },
            // A new user has one profile and no firewall: the chip would only raise questions.
            profileChip = if (all.orEmpty().size > 1 || settings.firewallEnabled) {
                { snackbar -> ProfileChip(all.orEmpty(), profiles::setActive, onManage = { onOpen(PROFILES) }, snackbar = snackbar) }
            } else {
                null
            },
            onOpenActivity = onOpenActivity,
            lockdownSeen = settings.lockdownSeen,
            onRetry = viewModel::retryProtection,
            onOpenVpnSettings = { startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS)) },
        )
    }

    /** UID to its first app label; shared UIDs show one name, as on the privacy screens. */
    @Composable
    private fun names(model: NetworkViewModel): Map<Int, InstalledPackage> {
        val packages by model.packages.collectAsStateWithLifecycle()
        return remember(packages) { packages.groupBy { it.uid }.mapValues { (_, v) -> v.minBy { it.label.lowercase() } } }
    }

    /** Opens Usage access; the screen reloads when the user comes back. Never grants anything itself. */
    @Composable
    private fun usageAccess(model: NetworkViewModel): () -> Unit {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { model.refresh() }
        return { launcher.launch(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
    }

    @Composable
    private fun Network(onOpen: (String) -> Unit, onBack: () -> Unit, top: (@Composable () -> Unit)? = null, bottom: (@Composable () -> Unit)? = null) {
        val model: NetworkViewModel = hiltViewModel()
        val apps = names(model)
        val usage by model.todayUsage.collectAsStateWithLifecycle()
        val mode by model.mode.collectAsStateWithLifecycle()
        val live by model.connections.collectAsStateWithLifecycle()
        val today by model.connectionsToday.collectAsStateWithLifecycle()
        val lookups by model.blockedLookupsToday.collectAsStateWithLifecycle()
        val checks by model.checks.collectAsStateWithLifecycle()
        val running by model.running.collectAsStateWithLifecycle()
        val recent by model.recent.collectAsStateWithLifecycle()
        val speed by viewModel.speed.collectAsStateWithLifecycle()
        NetworkScreen(
            speed = speed?.text(this),
            usage = usage,
            mode = mode,
            active = live.count { it.open }.takeIf { mode == ConnectionsMode.LIVE },
            connectionsToday = today,
            blockedLookupsToday = lookups,
            health = checks,
            healthRunning = running,
            recent = recent,
            appName = { apps[it]?.label },
            onGrant = usageAccess(model),
            onOpenUsage = { onOpen(NETWORK_USAGE) },
            onOpenApp = { onOpen("$NETWORK_USAGE/$it") },
            onOpenConnections = { onOpen(NETWORK_CONNECTIONS) },
            onOpenDiagnostics = { onOpen(NETWORK_DIAGNOSTICS) },
            onRunDiagnostics = { model.runChecks() },
            onOpenReports = { onOpen(NETWORK_REPORTS) },
            onBack = onBack,
            top = top,
            bottom = bottom,
        )
    }

    @Composable
    private fun DataUsage(onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: NetworkViewModel = hiltViewModel()
        val apps = names(model)
        val state by model.rangeUsage.collectAsStateWithLifecycle()
        val range by model.range.collectAsStateWithLifecycle()
        DataUsageScreen(state, range, { apps[it]?.label }, { model.range.value = it }, usageAccess(model), { onOpen("$NETWORK_USAGE/$it") }, onBack)
    }

    @Composable
    private fun AppUsage(uid: Int, onBack: () -> Unit) {
        val model: NetworkViewModel = hiltViewModel()
        val apps = names(model)
        LaunchedEffect(Unit) { if (model.range.value == NetRange.TODAY) model.range.value = NetRange.WEEK }
        val state by model.rangeUsage.collectAsStateWithLifecycle()
        val range by model.range.collectAsStateWithLifecycle()
        AppUsageScreen(uid, state, range, { apps[it]?.label }, { model.range.value = it }, usageAccess(model), onBack)
    }

    @Composable
    private fun Connections(onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: NetworkViewModel = hiltViewModel()
        val icons: FirewallViewModel = hiltViewModel()
        val apps = names(model)
        val mode by model.mode.collectAsStateWithLifecycle()
        val live by model.connections.collectAsStateWithLifecycle()
        ConnectionsScreen(
            connections = live,
            mode = mode,
            appName = { apps[it]?.label },
            packageOf = { apps[it]?.packageName },
            icon = icons::icon,
            onOpenFirewall = { onOpen(FIREWALL) },
            onBack = onBack,
        )
    }

    @Composable
    private fun NetDiagnostics(onOpen: (String) -> Unit, back: () -> Unit, onBack: () -> Unit) {
        val model: NetworkViewModel = hiltViewModel()
        val checks by model.checks.collectAsStateWithLifecycle()
        val running by model.running.collectAsStateWithLifecycle()
        NetworkDiagnosticsScreen(
            checks = checks,
            running = running,
            onRun = { model.runChecks() },
            onRerunFailed = { model.runChecks(onlyProblems = true) },
            onAction = {
                when (it) {
                    NetAction.TURN_ON -> back()
                    NetAction.VPN_SETTINGS -> startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS))
                    NetAction.PRIVATE_DNS_SETTINGS, NetAction.NETWORK_SETTINGS -> startActivity(Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS))
                    NetAction.DNS_PROVIDER -> onOpen(SETTINGS)
                }
            },
            onBack = onBack,
        )
    }

    @Composable
    private fun Reports(onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: NetworkViewModel = hiltViewModel()
        val apps = names(model)
        val report by model.report.collectAsStateWithLifecycle()
        val range by model.range.collectAsStateWithLifecycle()
        ReportsScreen(
            report = report,
            range = range,
            appName = { apps[it]?.label },
            onRangeChange = { model.range.value = it },
            onOpenUsage = { onOpen(NETWORK_USAGE) },
            onOpenDomain = { onOpen("$PRIVACY/domain/${Uri.encode(it)}") },
            onBack = onBack,
        )
    }

    @Composable
    private fun Activity(settings: Settings, onBack: () -> Unit, top: (@Composable () -> Unit)? = null) {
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
            top = top,
        )
    }

    @Composable
    private fun Filters(settings: Settings, onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: FiltersViewModel = hiltViewModel()
        val blocklists by model.blocklists.collectAsStateWithLifecycle()
        val rules by model.rules.collectAsStateWithLifecycle()
        val working by model.working.collectAsStateWithLifecycle()
        val error by model.error.collectAsStateWithLifecycle()
        val ruleNotes by model.ruleNotes.collectAsStateWithLifecycle()
        val overlap by model.overlap.collectAsStateWithLifecycle()
        val progress by model.progress.collectAsStateWithLifecycle()
        var category by rememberSaveable { mutableStateOf(Category.GENERAL) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            it?.let { uri -> model.addFile(uri, category) }
        }
        FiltersScreen(
            blocklists = blocklists,
            rules = rules,
            working = working,
            error = error,
            onToggleList = model::setListEnabled,
            onUpdateList = model::updateList,
            onUpdateAll = model::updateAll,
            progress = progress,
            onRemoveList = model::removeList,
            onAddUrlAs = model::addUrl,
            onAddFileAs = {
                category = it
                picker.launch(arrayOf("*/*"))
            },
            onSetRule = model::setRule,
            onDeleteRule = model::deleteRule,
            onBack = onBack,
            onBrowse = { onOpen(FILTERS_CATALOG) },
            settings = settings,
            onAutoUpdate = model::setAutoUpdate,
            onUpdateInterval = model::setUpdateInterval,
            onUnmeteredOnly = model::setUnmeteredOnly,
            onAcceptSmaller = model::acceptSmaller,
            ruleNotes = ruleNotes,
            overlap = overlap,
            onCheckOverlap = model::checkOverlap,
        )
    }

    /** The app list; with [editing], profile [editing]'s rules instead of the active profile's. */
    @Composable
    private fun Firewall(settings: Settings, onOpen: (String) -> Unit, onBack: () -> Unit, editing: Long? = null) {
        val model: FirewallViewModel = hiltViewModel()
        val profiles: ProfilesViewModel = hiltViewModel()
        val all by profiles.all.collectAsStateWithLifecycle()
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
            onOpenApp = { onOpen(if (editing == null) "$FIREWALL/app/$it" else "$PROFILES/$editing/apps/$it") },
            onSetRule = model::setRule,
            onRemoveOrphan = model::removeOrphan,
            onFirewallEnabledChange = model::setFirewallEnabled,
            // The profile editor holds that profile's default, so its app list goes back there.
            onOpenDefaults = { if (editing == null) onOpen(FIREWALL_DEFAULTS) else onBack() },
            onBack = onBack,
            profiles = all.orEmpty(),
            editing = editing?.let { e -> all?.find { it.id == e } },
            onSwitchProfile = profiles::setActive,
            onOpenProfiles = { onOpen(PROFILES) },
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
    private fun Privacy(
        settings: Settings,
        onOpen: (String) -> Unit,
        onBack: () -> Unit,
        top: (@Composable () -> Unit)? = null,
        bottom: (@Composable () -> Unit)? = null,
    ) {
        val model: PrivacyViewModel = hiltViewModel()
        val data by model.data.collectAsStateWithLifecycle()
        val range by model.range.collectAsStateWithLifecycle()
        val checklist by model.checklist.collectAsStateWithLifecycle()
        val packages by model.packages.collectAsStateWithLifecycle()
        val status by viewModel.protectionStatus.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { model.ensureChecks() }
        LifecycleResumeEffect(Unit) {
            model.onReturn()
            onPauseOrDispose {}
        }
        PrivacyScreen(
            data = data,
            range = range,
            activityOn = settings.logActivity,
            protectionOn = status.state == ProtectionState.ON,
            paused = status.state == ProtectionState.PAUSED,
            blocked = status.state == ProtectionState.BLOCKED,
            checklist = checklist,
            firewall = status.firewall?.let { FirewallNow(it.openFlows, it.allowed, it.refused, it.unknownUid) },
            appName = { uid -> packages.privacyApp(uid)?.label },
            onRangeChange = { model.range.value = it },
            onOpenDomain = { onOpen("$PRIVACY/domain/${Uri.encode(it)}") },
            onOpenApp = { onOpen("$PRIVACY/app/$it") },
            onOpenChecks = { onOpen(PRIVACY_CHECKS) },
            onFix = { fix(model, checklist, it, onOpen) },
            onBack = onBack,
            top = top,
            bottom = bottom,
        )
    }

    @Composable
    private fun Domain(name: String, settings: Settings, onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: PrivacyViewModel = hiltViewModel()
        val verdict by remember(name) { model.verdict(name) }.collectAsStateWithLifecycle(null)
        val days by remember(name) { model.domainDays(name) }.collectAsStateWithLifecycle(null)
        val listedIn by remember(name) { model.listedIn(name) }.collectAsStateWithLifecycle(null)
        val range by model.range.collectAsStateWithLifecycle()
        val profile by model.activeProfile.collectAsStateWithLifecycle()
        val packages by model.packages.collectAsStateWithLifecycle()
        DomainScreen(
            domain = name,
            // ponytail: the list category only shows while a list decides the name; a user rule hides it. Ask the
            // filter for the list match separately if that matters.
            category = verdict?.category,
            verdict = verdict,
            days = days,
            range = range,
            activityOn = settings.logActivity,
            activeProfile = profile,
            appName = { uid -> packages.privacyApp(uid)?.label },
            onRangeChange = { model.range.value = it },
            onOpenApp = { onOpen("$PRIVACY/app/$it") },
            onSetRule = { allow, profileOnly -> model.setDomainRule(name, allow, profileOnly) },
            listedIn = listedIn,
            onBack = onBack,
        )
    }

    @Composable
    private fun AppPrivacy(uid: Int, settings: Settings, onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: PrivacyViewModel = hiltViewModel()
        val icons: FirewallViewModel = hiltViewModel()
        val packages by model.packages.collectAsStateWithLifecycle()
        val domains by remember(uid) { model.appDomains(uid) }.collectAsStateWithLifecycle(null)
        val connections by remember(uid) { model.connections(uid) }.collectAsStateWithLifecycle(null)
        val ownDns by remember(uid) { model.ownDns(uid) }.collectAsStateWithLifecycle(null)
        val range by model.range.collectAsStateWithLifecycle()
        val app = packages.privacyApp(uid)
        AppPrivacyScreen(
            uid = uid,
            app = app,
            domains = domains,
            range = range,
            activityOn = settings.logActivity,
            connections = connections.takeIf { settings.firewallEnabled },
            ownDns = ownDns.takeIf { settings.firewallEnabled },
            icon = icons::icon,
            onRangeChange = { model.range.value = it },
            onOpenDomain = { onOpen("$PRIVACY/domain/${Uri.encode(it)}") },
            onOpenFirewallRule = app?.let { { onOpen("$FIREWALL/app/$uid") } },
            onOpenAdActivity = app?.let { { onOpen("$REWARD/app/$uid") } },
            onBack = onBack,
        )
    }

    @Composable
    private fun Reward(settings: Settings, onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: RewardViewModel = hiltViewModel()
        val icons: FirewallViewModel = hiltViewModel()
        val now by model.now.collectAsStateWithLifecycle()
        val allowances by model.allowanceRows.collectAsStateWithLifecycle()
        val sessions by model.recent.collectAsStateWithLifecycle()
        val packages by model.packages.collectAsStateWithLifecycle()
        RewardScreen(
            allowances = allowances,
            sessions = sessions,
            activityOn = settings.logActivity,
            firewallOn = settings.firewallEnabled,
            now = now,
            appName = { pkg -> packages.firstOrNull { it.packageName == pkg }?.label },
            familyName = model::familyName,
            icon = icons::icon,
            onAllow = { pkg, minutes -> model.allow(pkg, minutes) },
            onEndAllowance = { model.revoke(it) },
            onOpenApp = { onOpen("$REWARD/app/$it") },
            onOpenHow = { onOpen(REWARD_HOW) },
            onOpenLab = { onOpen(REWARD_LAB) },
            onOpenSettings = { onOpen(SETTINGS) },
            onBack = onBack,
        )
    }

    @Composable
    private fun RewardApp(uid: Int, settings: Settings, onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: RewardViewModel = hiltViewModel()
        val icons: FirewallViewModel = hiltViewModel()
        val packages by model.packages.collectAsStateWithLifecycle()
        // ponytail: apps sharing a UID open as the first package listed, as in AdActivity.
        val pkg = packages.firstOrNull { it.uid == uid }?.packageName ?: return
        val now by model.now.collectAsStateWithLifecycle()
        val allowances by model.allowanceRows.collectAsStateWithLifecycle()
        val choices by model.appChoices.collectAsStateWithLifecycle()
        val userBlocks by model.userBlocks.collectAsStateWithLifecycle()
        val sessions by remember(uid) { model.sessionsOf(uid) }.collectAsStateWithLifecycle(null)
        RewardAppScreen(
            packageName = pkg,
            settings = model.settingsOf(choices, pkg),
            allowance = allowances?.firstOrNull { it.packageName == pkg },
            sessions = sessions,
            userBlocks = userBlocks,
            firewallOn = settings.firewallEnabled,
            now = now,
            appName = { p -> packages.firstOrNull { it.packageName == p }?.label },
            familyName = model::familyName,
            icon = icons::icon,
            onAllow = { model.allow(pkg, it) },
            onEndAllowance = { model.revoke(pkg) },
            onMonitorChange = { model.setMonitor(pkg, it) },
            onNotifyChange = { model.setNotify(pkg, it) },
            onOpenSession = { onOpen("$REWARD/session/$it") },
            onBack = onBack,
        )
    }

    @Composable
    private fun RewardSession(id: Long, onBack: () -> Unit) {
        val model: RewardViewModel = hiltViewModel()
        val packages by model.packages.collectAsStateWithLifecycle()
        val session by remember(id) { model.session(id) }.collectAsStateWithLifecycle(null)
        val domains by remember(id) { model.domains(id) }.collectAsStateWithLifecycle(null)
        val filter by model.filter.collectAsStateWithLifecycle()
        RewardSessionScreen(
            session = session,
            domains = domains?.takeIf { filter != null },
            appName = { p -> packages.firstOrNull { it.packageName == p }?.label },
            familyName = model::familyName,
            blockedBy = { d -> filter?.let { model.blockedBy(it, d) } },
            onBack = onBack,
        )
    }

    @Composable
    private fun RewardLab(settings: Settings, onBack: () -> Unit) {
        val model: RewardViewModel = hiltViewModel()
        val packages by model.packages.collectAsStateWithLifecycle()
        val apps by model.labApps.collectAsStateWithLifecycle()
        val selected by model.labApp.collectAsStateWithLifecycle()
        val now by model.now.collectAsStateWithLifecycle()
        val rows by remember(settings.firewallEnabled) { model.labRows(settings.firewallEnabled) }.collectAsStateWithLifecycle(null)
        val firewallBlocks by remember(settings.firewallEnabled) { model.labFirewall(settings.firewallEnabled) }.collectAsStateWithLifecycle(0)
        RewardLabScreen(
            apps = apps,
            selected = selected,
            rows = rows,
            now = now,
            appName = { p -> packages.firstOrNull { it.packageName == p }?.label },
            familyName = model::familyName,
            onSelectApp = { model.labApp.value = it },
            firewallBlocks = firewallBlocks,
            onBack = onBack,
        )
    }

    @Composable
    private fun Checks(onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: PrivacyViewModel = hiltViewModel()
        val checklist by model.checklist.collectAsStateWithLifecycle()
        val running by model.running.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { model.ensureChecks() }
        LifecycleResumeEffect(Unit) {
            model.onReturn()
            onPauseOrDispose {}
        }
        ChecksScreen(
            checklist = checklist,
            running = running,
            onRunAgain = model::runChecks,
            onFix = { fix(model, checklist, it, onOpen) },
            onBack = onBack,
        )
    }

    /** Opens what a failed check's fix names: Android's settings, or AdZero's own screens. */
    private fun fix(model: PrivacyViewModel, checklist: ScoreResult?, id: CheckId, onOpen: (String) -> Unit) {
        val failed = checklist?.checks?.find { it.id == id } as? CheckResult.Failed ?: return
        model.recheckOnReturn()
        when (failed.fix) {
            Fix.VPN_SETTINGS -> startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS))
            // ponytail: Android has no public intent for the Private DNS page; it sits under network settings.
            Fix.PRIVATE_DNS_SETTINGS -> startActivity(Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS))
            Fix.DNS_PROVIDER -> onOpen(PROTECTION) // the DNS section is on the Blocking tab
            Fix.UPDATE_LISTS, Fix.ADD_TRACKER_LIST -> onOpen(FILTERS)
            // The check's detail names the apps; the fix is in each app's own settings.
            Fix.APP_SECURE_DNS -> onOpen(PRIVACY_CHECKS)
        }
    }

    @Composable
    private fun Profiles(onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: ProfilesViewModel = hiltViewModel()
        val all by model.all.collectAsStateWithLifecycle()
        ProfilesScreen(
            profiles = all,
            onSwitch = model::setActive,
            onOpen = { onOpen("$PROFILES/$it") },
            onCreate = model::create,
            onBack = onBack,
            onOpenSchedules = { onOpen(SCHEDULES) },
            onOpenAutomation = { onOpen(AUTOMATION) },
            templateApps = model::templateApps,
        )
    }

    @Composable
    private fun HealthOverview(onOpen: (String) -> Unit, back: () -> Unit, onBack: () -> Unit) {
        val model: HealthViewModel = hiltViewModel()
        val health by model.health.collectAsStateWithLifecycle()
        ProtectionHealthScreen(health, {
            when (it) {
                HealthAction.TURN_ON -> back()
                HealthAction.ENCRYPTED_DNS -> onOpen(ENCRYPTED_DNS)
                HealthAction.FILTERS -> onOpen(FILTERS)
                HealthAction.THREATS -> onOpen(THREATS)
                HealthAction.FIREWALL -> onOpen(FIREWALL)
                HealthAction.AUTOMATION -> onOpen(AUTOMATION)
            }
        }, onBack)
    }

    @Composable
    private fun Threats(settings: Settings, onBack: () -> Unit) {
        val model: FiltersViewModel = hiltViewModel()
        val lists by model.blocklists.collectAsStateWithLifecycle()
        val working by model.working.collectAsStateWithLifecycle()
        val progress by model.progress.collectAsStateWithLifecycle()
        ThreatScreen(
            lists, PRESETS, working, settings.autoUpdate, model::setListEnabled, model::updateList, { model.addPreset(it.url) }, onBack,
            onRemove = model::removeList,
            progress = progress,
        )
    }

    @Composable
    private fun Automation(onBack: () -> Unit) {
        val model: ProfilesViewModel = hiltViewModel()
        val all by model.all.collectAsStateWithLifecycle()
        val rules by model.automation.collectAsStateWithLifecycle()
        val signals by model.signals.collectAsStateWithLifecycle()
        AutomationScreen(rules, all.orEmpty(), signals, model::setAutomation, onBack)
    }

    @Composable
    private fun Schedules(onBack: () -> Unit) {
        val model: ProfilesViewModel = hiltViewModel()
        val all by model.all.collectAsStateWithLifecycle()
        val schedules by model.schedules.collectAsStateWithLifecycle()
        SchedulesScreen(
            schedules = schedules,
            profiles = all.orEmpty(),
            onSave = model::saveSchedule,
            onDelete = model::deleteSchedule,
            onBack = onBack,
        )
    }

    @Composable
    private fun Settings(settings: Settings, viewModel: AppViewModel, onOpen: (String) -> Unit, onBack: () -> Unit) {
        val backup: BackupViewModel = hiltViewModel()
        val prompt by backup.prompt.collectAsStateWithLifecycle()
        val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), backup::export)
        val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(backup::read) }
        SettingsScreen(
            settings = settings,
            onLogActivityChange = viewModel::setLogActivity,
            onThemeModeChange = viewModel::setThemeMode,
            versionName = BuildConfig.VERSION_NAME,
            onBack = onBack,
            backupPrompt = prompt,
            onExport = { password ->
                backup.prepareExport(password)
                val kind = if (password != null) "-encrypted" else ""
                export.launch("adzero-backup-${java.time.LocalDate.now()}$kind.json")
            },
            onUnlock = backup::unlock,
            onRestore = { restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            onConfirmRestore = backup::restore,
            onDismissBackup = backup::dismiss,
            onAddTile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ::requestTile else null,
        )
    }

    /** M8: the system "add tile" dialog (API 33). Says so when the tile is already there; the dialog covers the rest. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun requestTile(firewall: Boolean) {
        val (service, label) = if (firewall) FirewallTileService::class.java to R.string.firewall_tile
        else ProtectionTileService::class.java to R.string.protection_tile
        getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(
            android.content.ComponentName(this, service),
            getString(label),
            android.graphics.drawable.Icon.createWithResource(this, app.adzero.vpn.R.drawable.ic_protection),
            mainExecutor,
        ) { result ->
            if (result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                android.widget.Toast.makeText(this, R.string.tile_already_added, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Composable
    private fun EncryptedDns(settings: Settings, onBack: () -> Unit) {
        val model: DnsViewModel = hiltViewModel()
        val status by model.status.collectAsStateWithLifecycle()
        val check by model.check.collectAsStateWithLifecycle()
        EncryptedDnsScreen(settings.primary, settings.fallback, status, check, model::choose, model::checkAndUse, onBack)
    }

    @Composable
    private fun ProfileEditor(id: Long, onOpen: (String) -> Unit, onBack: () -> Unit) {
        val model: ProfilesViewModel = hiltViewModel()
        val all by model.all.collectAsStateWithLifecycle()
        val rules by remember(id) { model.domainRules(id) }.collectAsStateWithLifecycle(emptyList())
        val profile = all?.find { it.id == id }
        ProfileEditorScreen(
            profile = profile,
            domainRules = rules,
            onRename = { model.rename(id, it) },
            onUnruledChange = { model.setUnruledDefault(id, it) },
            onOpenAppRules = { onOpen("$PROFILES/$id/apps") },
            onSetDomainRule = { domain, allow -> model.putDomainRule(id, domain, allow) },
            onDeleteDomainRule = { model.removeDomainRule(id, it) },
            onDuplicate = { profile?.let { model.duplicate(id, getString(R.string.profile_copy_name, it.name)) } },
            onDelete = {
                model.delete(id)
                onBack()
            },
            onBack = onBack,
        )
    }

    @Composable
    private fun Banking(settings: Settings, onBack: () -> Unit) {
        val model: BankingViewModel = hiltViewModel()
        val icons: FirewallViewModel = hiltViewModel()
        val apps by model.packages.collectAsStateWithLifecycle()
        val access by model.usageAccess.collectAsStateWithLifecycle()
        val status by viewModel.protectionStatus.collectAsStateWithLifecycle()
        LifecycleResumeEffect(Unit) {
            model.onReturn()
            onPauseOrDispose {}
        }
        BankingScreen(
            settings = settings,
            apps = apps,
            usageAccess = access,
            pausedFor = status.pausedFor,
            icon = icons::icon,
            onEnabledChange = model::setEnabled,
            onSelect = model::select,
            onGraceChange = model::setGrace,
            onOpenUsageAccess = { startActivity(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
            onOpenVpnSettings = { startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS)) },
            onBack = onBack,
        )
    }

    @Composable
    private fun KillSwitch(settings: Settings, onBack: () -> Unit) {
        val status by viewModel.protectionStatus.collectAsStateWithLifecycle()
        // Also on the way back from Android's VPN settings.
        LifecycleResumeEffect(Unit) {
            viewModel.rereadVpnSettings()
            onPauseOrDispose {}
        }
        KillSwitchScreen(
            enabled = settings.killSwitchEnabled,
            on = status.state == ProtectionState.ON,
            blocked = status.state == ProtectionState.BLOCKED,
            lockdown = status.lockdown,
            bankingEnabled = settings.bankingEnabled,
            fullTunnel = FirewallSupport.available,
            onEnabledChange = viewModel::setKillSwitch,
            onOpenVpnSettings = { startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS)) },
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
            onOpenKillSwitch = { onOpen(KILL_SWITCH) },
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

    internal companion object {
        const val HOME = "home"
        const val ADVANCED = "advanced"
        const val PROTECTION = "protection"
        const val INSIGHTS = "insights"
        const val ACTIVITY = "activity"
        const val FILTERS = "filters"
        const val FILTERS_CATALOG = "filters/catalog"
        const val SETTINGS = "settings"
        const val FIREWALL = "firewall"
        const val FIREWALL_APP = "firewall/app/{uid}"
        const val FIREWALL_DEFAULTS = "firewall/defaults"
        const val PRIVACY = "privacy"
        const val PRIVACY_DOMAIN = "privacy/domain/{name}"
        const val PRIVACY_APP = "privacy/app/{uid}"
        const val PRIVACY_CHECKS = "privacy/checks"
        const val ENCRYPTED_DNS = "settings/dns"
        const val NETWORK = "network"
        const val NETWORK_USAGE = "network/usage"
        const val NETWORK_USAGE_APP = "network/usage/{uid}"
        const val NETWORK_CONNECTIONS = "network/connections"
        const val NETWORK_DIAGNOSTICS = "network/diagnostics"
        const val NETWORK_REPORTS = "network/reports"
        const val PROFILES = "profiles"
        const val SCHEDULES = "schedules"
        const val AUTOMATION = "automation"
        const val BANKING = "banking"
        const val KILL_SWITCH = "kill_switch"
        const val THREATS = "filters/threats"
        const val HEALTH = "health"
        const val PROFILE = "profiles/{id}"
        const val PROFILE_APPS = "profiles/{id}/apps"
        const val PROFILE_APP = "profiles/{id}/apps/{uid}"
        const val REWARD = "reward"
        const val REWARD_HOW = "reward/how"
        const val REWARD_LAB = "reward/lab"
        const val REWARD_APP = "reward/app/{uid}"
        const val REWARD_SESSION = "reward/session/{id}"
        private val SESSION_ROUTE = Regex("reward/session/[0-9]{1,18}")

        val PRESETS = FilterRepository.PRESETS.map { ListPreset(it.name, it.url, it.category, it.source, it.licence, it.size) }
    }
}
