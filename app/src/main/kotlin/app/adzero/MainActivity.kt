package app.adzero

import android.app.UiModeManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.adzero.data.Settings
import app.adzero.data.ThemeMode
import app.adzero.design.AdZeroTheme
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
        NavHost(nav, startDestination = HOME) {
            composable(HOME) {
                HomeScreen(onOpenSettings = { nav.navigate(SETTINGS) { launchSingleTop = true } })
            }
            composable(SETTINGS) {
                SettingsScreen(
                    themeMode = settings.themeMode,
                    onThemeModeChange = viewModel::setThemeMode,
                    versionName = BuildConfig.VERSION_NAME,
                    onBack = { nav.popBackStack(HOME, inclusive = false) },
                )
            }
        }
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
        const val SETTINGS = "settings"
    }
}
