package app.adzero.data

import app.adzero.engine.AdActivityState
import app.adzero.engine.AdFinding
import app.adzero.engine.AdLookup
import app.adzero.engine.Asker
import app.adzero.engine.Category
import app.adzero.engine.Confidence
import app.adzero.engine.DnsEvent
import app.adzero.engine.DomainKey
import app.adzero.engine.Outcome
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdActivityTest {
    private val base = 1_797_000_000_000L
    private val dao = FakeRewardDao()
    private val settings = memorySettings()
    private val appSettings = RewardAppSettings(dao)
    private val offered = mutableListOf<List<AdLookup>>()
    /** What the stand-in classifier returns for each batch, in order. */
    private val script = ArrayDeque<List<AdActivityState>>()
    private var classifiers = 0

    private fun TestScope.activity(): AdActivity {
        val apps = InstalledApps({ listOf(InstalledPackage("a.app", 10_001, "A", false), InstalledPackage("b.app", 10_002, "B", false)) }, backgroundScope)
        runCurrent()
        return AdActivity(dao, settings, apps, appSettings, { classifiers++; { lookups, _ -> offered += lookups; script.removeFirstOrNull().orEmpty() } }, { base + testScheduler.currentTime })
            .also { a -> backgroundScope.launch { a.writeQueued() } }
    }

    private fun event(domain: String = "ads.example", asker: Asker? = Asker(10_001), outcome: Outcome = Outcome.BLOCKED_BY_LIST) =
        DnsEvent(domain, 1, outcome, Category.ADS, asker)

    private fun state(key: Long, uid: Int = 10_001, startedAt: Long = base, blocked: Int = 1, closed: Boolean = false) = AdActivityState(
        key, uid, startedAt, startedAt + 1_000, setOf("lab", "applovin"), mapOf(DomainKey("ads.example", true, "lab") to blocked),
        blocked, 0, AdFinding.NOT_LOADED_PROBABLY, Confidence.HIGH, closed,
    )

    /** Records one lookup and lets one 2 s batch run. */
    private fun TestScope.batch(a: AdActivity, vararg states: AdActivityState) {
        script += states.toList()
        a.record(event())
        advanceTimeBy(2_001)
        runCurrent()
    }

    @Test fun clearForgetsOpenSessionsSoNoneComesBackWithOldCounts() = runTest {
        val a = activity()
        batch(a, state(7, blocked = 5))
        assertEquals(1, classifiers)
        a.clear()
        assertEquals("a fresh classifier, without the open session", 2, classifiers)
        assertEquals(0, dao.sessions(0).first().size)
        advanceTimeBy(1)
        batch(a, state(1, blocked = 1))
        assertEquals(listOf(1), dao.sessions(0).first().map { it.blocked })
    }

    @Test fun lookupsQueuedBeforeClearAreDropped() = runTest {
        val a = activity()
        a.record(event("old.example"))
        a.clear()
        advanceTimeBy(1)
        a.record(event("new.example"))
        advanceTimeBy(2_001)
        runCurrent()
        assertEquals(listOf("new.example"), offered.flatten().map { it.domain })
    }

    @Test fun aBatchWaits2sAndReadsTheUidThen() = runTest {
        val a = activity()
        val late = Asker()
        a.record(event("a.example", late))
        a.record(event("b.example", asker = null))
        a.record(event("c.example", outcome = Outcome.FAILED)) // no answer from AdZero, so not offered
        late.uid = 10_002 // known only after the answer, as in DNS-only mode
        advanceTimeBy(1_999)
        assertEquals(0, offered.size)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf("a.example" to 10_002, "b.example" to DomainStat.NO_UID), offered.flatten().map { it.domain to it.uid })
    }

    @Test fun aSessionIsInsertedThenUpdatedByKeyAndANewOneAfterItCloses() = runTest {
        val a = activity()
        batch(a, state(7))
        val first = dao.sessions.value.single()
        assertEquals(AdSession(first.id, 10_001, "a.app", base, base + 1_000, "applovin,lab", 1, 0, AdFinding.NOT_LOADED_PROBABLY, Confidence.HIGH), first)

        batch(a, state(7, blocked = 3, closed = true))
        assertEquals(listOf(first.copy(blocked = 3)), dao.sessions.value)
        assertEquals(listOf(AdSessionDomain(first.id, "ads.example", true, 3, "lab")), dao.sessionDomains.value) // absolute, not added

        batch(a, state(7)) // the classifier reuses a closed key: a new session
        assertEquals(2, dao.sessions.value.size)
    }

    @Test fun anUpdateAfterClearInsertsAgain() = runTest {
        val a = activity()
        batch(a, state(7))
        dao.clearSessions()
        batch(a, state(7, blocked = 2))
        assertEquals(listOf(2), dao.sessions.value.map { it.blocked })
        assertEquals(1, dao.sessionDomains.value.size)
    }

    @Test fun logActivityOffClassifiesAndWritesNothing() = runTest {
        settings.setLogActivity(false)
        val a = activity()
        batch(a, state(7))
        assertEquals(0, offered.size)
        assertEquals(emptyList<AdSession>(), dao.sessions.value)
    }

    @Test fun monitorOffStoresNothingForThatPackageOnly() = runTest {
        appSettings.setMonitor("b.app", false)
        val a = activity()
        batch(a, state(1, uid = 10_001), state(2, uid = 10_002), state(3, uid = DomainStat.NO_UID))
        assertEquals(mapOf(10_001 to "a.app", DomainStat.NO_UID to null), dao.sessions.value.associate { it.uid to it.packageName })
    }

    @Test fun retentionKeeps30DaysAndAtMost5000Sessions() = runTest {
        val a = activity()
        val day = TimeUnit.DAYS.toMillis(1)
        batch(a, state(1, startedAt = base - 31 * day), state(2, startedAt = base - 29 * day))
        assertEquals(listOf(base - 29 * day), dao.sessions.value.map { it.startedAt })

        batch(a, *Array(AdActivity.MAX_SESSIONS) { state(100L + it, startedAt = base + it) })
        assertEquals(AdActivity.MAX_SESSIONS, dao.sessions.value.size)
        assertTrue(dao.sessions.value.none { it.startedAt == base - 29 * day }) // the oldest went first
    }
}
