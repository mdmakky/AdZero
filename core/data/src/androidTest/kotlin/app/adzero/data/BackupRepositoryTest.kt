package app.adzero.data

import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.engine.AdFinding
import app.adzero.engine.Category
import app.adzero.engine.Confidence
import app.adzero.engine.DnsProvider
import app.adzero.engine.FlowVerdict
import app.adzero.engine.Mask
import app.adzero.engine.NetworkKind
import app.adzero.engine.Outcome
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** B1 to B7 of `docs/m5/test-plan.md`, against a real Room database, DataStore and the platform's org.json. */
@RunWith(AndroidJUnit4::class)
class BackupRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "backup-test-${System.nanoTime()}").apply { mkdirs() }
    private val dbs = mutableListOf<AdZeroDatabase>()

    @After fun close() {
        dbs.forEach { it.close() }
        dir.deleteRecursively()
        File(context.filesDir, "blocklists").listFiles()?.filter { it.name != "${DefaultBlocklist.ID}.txt" }?.forEach { it.delete() }
    }

    /** One install: a database, a settings file and the repositories over them. */
    private inner class Install(name: String, scope: CoroutineScope) {
        val db = Room.inMemoryDatabaseBuilder(context, AdZeroDatabase::class.java).addCallback(DefaultBlocklist).build().also { dbs += it }
        val store = PreferenceDataStoreFactory.create { File(dir, "$name.preferences_pb") }
        val settings = SettingsRepository(store)
        val firewall = FirewallRepository(db.firewall(), InstalledApps({ emptyList() }, scope), settings)
        val profiles = ProfileRepository(db.profiles(), firewall, settings, ScheduleRepository(db.schedules(), settings))
        val filters = FilterRepository(context, db.rules(), db.blocklists(), profiles)
        val backups = BackupRepository(context, db.backup(), settings, store, filters, db.blocklists())

        /** Everything a restore may touch, plus the settings file, for "nothing changed" checks. */
        suspend fun state(): Pair<Backup, Preferences> = db.backup().snapshot(0, "", BACKUP_SETTINGS) to store.data.first()
    }

    private suspend fun Install.seed(): Long {
        filters.setRule("ads.example", false)
        filters.setRule("ok.example", true)
        val work = profiles.create("Work", ProfileTemplate.WORK)
        db.firewall().put(listOf(AppRule.of(work, "com.example.chat", Mask.MOBILE, 5), AppRule.of(1, "com.example.game", Mask.WIFI, 6)))
        profiles.putDomainRule(work, "news.example", false)
        db.reward().upsertApp(RewardApp("com.example.game", monitor = true, notify = true))
        db.schedules().put(ProfileSchedule(profileId = work, days = 0b11111, startMinute = 540, endMinute = 1020))
        db.blocklists().insert(Blocklist(name = "Mine", url = "https://127.0.0.1:1/mine.txt", enabled = true, domains = 3, updatedAt = 9, category = Category.ADS))
        db.blocklists().insert(Blocklist(name = "from-file.txt", url = null, enabled = true, domains = 3, updatedAt = 9))
        settings.setThemeMode(ThemeMode.DARK)
        settings.setDnsProvider(DnsProvider.QUAD9)
        settings.setFirewallEnabled(true)
        settings.setActiveProfileId(work)
        return work
    }

    /** History that must never leave the phone (B5), each with a marker to look for in the file. */
    private suspend fun Install.seedHistory() {
        db.events().insert(listOf(Event(time = 1, domain = "secret-event.example", type = 1, outcome = Outcome.BLOCKED_BY_LIST)))
        db.flowEvents().insert(
            listOf(FlowEvent(time = 1, uid = 10_123, packageName = "com.secret.flow", protocol = 6, remoteAddress = "203.0.113.9", remotePort = 443, network = NetworkKind.WIFI, verdict = FlowVerdict.ALLOWED)),
        )
        db.stats().upsert(1, "secret-stat.example", 10_123, null, true, 4)
        val session = db.reward().insertSession(
            AdSession(uid = 10_123, packageName = "com.secret.session", startedAt = 1, lastAt = 2, families = "secretfamily", blocked = 1, allowed = 0, finding = AdFinding.NOT_LOADED_PROBABLY, confidence = Confidence.LOW),
        )
        db.reward().upsertDomains(listOf(AdSessionDomain(session, "secret-ad.example", true, 1, "secretfamily")))
        db.reward().upsertAllowance(AdAllowance("com.secret.allowance", until = Long.MAX_VALUE, createdAt = 1))
    }

    private fun file(bytes: ByteArray): Uri = Uri.fromFile(File(dir, "f-${System.nanoTime()}.json").apply { writeBytes(bytes) })

    /** B1, B5, B7: export, then restore on a fresh install. */
    @Test fun exportThenRestoreOnAFreshInstall() = runTest {
        val a = Install("a", backgroundScope)
        a.seed()
        a.seedHistory()
        val exported = file(byteArrayOf())
        a.backups.export(exported)
        val text = File(exported.path!!).readText()
        for (marker in listOf("secret", "203.0.113.9", "10123", "onboarding", "protection")) assertFalse(marker, marker in text)

        val b = Install("b", backgroundScope)
        val restored = b.backups.restore((b.backups.read(exported) as BackupRepository.ReadResult.Plain).backup)
        restored.downloads.join()
        assertEquals(listOf("from-file.txt"), restored.fileLists)
        assertTrue(restored.settingsSaved)

        val before = a.db.backup().snapshot(0, "", BACKUP_SETTINGS)
        val after = b.db.backup().snapshot(0, "", BACKUP_SETTINGS)
        assertEquals(before.copy(lists = emptyList()), after.copy(lists = emptyList()))
        assertEquals(a.backups.snapshot().settings, b.backups.snapshot().settings)
        // The bundled list maps to list 1; the URL list could not download, so it stays, disabled, with the reason.
        val lists = b.db.backup().lists()
        assertEquals(listOf(DefaultBlocklist.ID to true), lists.take(1).map { it.id to it.enabled })
        assertEquals(listOf(Triple("Mine", false, ImportError.DOWNLOAD_FAILED.name)), lists.drop(1).map { Triple(it.name, it.enabled, it.lastError) })
        assertEquals(Category.ADS, lists[1].category)
    }

    /** D11: full replacement; list 1 and profile 1 keep their ids; old list files go. B3: device state stays. */
    @Test fun restoreReplacesEverythingAndKeepsIdOne() = runTest {
        val i = Install("i", backgroundScope)
        i.seed()
        i.settings.completeOnboarding()
        i.settings.setProtectionWanted(true)
        i.settings.setManualProfileUntil(Long.MAX_VALUE)
        val oldList = i.db.blocklists().insert(Blocklist(name = "Old", url = null, enabled = true, domains = 1, updatedAt = 1))
        val oldFile = File(File(context.filesDir, "blocklists").apply { mkdirs() }, "$oldList.txt").apply { writeText("old.example\n") }

        val backup = Backup(
            createdAt = 1, appVersion = "0.5.0",
            settings = BACKUP_SETTINGS.copy(activeProfileId = 7),
            rules = listOf(Rule("new.example", true)),
            lists = listOf(BackupList("StevenBlack hosts", null, false, Category.GENERAL, isDefault = true)),
            profiles = listOf(FirewallProfile(1, "Renamed", Mask.WIFI), FirewallProfile(7, "Seven", 0, ProfileTemplate.HOME, 3)),
            appRules = listOf(AppRule.of(7, "com.example.new", Mask.MOBILE, 1)),
            profileRules = emptyList(),
            rewardApps = emptyList(),
            schedules = listOf(ProfileSchedule(4, 7, 1, 0, 60)),
        )
        i.backups.restore(backup).downloads.join()

        val after = i.db.backup().snapshot(1, "0.5.0", BACKUP_SETTINGS.copy(activeProfileId = 7))
        assertEquals(backup, after.copy(lists = backup.lists))
        assertEquals(listOf(DefaultBlocklist.ID to false), i.db.backup().lists().map { it.id to it.enabled })
        assertFalse(oldFile.exists())
        val s = i.settings.settings.first()
        assertTrue(s.onboardingComplete)
        assertTrue(s.protectionWanted)
        assertEquals(0L, s.manualProfileUntil)
        assertEquals(7L, s.activeProfileId)
    }

    /** B6: a failure after half the inserts leaves the database and the settings as they were. */
    @Test fun failureMidApplyChangesNothing() = runTest {
        val i = Install("i", backgroundScope)
        i.seed()
        val before = i.state()
        // Two schedules with one id: the last insert of the transaction fails.
        val bad = i.backups.snapshot().let { it.copy(rules = listOf(Rule("new.example", true)), schedules = it.schedules + it.schedules) }
        try {
            i.backups.restore(bad)
            fail("expected the insert to fail")
        } catch (e: android.database.sqlite.SQLiteConstraintException) {
            // expected
        }
        assertEquals(before, i.state())
    }

    /** B2 on the device: the platform's org.json refuses the whole corpus, and nothing changes. */
    @Test fun malformedFilesChangeNothing() = runTest {
        val i = Install("i", backgroundScope)
        i.seed()
        val before = i.state()
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val names = assets.list("backup")!!.filter { it != "valid.json" }
        assertTrue(names.size > 40)
        val oversized = ByteArray(BackupCodec.MAX_BYTES + 1) { ' '.code.toByte() }
        for ((name, bytes) in names.map { it to assets.open("backup/$it").readBytes() } + ("oversized" to oversized)) {
            try {
                i.backups.read(file(bytes))
                fail("$name was accepted")
            } catch (e: BackupException) {
                if (name == "version-99.json") assertTrue(e.errors.single().contains("newer AdZero"))
            }
        }
        i.backups.read(file(assets.open("backup/valid.json").readBytes()))
        assertEquals(before, i.state())
    }

    /** M8: an encrypted export reads as locked, refuses a wrong password, and opens to the same backup. */
    @Test fun encryptedExportNeedsItsPassword() = runTest {
        val a = Install("enc", backgroundScope)
        a.seed()
        val exported = file(byteArrayOf())
        a.backups.export(exported, "correct horse battery".toCharArray())
        val text = File(exported.path!!).readText()
        assertFalse("secret" in text || "adzero-backup\"" in text)
        val locked = a.backups.read(exported) as BackupRepository.ReadResult.Locked
        try {
            a.backups.unlock(locked.bytes, "wrong horse battery".toCharArray())
            fail("wrong password accepted")
        } catch (e: BackupException) {
            assertTrue(e.errors.single().startsWith("Wrong password"))
        }
        val started = System.nanoTime()
        val backup = a.backups.unlock(locked.bytes, "correct horse battery".toCharArray())
        android.util.Log.i("AdZero", "unlock took ${(System.nanoTime() - started) / 1_000_000} ms")
        assertEquals(a.backups.snapshot().copy(createdAt = 0), backup.copy(createdAt = 0))
    }

    private companion object {
        val BACKUP_SETTINGS = BackupSettings(ThemeMode.SYSTEM, DnsProvider.CLOUDFLARE, true, false, false, 1, false, 168, true)
    }
}
