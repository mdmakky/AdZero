package app.adzero.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val db = "migration-test"
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule val helper = MigrationTestHelper(instrumentation, AdZeroDatabase::class.java)

    @Test fun version1RowsSurviveAndDefaultProfileIsSeeded() {
        helper.createDatabase(db, 1).apply {
            execSQL("INSERT INTO event (id, time, domain, type, outcome) VALUES (1, 100, 'ads.example', 1, 'BLOCKED')")
            execSQL("INSERT INTO rule (domain, allow) VALUES ('ok.example', 1)")
            execSQL("INSERT INTO blocklist (id, name, url, enabled, domains, updatedAt) VALUES (1, 'StevenBlack hosts', 'https://x', 1, 5, 7)")
            close()
        }

        val migrated = helper.runMigrationsAndValidate(db, 2, true)

        migrated.query("SELECT domain, outcome, uid FROM event").use {
            it.moveToFirst()
            assertEquals("ads.example", it.getString(0))
            assertEquals("BLOCKED", it.getString(1))
            assertEquals(true, it.isNull(2))
        }
        migrated.query("SELECT domain, allow FROM rule").use {
            it.moveToFirst()
            assertEquals("ok.example", it.getString(0))
            assertEquals(1, it.getInt(1))
        }
        migrated.query("SELECT id, enabled, domains FROM blocklist").use {
            it.moveToFirst()
            assertEquals(listOf(1, 1, 5), listOf(it.getInt(0), it.getInt(1), it.getInt(2)))
        }
        migrated.query("SELECT id, blockUnruled FROM firewall_profile").use {
            assertEquals(1, it.count)
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
            assertEquals(0, it.getInt(1))
        }
    }

    /** Rows as an M2 install writes them: logged lookups with and without a UID, rules, profiles and flows. */
    private fun SupportSQLiteDatabase.insertM2Rows() {
        execSQL("INSERT INTO event (id, time, domain, type, outcome, uid) VALUES (1, 100, 'ads.example', 1, 'BLOCKED_BY_LIST', NULL)")
        execSQL("INSERT INTO event (id, time, domain, type, outcome, uid) VALUES (2, 200, 'ok.example', 28, 'ALLOWED', 10123)")
        execSQL("INSERT INTO rule (domain, allow) VALUES ('ok.example', 1)")
        execSQL("INSERT INTO blocklist (id, name, url, enabled, domains, updatedAt) VALUES (1, 'StevenBlack hosts', 'https://x', 1, 5, 7)")
        execSQL("INSERT INTO blocklist (id, name, url, enabled, domains, updatedAt) VALUES (2, 'Imported', NULL, 0, 3, 8)")
        execSQL("INSERT OR IGNORE INTO firewall_profile (id, name, blockUnruled) VALUES (1, 'Default', 0)")
        execSQL("INSERT INTO firewall_profile (id, name, blockUnruled) VALUES (2, 'Strict', 3)")
        execSQL("INSERT INTO app_rule VALUES (1, 'com.example.a', 1, 1, 0, 0, 50)")
        execSQL("INSERT INTO app_rule VALUES (2, 'com.example.b', 0, 1, 1, 1, 60)")
        execSQL("INSERT INTO flow_event (id, time, uid, packageName, protocol, remoteAddress, remotePort, network, verdict) VALUES (1, 300, 10123, 'com.example.a', 6, '192.0.2.1', 443, 'WIFI', 'BLOCKED_BY_RULE')")
    }

    private fun SupportSQLiteDatabase.rows(sql: String): List<List<String?>> = query(sql).use { c ->
        buildList { while (c.moveToNext()) add((0 until c.columnCount).map { if (c.isNull(it)) null else c.getString(it) }) }
    }

    private fun assertM2RowsKept(db: SupportSQLiteDatabase) {
        assertEquals(
            listOf(listOf("1", "ads.example", "BLOCKED_BY_LIST", null, null), listOf("2", "ok.example", "ALLOWED", "10123", null)),
            db.rows("SELECT id, domain, outcome, uid, category FROM event ORDER BY id"),
        )
        assertEquals(listOf(listOf("ok.example", "1")), db.rows("SELECT domain, allow FROM rule"))
        assertEquals(
            listOf(listOf("1", "1", "5", "GENERAL"), listOf("2", "0", "3", "GENERAL")),
            db.rows("SELECT id, enabled, domains, category FROM blocklist ORDER BY id"),
        )
        assertEquals(
            listOf(listOf("1", "Default", "0", "CUSTOM", "0"), listOf("2", "Strict", "3", "CUSTOM", "0")),
            db.rows("SELECT id, name, blockUnruled, template, createdAt FROM firewall_profile ORDER BY id"),
        )
        assertEquals(
            listOf(listOf("1", "com.example.a", "1", "1", "0", "0"), listOf("2", "com.example.b", "0", "1", "1", "1")),
            db.rows("SELECT profileId, packageName, blockWifi, blockMobile, blockRoaming, blockScreenOff FROM app_rule ORDER BY profileId"),
        )
        assertEquals(listOf(listOf("10123", "443", "BLOCKED_BY_RULE")), db.rows("SELECT uid, remotePort, verdict FROM flow_event"))
        assertEquals(listOf(listOf("0")), db.rows("SELECT COUNT(*) FROM profile_rule"))
        assertEquals(listOf(listOf("0")), db.rows("SELECT COUNT(*) FROM domain_stat"))
    }

    @Test fun version2RowsSurviveVersion3() {
        helper.createDatabase(db, 2).apply {
            insertM2Rows()
            close()
        }
        val migrated = helper.runMigrationsAndValidate(db, 3, true)
        assertM2RowsKept(migrated)

        // The new tables work, and deleting a profile still cascades to its rules of both kinds.
        migrated.execSQL("PRAGMA foreign_keys = ON")
        migrated.execSQL("INSERT INTO profile_rule (profileId, domain, allow) VALUES (2, 'work.example', 0)")
        migrated.execSQL("INSERT INTO domain_stat (day, domain, uid, category, blocked, count) VALUES (20000, 'ads.example', -1, 'ADS', 1, 4)")
        migrated.execSQL("DELETE FROM firewall_profile WHERE id = 2")
        assertEquals(listOf(listOf("0")), migrated.rows("SELECT COUNT(*) FROM profile_rule"))
        assertEquals(listOf(listOf("1")), migrated.rows("SELECT COUNT(*) FROM app_rule"))
        assertEquals(listOf(listOf("4")), migrated.rows("SELECT count FROM domain_stat"))
    }

    @Test fun version3RowsSurviveVersion4() {
        helper.createDatabase(db, 3).apply {
            insertM2Rows()
            execSQL("UPDATE event SET category = 'ADS' WHERE id = 1")
            execSQL("UPDATE blocklist SET category = 'ADS' WHERE id = 2")
            execSQL("INSERT INTO profile_rule (profileId, domain, allow) VALUES (2, 'work.example', 0)")
            execSQL("INSERT INTO domain_stat (day, domain, uid, category, blocked, count) VALUES (20000, 'ads.example', 10123, 'ADS', 1, 4)")
            close()
        }
        val migrated = helper.runMigrationsAndValidate(db, 4, true)

        assertEquals(listOf(listOf("1", "ADS"), listOf("2", null)), migrated.rows("SELECT id, category FROM event ORDER BY id"))
        assertEquals(listOf(listOf("1", "GENERAL"), listOf("2", "ADS")), migrated.rows("SELECT id, category FROM blocklist ORDER BY id"))
        assertEquals(listOf(listOf("2", "work.example", "0")), migrated.rows("SELECT profileId, domain, allow FROM profile_rule"))
        assertEquals(listOf(listOf("20000", "10123", "ADS", "4")), migrated.rows("SELECT day, uid, category, count FROM domain_stat"))
        assertEquals(listOf(listOf("2")), migrated.rows("SELECT COUNT(*) FROM app_rule"))
        assertEquals(listOf(listOf("1")), migrated.rows("SELECT COUNT(*) FROM flow_event"))

        // The new tables start empty, work, and a session's domains go with it.
        for (t in listOf("ad_session", "ad_session_domain", "ad_allowance", "reward_app")) {
            assertEquals(listOf(listOf("0")), migrated.rows("SELECT COUNT(*) FROM $t"))
        }
        migrated.execSQL("PRAGMA foreign_keys = ON")
        migrated.execSQL(
            "INSERT INTO ad_session (id, uid, packageName, startedAt, lastAt, families, blocked, allowed, finding, confidence) " +
                "VALUES (1, 10123, 'com.example.a', 1000, 2000, 'applovin', 3, 0, 'NOT_LOADED_PROBABLY', 'HIGH')",
        )
        migrated.execSQL("INSERT INTO ad_session_domain (sessionId, domain, blocked, count, family) VALUES (1, 'ms.applovin.com', 1, 3, 'applovin')")
        migrated.execSQL("INSERT INTO ad_allowance (packageName, until, createdAt) VALUES ('com.example.a', 5000, 1000)")
        migrated.execSQL("INSERT INTO reward_app (packageName, monitor, notify) VALUES ('com.example.a', 1, 0)")
        migrated.execSQL("DELETE FROM ad_session WHERE id = 1")
        assertEquals(listOf(listOf("0")), migrated.rows("SELECT COUNT(*) FROM ad_session_domain"))
        assertEquals(listOf(listOf("1")), migrated.rows("SELECT COUNT(*) FROM ad_allowance"))
    }

    @Test fun version4RowsSurviveVersion5() {
        helper.createDatabase(db, 4).apply {
            insertM2Rows()
            execSQL("UPDATE blocklist SET category = 'ADS' WHERE id = 2")
            execSQL("INSERT INTO profile_rule (profileId, domain, allow) VALUES (2, 'work.example', 0)")
            execSQL("INSERT INTO domain_stat (day, domain, uid, category, blocked, count) VALUES (20000, 'ads.example', 10123, 'ADS', 1, 4)")
            execSQL(
                "INSERT INTO ad_session (id, uid, packageName, startedAt, lastAt, families, blocked, allowed, finding, confidence) " +
                    "VALUES (1, 10123, 'com.example.a', 1000, 2000, 'applovin', 3, 0, 'NOT_LOADED_PROBABLY', 'HIGH')",
            )
            execSQL("INSERT INTO ad_session_domain (sessionId, domain, blocked, count, family) VALUES (1, 'ms.applovin.com', 1, 3, 'applovin')")
            execSQL("INSERT INTO ad_allowance (packageName, until, createdAt) VALUES ('com.example.a', 5000, 1000)")
            execSQL("INSERT INTO reward_app (packageName, monitor, notify) VALUES ('com.example.a', 1, 0)")
            close()
        }
        val migrated = helper.runMigrationsAndValidate(db, 5, true)

        // Every M4 row is kept; the new list columns start empty, so nothing looks checked or failed.
        assertEquals(
            listOf(listOf("1", "GENERAL", null, null, null, "0", null), listOf("2", "ADS", null, null, null, "0", null)),
            migrated.rows("SELECT id, category, etag, lastModified, sha256, checkedAt, lastError FROM blocklist ORDER BY id"),
        )
        assertEquals(listOf(listOf("2", "work.example", "0")), migrated.rows("SELECT profileId, domain, allow FROM profile_rule"))
        assertEquals(listOf(listOf("20000", "10123", "ADS", "4")), migrated.rows("SELECT day, uid, category, count FROM domain_stat"))
        assertEquals(listOf(listOf("2")), migrated.rows("SELECT COUNT(*) FROM app_rule"))
        assertEquals(listOf(listOf("1")), migrated.rows("SELECT COUNT(*) FROM flow_event"))
        for (t in listOf("ad_session", "ad_session_domain", "ad_allowance", "reward_app")) {
            assertEquals(t, listOf(listOf("1")), migrated.rows("SELECT COUNT(*) FROM $t"))
        }

        // The schedule table starts empty, defaults to enabled, and goes with its profile.
        assertEquals(listOf(listOf("0")), migrated.rows("SELECT COUNT(*) FROM profile_schedule"))
        migrated.execSQL("PRAGMA foreign_keys = ON")
        migrated.execSQL("INSERT INTO profile_schedule (id, profileId, days, startMinute, endMinute) VALUES (1, 2, 31, 540, 1020)")
        assertEquals(listOf(listOf("2", "31", "540", "1020", "1")), migrated.rows("SELECT profileId, days, startMinute, endMinute, enabled FROM profile_schedule"))
        migrated.execSQL("DELETE FROM firewall_profile WHERE id = 2")
        assertEquals(listOf(listOf("0")), migrated.rows("SELECT COUNT(*) FROM profile_schedule"))
    }

    /** M6: flow_event gains a nullable domain; every M5 row, schedules included, is kept. */
    @Test fun version5RowsSurviveVersion6() {
        helper.createDatabase(db, 5).apply {
            insertM2Rows()
            execSQL("INSERT INTO profile_schedule (id, profileId, days, startMinute, endMinute, enabled) VALUES (1, 2, 31, 540, 1020, 1)")
            execSQL("UPDATE blocklist SET etag = 'W/\"x\"', checkedAt = 9 WHERE id = 1")
            close()
        }
        val migrated = helper.runMigrationsAndValidate(db, 6, true)
        assertEquals(listOf(listOf("10123", "443", "BLOCKED_BY_RULE", null)), migrated.rows("SELECT uid, remotePort, verdict, domain FROM flow_event"))
        assertEquals(listOf(listOf("2", "31", "540")), migrated.rows("SELECT profileId, days, startMinute FROM profile_schedule"))
        assertEquals(listOf(listOf("W/\"x\"", "9")), migrated.rows("SELECT etag, checkedAt FROM blocklist WHERE id = 1"))
        assertEquals(listOf(listOf("2")), migrated.rows("SELECT COUNT(*) FROM app_rule"))
    }

    @Test fun version1MigratesToVersion6InOneRun() {
        helper.createDatabase(db, 1).apply {
            execSQL("INSERT INTO event (id, time, domain, type, outcome) VALUES (1, 100, 'ads.example', 1, 'BLOCKED')")
            close()
        }
        val migrated = helper.runMigrationsAndValidate(db, 6, true)
        assertEquals(listOf(listOf("ads.example")), migrated.rows("SELECT domain FROM event"))
    }

    @Test fun version6RowsSurviveVersion7() {
        helper.createDatabase(db, 6).apply {
            insertM2Rows()
            execSQL("INSERT INTO profile_schedule (id, profileId, days, startMinute, endMinute, enabled) VALUES (1, 2, 31, 540, 1020, 1)")
            close()
        }
        val migrated = helper.runMigrationsAndValidate(db, 7, true)
        assertEquals(listOf(listOf("2", "31")), migrated.rows("SELECT profileId, days FROM profile_schedule"))
        assertEquals(listOf(listOf("2")), migrated.rows("SELECT COUNT(*) FROM app_rule"))
        assertEquals(listOf(listOf("0")), migrated.rows("SELECT COUNT(*) FROM automation_rule"))
        migrated.execSQL("INSERT INTO automation_rule (condition, profileId, enabled) VALUES ('SCREEN_OFF', 2, 1)")
        assertEquals(listOf(listOf("SCREEN_OFF", "2", "1")), migrated.rows("SELECT condition, profileId, enabled FROM automation_rule"))
    }

    @Test fun version1MigratesToVersion5InOneRun() {
        helper.createDatabase(db, 1).apply {
            execSQL("INSERT INTO event (id, time, domain, type, outcome) VALUES (1, 100, 'ads.example', 1, 'BLOCKED')")
            execSQL("INSERT INTO blocklist (id, name, url, enabled, domains, updatedAt) VALUES (1, 'StevenBlack hosts', 'https://x', 1, 5, 7)")
            close()
        }
        val migrated = helper.runMigrationsAndValidate(db, 5, true)
        assertEquals(listOf(listOf("ads.example", null)), migrated.rows("SELECT domain, category FROM event"))
        assertEquals(listOf(listOf("1", "GENERAL", "5", "0")), migrated.rows("SELECT id, category, domains, checkedAt FROM blocklist"))
        assertEquals(listOf(listOf("1", "Default", "CUSTOM")), migrated.rows("SELECT id, name, template FROM firewall_profile"))
    }

    @Test fun version1MigratesToVersion3InOneRun() {
        helper.createDatabase(db, 1).apply {
            execSQL("INSERT INTO event (id, time, domain, type, outcome) VALUES (1, 100, 'ads.example', 1, 'BLOCKED')")
            execSQL("INSERT INTO blocklist (id, name, url, enabled, domains, updatedAt) VALUES (1, 'StevenBlack hosts', 'https://x', 1, 5, 7)")
            close()
        }
        val migrated = helper.runMigrationsAndValidate(db, 3, true)
        assertEquals(listOf(listOf("ads.example", null)), migrated.rows("SELECT domain, category FROM event"))
        assertEquals(listOf(listOf("1", "GENERAL")), migrated.rows("SELECT id, category FROM blocklist"))
        assertEquals(listOf(listOf("1", "Default", "CUSTOM")), migrated.rows("SELECT id, name, template FROM firewall_profile"))
    }

    @Test fun freshInstallHasDefaultProfileAndBlocklist() = runTest {
        val context = instrumentation.targetContext
        context.deleteDatabase(db)
        val fresh = Room.databaseBuilder(context, AdZeroDatabase::class.java, db).addCallback(DefaultBlocklist).build()
        try {
            assertEquals(listOf(1L), fresh.firewall().profiles().first().map { it.id })
            assertEquals(listOf(DefaultBlocklist.ID), fresh.blocklists().all().first().map { it.id })
        } finally {
            fresh.close()
            context.deleteDatabase(db)
        }
    }
}
