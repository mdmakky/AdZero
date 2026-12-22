package app.adzero.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.engine.Mask
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, AdZeroDatabase::class.java).addCallback(DefaultBlocklist).build()
    private val dir = File(context.cacheDir, "profile-test-${System.nanoTime()}")

    @After fun close() {
        db.close()
        dir.deleteRecursively()
    }

    private fun TestScope.repo(): Pair<ProfileRepository, SettingsRepository> {
        val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(dir, "s.preferences_pb") })
        val firewall = FirewallRepository(db.firewall(), InstalledApps({ emptyList() }, backgroundScope), settings)
        return ProfileRepository(db.profiles(), firewall, settings, ScheduleRepository(db.schedules(), settings)) to settings
    }

    @Test fun duplicateCopiesEveryRow() = runTest {
        val (repo) = repo()
        val work = repo.create("Work", ProfileTemplate.WORK)
        db.firewall().setUnruledDefault(work, Mask.MOBILE)
        db.firewall().put(listOf(AppRule.of(work, "a", Mask.WIFI, 5), AppRule.of(work, "b", 0, 6), AppRule.of(1, "c", Mask.ALL_NETWORKS, 7)))
        repo.putDomainRule(work, "x.example", false)
        repo.putDomainRule(work, "y.example", true)

        val copy = repo.duplicate(work, "Work 2")

        val original = db.profiles().profile(work)!!
        assertEquals(original.copy(id = copy, name = "Work 2", createdAt = 0), db.profiles().profile(copy)!!.copy(createdAt = 0))
        assertEquals(
            db.firewall().rules(work).first().map { it.copy(profileId = 0) }.toSet(),
            db.firewall().rules(copy).first().map { it.copy(profileId = 0) }.toSet(),
        )
        assertEquals(listOf("x.example" to false, "y.example" to true), repo.domainRules(copy).first().map { it.domain to it.allow })
        val summary = repo.profiles().first().single { it.id == copy }
        assertEquals(listOf(2, 2, ProfileTemplate.WORK.ordinal), listOf(summary.appRules, summary.domainRules, summary.template.ordinal))
    }

    @Test fun deletingTheActiveProfileSwitchesToDefaultFirstAndCascades() = runTest {
        val (repo, settings) = repo()
        val home = repo.create("Home", ProfileTemplate.HOME)
        db.firewall().put(listOf(AppRule.of(home, "a", Mask.WIFI, 5)))
        repo.putDomainRule(home, "x.example", false)
        repo.setActive(home)
        assertEquals(mapOf("x.example" to false), repo.activeDomainRules.first { it.isNotEmpty() })

        repo.delete(home)

        assertEquals(FirewallProfile.DEFAULT_ID, settings.settings.first().activeProfileId)
        assertEquals(listOf(1L), repo.profiles().first().map { it.id })
        assertTrue(db.firewall().rules(home).first().isEmpty())
        assertTrue(repo.domainRules(home).first().isEmpty())
        assertEquals(emptyMap<String, Boolean>(), repo.activeDomainRules.first())
    }

    @Test fun defaultCannotBeDeleted() = runTest {
        val (repo) = repo()
        repo.putDomainRule(1, "x.example", true)
        repo.delete(FirewallProfile.DEFAULT_ID)
        assertEquals(listOf(1L), repo.profiles().first().map { it.id })
        assertEquals(1, repo.domainRules(1).first().size)
    }

    @Test fun missingActiveIdFallsBackToDefault() = runTest {
        val (repo, settings) = repo()
        repo.putDomainRule(1, "d.example", false)
        settings.setActiveProfileId(42)
        assertEquals(listOf(true), repo.profiles().first().map { it.active })
        assertEquals(mapOf("d.example" to false), repo.activeDomainRules.first())
    }

    @Test fun createRenameAndOrder() = runTest {
        val (repo) = repo()
        val a = repo.create("A", ProfileTemplate.CUSTOM)
        repo.rename(a, "Renamed")
        val all = repo.profiles().first()
        assertEquals(listOf("Default", "Renamed"), all.map { it.name })
        assertEquals(0, db.profiles().profile(a)!!.blockUnruled)
        assertTrue(db.profiles().profile(a)!!.createdAt > 0)
    }
}
