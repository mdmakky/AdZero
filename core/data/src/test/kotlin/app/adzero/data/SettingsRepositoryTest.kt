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

    private fun store() = PreferenceDataStoreFactory.create { tmp.root.resolve("s.preferences_pb") }
}
