package app.adzero.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.engine.Schedules
import java.io.File
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Lane LA: CRUD, apply (the scheduler's switch) and the manual hold (D6). 2026-03-02 is a Monday. */
@RunWith(AndroidJUnit4::class)
class ScheduleRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, AdZeroDatabase::class.java).addCallback(DefaultBlocklist).build()
    private val dir = File(context.cacheDir, "schedule-test-${System.nanoTime()}")
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun at(s: String) = OffsetDateTime.parse(s).atZoneSameInstant(berlin)

    @After fun close() {
        db.close()
        dir.deleteRecursively()
    }

    private class Repos(val schedules: ScheduleRepository, val profiles: ProfileRepository, val settings: SettingsRepository)

    private fun TestScope.repos(): Repos {
        val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(dir, "s.preferences_pb") })
        val schedules = ScheduleRepository(db.schedules(), settings)
        val firewall = FirewallRepository(db.firewall(), InstalledApps({ emptyList() }, backgroundScope), settings)
        return Repos(schedules, ProfileRepository(db.profiles(), firewall, settings, schedules), settings)
    }

    private suspend fun Repos.work() = profiles.create("Work", ProfileTemplate.WORK)

    @Test fun crudAndLiveFlag() = runTest {
        val r = repos()
        assertFalse(r.schedules.anyLive.first())
        val work = r.work()
        val id = r.schedules.put(ProfileSchedule(profileId = work, days = 0b1_1111, startMinute = 540, endMinute = 1020))
        assertTrue(r.schedules.anyLive.first())
        r.schedules.put(r.schedules.schedules.first().single().copy(enabled = false))
        assertEquals(listOf(id to false), r.schedules.schedules.first().map { it.id to it.enabled })
        assertFalse(r.schedules.anyLive.first())
        r.schedules.delete(id)
        assertTrue(r.schedules.schedules.first().isEmpty())
    }

    /** M7: automation wins over the active profile, a manual choice holds until the rule changes, then it is gone. */
    @Test fun automationSwitchesAndAManualChoiceHoldsUntilTheConditionChanges() = runTest {
        val r = repos()
        val work = r.work()
        val now = at("2026-12-23T12:00:00+01:00")
        val screenOn = app.adzero.engine.Signals(true, app.adzero.engine.NetworkKind.WIFI, false)
        val screenOff = screenOn.copy(screenOn = false)
        try {
            r.schedules.putAutomation(AutomationRule(condition = app.adzero.engine.Trigger.SCREEN_OFF, profileId = work))
            AutomationSignals.current.value = screenOff
            r.schedules.apply(now)
            assertEquals(work, r.settings.settings.first().activeProfileId)
            AutomationSignals.current.value = screenOn
            r.schedules.apply(now)
            assertEquals(FirewallProfile.DEFAULT_ID, r.settings.settings.first().activeProfileId) // back to the base
            // Manual choice with the screen on: holds while the screen stays on…
            r.profiles.setActive(work)
            r.schedules.apply(now)
            assertEquals(work, r.settings.settings.first().activeProfileId)
            // …ends at screen-off (the rule wants work anyway), and stays ended when the screen comes back.
            AutomationSignals.current.value = screenOff
            r.schedules.apply(now)
            assertEquals(0L, r.settings.settings.first().manualProfileUntil)
            r.profiles.setActive(FirewallProfile.DEFAULT_ID)
            r.schedules.apply(now)
            assertEquals(FirewallProfile.DEFAULT_ID, r.settings.settings.first().activeProfileId) // held against the rule
            AutomationSignals.current.value = screenOn
            r.schedules.apply(now)
            AutomationSignals.current.value = screenOff
            r.schedules.apply(now)
            assertEquals(work, r.settings.settings.first().activeProfileId) // the hold did not come back
        } finally {
            AutomationSignals.current.value = null
        }
    }

    @Test fun deletingTheProfileDeletesItsSchedules() = runTest {
        val r = repos()
        val work = r.work()
        r.schedules.put(ProfileSchedule(profileId = work, days = Schedules.ALL_DAYS, startMinute = 0, endMinute = 60))
        r.profiles.delete(work)
        assertTrue(r.schedules.schedules.first().isEmpty())
    }

    @Test fun applySwitchesWithoutAHoldAndReturnsTheNextBoundary() = runTest {
        val r = repos()
        val work = r.work()
        r.schedules.put(ProfileSchedule(profileId = work, days = 0b1_1111, startMinute = 540, endMinute = 1020))

        assertEquals(at("2026-03-02T17:00+01:00").toInstant(), r.schedules.apply(at("2026-03-02T10:00+01:00")))
        assertEquals(work, r.settings.settings.first().activeProfileId)
        assertEquals("the scheduler sets no hold", 0L, r.settings.settings.first().manualProfileUntil)

        // Late and duplicate triggers converge.
        r.schedules.apply(at("2026-03-02T17:30+01:00"))
        assertEquals(at("2026-03-03T09:00+01:00").toInstant(), r.schedules.apply(at("2026-03-02T17:30+01:00")))
        assertEquals(FirewallProfile.DEFAULT_ID, r.settings.settings.first().activeProfileId)
    }

    @Test fun noSchedulesMeansNoAlarmAndNoSwitch() = runTest {
        val r = repos()
        val work = r.work()
        r.settings.setActiveProfileId(work)
        assertNull(r.schedules.apply(at("2026-03-02T10:00+01:00")))
        assertEquals(work, r.settings.settings.first().activeProfileId)
        r.profiles.setActive(FirewallProfile.DEFAULT_ID)
        assertEquals("no hold without schedules", 0L, r.settings.settings.first().manualProfileUntil)
    }

    @Test fun manualChoiceHoldsUntilTheNextBoundary() = runTest {
        val r = repos()
        val work = r.work()
        // Every day 00:00 to 23:59, so whatever the real clock says, a boundary lies ahead.
        r.schedules.put(ProfileSchedule(profileId = work, days = Schedules.ALL_DAYS, startMinute = 0, endMinute = 1439))
        r.profiles.setActive(FirewallProfile.DEFAULT_ID)
        val until = r.settings.settings.first().manualProfileUntil
        assertEquals(r.schedules.state().nextBoundary!!.toEpochMilli(), until)

        r.schedules.apply()
        assertEquals("held", FirewallProfile.DEFAULT_ID, r.settings.settings.first().activeProfileId)

        // After the boundary the schedule wins again.
        val after = java.time.Instant.ofEpochMilli(until).atZone(ZoneId.systemDefault())
        r.schedules.apply(after)
        assertEquals(r.schedules.state(after).profileId ?: FirewallProfile.DEFAULT_ID, r.settings.settings.first().activeProfileId)

        // A non-manual switch records no hold; an edit ends one.
        r.profiles.setActive(work, manual = false)
        assertEquals(until, r.settings.settings.first().manualProfileUntil)
        r.profiles.setActive(FirewallProfile.DEFAULT_ID)
        r.schedules.put(r.schedules.schedules.first().single().copy(endMinute = 1438))
        assertEquals(0L, r.settings.settings.first().manualProfileUntil)
    }
}
