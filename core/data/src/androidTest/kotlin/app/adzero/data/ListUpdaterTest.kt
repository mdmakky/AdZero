package app.adzero.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.adzero.engine.Category
import app.adzero.engine.Outcome
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** U1–U4 and U8 (docs/m5/test-plan.md), against MockWebServer on the device. */
@RunWith(AndroidJUnit4::class)
class ListUpdaterTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, AdZeroDatabase::class.java).addCallback(DefaultBlocklist).build()
    private val dir = File(context.cacheDir, "updater-test-${System.nanoTime()}").apply { mkdirs() }
    private val lists = File(context.filesDir, "blocklists")
    private val server = MockWebServer().apply { start() }

    @After fun close() {
        server.close()
        db.close()
        dir.deleteRecursively()
        lists.listFiles()?.filter { it.name != "${DefaultBlocklist.ID}.txt" }?.forEach { it.delete() }
    }

    private suspend fun TestScope.repo(): FilterRepository {
        val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(dir, "s.preferences_pb") })
        val firewall = FirewallRepository(db.firewall(), InstalledApps({ emptyList() }, backgroundScope), settings)
        val filters = FilterRepository(context, db.rules(), db.blocklists(), ProfileRepository(db.profiles(), firewall, settings, ScheduleRepository(db.schedules(), settings)))
        // The bundled default would compile 92k domains and its URL is a real host; keep it out of every test.
        filters.setEnabled(DefaultBlocklist.ID, false)
        return filters
    }

    private fun hosts(vararg domains: String) = domains.joinToString("") { "0.0.0.0 $it\n" }

    private fun sha256(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** A list in use with [content], as an earlier update left it. */
    private suspend fun installed(content: String, domains: Int, etag: String? = null, sha256: String? = null): Long {
        val id = db.blocklists().insert(
            Blocklist(name = "Test", url = server.url("/list").toString(), enabled = true, domains = domains, updatedAt = 1_000, category = Category.ADS, etag = etag, sha256 = sha256),
        )
        lists.mkdirs()
        File(lists, "$id.txt").writeText(content)
        return id
    }

    private suspend fun FilterRepository.row(id: Long) = blocklists.first().single { it.id == id }

    private suspend fun FilterRepository.failsWith(error: ImportError, block: suspend FilterRepository.() -> Unit) {
        try {
            block()
            fail("expected $error")
        } catch (e: ImportException) {
            assertEquals(error, e.error)
        }
    }

    @Test fun notModifiedOnlyRecordsTheCheck() = runTest {
        val filters = repo()
        val id = installed(hosts("a.example", "b.example"), 2, etag = "\"v1\"")
        filters.filter.first { it.decide("a.example").outcome.blocked }
        val compiles = filters.compiles.get()
        server.enqueue(MockResponse.Builder().code(304).build())

        filters.update(id)

        assertEquals("\"v1\"", server.takeRequest().headers["If-None-Match"])
        val row = filters.row(id)
        assertTrue(row.checkedAt > 0)
        assertNull(row.lastError)
        assertEquals(1_000L, row.updatedAt)
        filters.filter.first()
        assertEquals(compiles, filters.compiles.get())
    }

    @Test fun sameContentWithoutValidatorsCompilesNothing() = runTest {
        val filters = repo()
        val content = hosts("a.example", "b.example")
        val id = installed(content, 2, sha256 = sha256(content))
        filters.filter.first { it.decide("a.example").outcome.blocked }
        val compiles = filters.compiles.get()
        server.enqueue(MockResponse.Builder().body(content).addHeader("ETag", "\"v2\"").build())

        filters.update(id)

        assertNull(server.takeRequest().headers["If-None-Match"])
        val row = filters.row(id)
        assertTrue(row.checkedAt > 0)
        assertEquals("\"v2\"", row.etag) // kept, so the next check can get a 304
        assertEquals(1_000L, row.updatedAt)
        filters.filter.first()
        assertEquals(compiles, filters.compiles.get())
        assertEquals(listOf("$id.txt"), lists.list()!!.filter { it != "${DefaultBlocklist.ID}.txt" }) // no temp file left
    }

    @Test fun aChangedListIsInstalledWithItsValidators() = runTest {
        val filters = repo()
        val id = installed(hosts("a.example", "b.example"), 2)
        filters.filter.first { it.decide("a.example").outcome.blocked }
        val compiles = filters.compiles.get()
        val content = hosts("a.example", "c.example", "d.example")
        server.enqueue(MockResponse.Builder().body(content).setHeader("ETag", "\"v2\"").setHeader("Last-Modified", "Wed, 23 Dec 2026 10:00:00 GMT").build())

        filters.update(id)

        val row = filters.row(id)
        assertEquals(3, row.domains)
        assertEquals("\"v2\"", row.etag)
        assertEquals("Wed, 23 Dec 2026 10:00:00 GMT", row.lastModified)
        assertEquals(sha256(content), row.sha256)
        assertEquals(row.updatedAt, row.checkedAt)
        assertNull(row.lastError)
        val filter = filters.filter.first { it.decide("c.example").outcome.blocked }
        assertEquals(Outcome.ALLOWED, filter.decide("b.example").outcome)
        assertEquals(compiles + 1, filters.compiles.get())
    }

    /** U1: the device run with the server returning 500, and the other failures. */
    @Test fun aFailedUpdateKeepsTheListAndTheFilter() = runTest {
        val filters = repo()
        val content = hosts("a.example", "b.example")
        val id = installed(content, 2)
        filters.filter.first { it.decide("a.example").outcome.blocked }
        val compiles = filters.compiles.get()

        server.enqueue(MockResponse.Builder().code(500).body(hosts("x.example")).build())
        filters.failsWith(ImportError.DOWNLOAD_FAILED) { update(id) }
        assertEquals(ImportError.DOWNLOAD_FAILED.name, filters.row(id).lastError)

        server.enqueue(MockResponse.Builder().body("# a portal page, no domains\n").build())
        filters.failsWith(ImportError.NO_DOMAINS) { update(id) }
        assertEquals(ImportError.NO_DOMAINS.name, filters.row(id).lastError)

        val row = filters.row(id)
        assertTrue(row.checkedAt > 0)
        assertEquals(1_000L, row.updatedAt)
        assertEquals(2, row.domains)
        assertEquals(content, File(lists, "$id.txt").readText())
        val filter = filters.filter.first()
        assertEquals(Outcome.BLOCKED_BY_LIST, filter.decide("b.example").outcome)
        assertEquals(Outcome.ALLOWED, filter.decide("x.example").outcome)
        assertEquals(compiles, filters.compiles.get())
    }

    /** D4: a list that lost over half its domains is refused, by the job too, until the user accepts it. */
    @Test fun aShrunkenListIsRefusedUntilTheUserAcceptsIt() = runTest {
        val filters = repo()
        val id = installed(hosts("a.example", "b.example", "c.example", "d.example", "e.example"), 5)
        val smaller = hosts("a.example", "b.example") // 2 of 5: under half
        server.enqueue(MockResponse.Builder().body(smaller).build())
        filters.failsWith(ImportError.SHRANK) { update(id) }
        server.enqueue(MockResponse.Builder().body(smaller).build())
        assertEquals(1, ListUpdater(filters).updateAll())

        val refused = filters.row(id)
        assertEquals(ImportError.SHRANK.name, refused.lastError)
        assertEquals(5, refused.domains)
        assertEquals(Outcome.BLOCKED_BY_LIST, filters.filter.first().decide("e.example").outcome)

        server.enqueue(MockResponse.Builder().body(smaller).build())
        filters.update(id, acceptSmaller = true)
        val accepted = filters.row(id)
        assertEquals(2, accepted.domains)
        assertNull(accepted.lastError)
        filters.filter.first { it.decide("e.example").outcome == Outcome.ALLOWED }
    }

    @Test fun exactlyHalfIsAccepted() = runTest {
        val filters = repo()
        val id = installed(hosts("a.example", "b.example", "c.example", "d.example"), 4)
        server.enqueue(MockResponse.Builder().body(hosts("a.example", "b.example")).build())
        filters.update(id)
        assertEquals(2, filters.row(id).domains)
    }

    /** U8: the job and the button never update at the same time. */
    @Test fun updatesNeverOverlap() = runTest {
        val filters = repo()
        val ids = List(3) { installed(hosts("a$it.example"), 1) }
        val active = AtomicInteger()
        val most = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                most.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                Thread.sleep(200)
                active.decrementAndGet()
                return MockResponse.Builder().body(hosts("new.example", "n${most.get()}.example")).build()
            }
        }

        (ids.map { id -> async { filters.update(id) } } + async { ListUpdater(filters).updateAll() }).awaitAll()

        assertEquals(6, server.requestCount)
        assertEquals(1, most.get())
    }

    @Test fun theJobPassSkipsDisabledListsAndFiles() = runTest {
        val filters = repo()
        val off = installed(hosts("a.example"), 1)
        filters.setEnabled(off, false)
        filters.addFromFile(android.net.Uri.fromFile(File(dir, "f.txt").apply { writeText("f.example\n") }))
        assertEquals(0, ListUpdater(filters).updateAll())
        assertEquals(0, server.requestCount)
    }
}
