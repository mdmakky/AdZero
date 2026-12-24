package app.adzero.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun defaultsThenStoresChanges() = runTest {
        val repo = SettingsRepository(store())
        assertEquals(Settings(), repo.settings.first())

        repo.completeOnboarding()
        repo.setThemeMode(ThemeMode.DARK)

        assertEquals(Settings(onboardingComplete = true, themeMode = ThemeMode.DARK), repo.settings.first())
    }

    @Test fun unknownStoredThemeFallsBackToSystem() = runTest {
        val store = store()
        store.edit { it[SettingsRepository.THEME_MODE] = "SEPIA" }
        assertEquals(ThemeMode.SYSTEM, SettingsRepository(store).settings.first().themeMode)
    }

    @Test fun firewallDefaultsThenRoundTrip() = runTest {
        val repo = SettingsRepository(store())
        repo.settings.first().let {
            assertEquals(false, it.firewallEnabled)
            assertEquals(false, it.blockUnknownTraffic)
            assertEquals(1L, it.activeProfileId)
        }

        repo.setFirewallEnabled(true)
        repo.setBlockUnknownTraffic(true)
        repo.setActiveProfileId(3)

        assertEquals(
            Settings(firewallEnabled = true, blockUnknownTraffic = true, activeProfileId = 3),
            repo.settings.first(),
        )
    }

    @Test fun killSwitchIsOffByDefaultThenRoundTrips() = runTest {
        val repo = SettingsRepository(store())
        assertEquals(false, repo.settings.first().killSwitchEnabled)
        repo.setKillSwitchEnabled(true)
        assertEquals(Settings(killSwitchEnabled = true), repo.settings.first())
    }

    @Test fun liveSpeedIsOffByDefaultThenRoundTrips() = runTest {
        val repo = SettingsRepository(store())
        assertEquals(false, repo.settings.first().liveSpeed)
        repo.setLiveSpeed(true)
        assertEquals(Settings(liveSpeed = true), repo.settings.first())
    }

    @Test fun bankingIsOffByDefaultThenRoundTrips() = runTest {
        val repo = SettingsRepository(store())
        repo.settings.first().let {
            assertEquals(false, it.bankingEnabled)
            assertEquals(emptySet<String>(), it.bankingPackages)
            assertEquals(8, it.bankingGraceSeconds)
        }

        repo.setBankingApp("bank.a", true)
        assertEquals("picking an app turns nothing on", false, repo.settings.first().bankingEnabled)
        repo.setBankingEnabled(true)
        repo.setBankingApp("bank.b", true)
        repo.setBankingApp("bank.a", false)
        repo.setBankingGraceSeconds(15)

        assertEquals(Settings(bankingEnabled = true, bankingPackages = setOf("bank.b"), bankingGraceSeconds = 15), repo.settings.first())
    }

    private fun store() = PreferenceDataStoreFactory.create { tmp.root.resolve("s.preferences_pb") }
}
