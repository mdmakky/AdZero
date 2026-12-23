package app.adzero.data

import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.engine.Category
import app.adzero.engine.Outcome
import app.adzero.engine.Verdict
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import app.adzero.engine.RuleNote
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FilterRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, AdZeroDatabase::class.java).addCallback(DefaultBlocklist).build()
    private val dir = File(context.cacheDir, "filter-test-${System.nanoTime()}").apply { mkdirs() }

    @After fun close() {
        db.close()
        dir.deleteRecursively()
        File(context.filesDir, "blocklists").listFiles()?.filter { it.name != "${DefaultBlocklist.ID}.txt" }?.forEach { it.delete() }
    }

    private fun TestScope.repos(): Triple<FilterRepository, ProfileRepository, SettingsRepository> {
        val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(dir, "s.preferences_pb") })
        val firewall = FirewallRepository(db.firewall(), InstalledApps({ emptyList() }, backgroundScope), settings)
        val profiles = ProfileRepository(db.profiles(), firewall, settings, ScheduleRepository(db.schedules(), settings))
        return Triple(FilterRepository(context, db.rules(), db.blocklists(), profiles), profiles, settings)
    }

    private fun listFile(vararg domains: String): Uri =
        Uri.fromFile(File(dir, "list-${System.nanoTime()}.txt").apply { writeText(domains.joinToString("\n")) })

    @Test fun existingListIsGeneralAndEachListReportsItsCategory() = runTest {
        val (filters) = repos()
        assertEquals(listOf(Category.GENERAL), filters.blocklists.first().map { it.category })

        filters.addFromFile(listFile("tracker.example"), Category.TRACKERS)
        filters.addFromFile(listFile("bad.example", "tracker.example"), Category.MALWARE)

        val filter = filters.filter.first { it.decide("bad.example").outcome.blocked }
        assertEquals(Verdict(Outcome.BLOCKED_BY_LIST, Category.MALWARE), filter.decide("x.bad.example"))
        assertEquals(Verdict(Outcome.BLOCKED_BY_LIST, Category.MALWARE), filter.decide("tracker.example")) // most specific label wins
        assertEquals(listOf(Category.GENERAL, Category.TRACKERS, Category.MALWARE), filters.blocklists.first().map { it.category })
    }

    /** M8: the same content twice is refused and leaves nothing behind; overlap counts shared names. */
    @Test fun duplicateContentIsRefusedAndOverlapCountsSharedNames() = runTest {
        val (filters) = repos()
        filters.setEnabled(DefaultBlocklist.ID, false)
        filters.addFromFile(listFile("a.example", "b.example", "c.example"))
        try {
            filters.addFromFile(listFile("a.example", "b.example", "c.example"))
            fail("duplicate accepted")
        } catch (e: ImportException) {
            assertEquals(ImportError.DUPLICATE, e.error)
        }
        assertEquals(2, filters.blocklists.first().size)
        filters.addFromFile(listFile("x.b.example", "c.example", "d.example"), Category.ADS)
        val (first, second) = filters.blocklists.first().filter { it.id != DefaultBlocklist.ID }
        assertEquals(mapOf(first.id to 1, second.id to 2), filters.overlap()) // c.example; x.b.example via b.example
    }

    /** M8: rule notes come from the compiled lists. */
    @Test fun ruleNotesFollowTheLists() = runTest {
        val (filters) = repos()
        filters.addFromFile(listFile("bad.example"), Category.MALWARE)
        filters.setRule("www.bad.example", allow = true)
        assertEquals(RuleNote.ALLOWS_THREAT, filters.ruleNotes.first { it.isNotEmpty() }["www.bad.example"])
    }

    /** M7: the explanation names every enabled list that has the name or a parent, and skips disabled ones. */
    @Test fun listsContainingNamesEnabledListsWithTheDomainOrAParent() = runTest {
        val (filters) = repos()
        filters.addFromFile(listFile("tracker.example"), Category.TRACKERS)
        filters.addFromFile(listFile("bad.example", "tracker.example"), Category.MALWARE)
        val names = { d: String -> kotlinx.coroutines.runBlocking { filters.listsContaining(d).map { it.category } } }
        assertEquals(listOf(Category.MALWARE), names("x.bad.example"))
        assertEquals(listOf(Category.TRACKERS, Category.MALWARE), names("tracker.example"))
        filters.setEnabled(filters.blocklists.first().single { it.category == Category.TRACKERS }.id, false)
        assertEquals(listOf(Category.MALWARE), names("tracker.example"))
        assertEquals(emptyList<Category>(), names("fine.example"))
    }

    @Test fun aListChangeCompilesOnlyItsCategoryAndCollectorsShareTheSets() = runTest {
        val (filters) = repos()
        filters.addFromFile(listFile("ads.example"), Category.ADS)
        filters.addFromFile(listFile("tracker.example"), Category.TRACKERS)
        filters.filter.first { it.decide("tracker.example").outcome.blocked }
        val before = filters.compiles.get()

        // A second collector (a screen opening while the service runs) compiles nothing.
        assertEquals(Outcome.BLOCKED_BY_LIST, filters.filter.first().decide("ads.example").outcome)
        assertEquals(before, filters.compiles.get())

        // A new ADS list compiles ADS only; GENERAL and TRACKERS are reused.
        filters.addFromFile(listFile("more-ads.example"), Category.ADS)
        filters.filter.first { it.decide("more-ads.example").outcome.blocked }
        assertEquals(before + 1, filters.compiles.get())

        // Disabling the only TRACKERS list drops that category without compiling anything.
        val trackers = filters.blocklists.first().single { it.category == Category.TRACKERS }
        filters.setEnabled(trackers.id, false)
        filters.filter.first { !it.decide("tracker.example").outcome.blocked }
        assertEquals(before + 1, filters.compiles.get())
    }

    @Test fun profileSwitchRebuildsTheFilterWithThatProfilesRules() = runTest {
        val (filters, profiles) = repos()
        val work = profiles.create("Work", ProfileTemplate.WORK)
        profiles.putDomainRule(work, "work.example", false)
        filters.setRule("work.example", true)

        assertEquals(Outcome.ALLOWED_BY_RULE, filters.filter.first().decide("work.example").outcome)
        profiles.setActive(work)
        val switched = filters.filter.first { it.decide("work.example").outcome == Outcome.BLOCKED_BY_RULE }
        assertEquals(null, switched.decide("work.example").category)

        profiles.setActive(FirewallProfile.DEFAULT_ID)
        filters.filter.first { it.decide("work.example").outcome == Outcome.ALLOWED_BY_RULE }
    }

    @Test fun presetWithFailedDownloadLeavesNoList() = runTest {
        val (filters) = repos()
        val broken = BlocklistPreset("Broken", "https://127.0.0.1:1/list.txt", Category.TRACKERS, "GPL-3.0, HaGeZi", "https://example.invalid")
        try {
            filters.addPreset(broken)
            fail("expected a download failure")
        } catch (e: ImportException) {
            assertEquals(ImportError.DOWNLOAD_FAILED, e.error)
        }
        assertEquals(listOf(DefaultBlocklist.ID), filters.blocklists.first().map { it.id })
    }

    @Test fun presetsAreHaGeZiDownloadsWithLicence() {
        val all = FilterRepository.PRESETS
        assertTrue(all.all { it.url.startsWith("https://") && it.licence.isNotBlank() && it.source.startsWith("https://") })
        // M7: one non-HaGeZi source, checked in docs/m7/research.md.
        val (presets, others) = all.partition { "/hagezi/" in it.url }
        assertEquals(listOf("https://phish.co.za/latest/phishing-domains-ACTIVE.txt"), others.map { it.url })
        assertTrue(others.single().licence.startsWith("MIT") && others.single().category == Category.MALWARE)
        assertTrue(presets.all { it.url.startsWith("https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/") && it.url.endsWith("-onlydomains.txt") })
        assertTrue(presets.all { it.licence == "GPL-3.0, HaGeZi" && it.source == "https://github.com/hagezi/dns-blocklists" })
        assertEquals(Category.ADS, presets.single { it.url.endsWith("/light-onlydomains.txt") }.category)
        assertEquals(Category.MALWARE, presets.single { it.url.endsWith("/tif.mini-onlydomains.txt") }.category)
        assertTrue(presets.filter { "/native." in it.url }.all { it.category == Category.TRACKERS })
        // Never bundled: no preset data in the APK's assets.
        assertEquals(listOf(DefaultBlocklist.ASSET), context.assets.list("")!!.filter { it.endsWith(".txt") })
    }
}
