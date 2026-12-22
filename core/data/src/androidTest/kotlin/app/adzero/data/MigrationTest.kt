package app.adzero.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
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
