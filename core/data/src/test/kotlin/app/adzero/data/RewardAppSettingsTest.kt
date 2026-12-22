package app.adzero.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RewardAppSettingsTest {
    @Test fun noRowMeansDefaultsAndEachSetterKeepsTheOtherField() = runTest {
        val settings = RewardAppSettings(FakeRewardDao())
        assertEquals(emptyMap<String, RewardApp>(), settings.apps.first())

        settings.setNotify("a", true)
        settings.setMonitor("a", false)
        settings.setMonitor("b", false)
        assertEquals(
            mapOf("a" to RewardApp("a", monitor = false, notify = true), "b" to RewardApp("b", monitor = false, notify = false)),
            settings.apps.first(),
        )
    }
}
