package app.adzero.data

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AllowanceRepositoryTest {
    private val base = 1_797_000_000_000L
    private val minute = 60_000L
    private val dao = FakeRewardDao()
    private var packages = listOf(InstalledPackage("a.app", 10_001, "A", false), InstalledPackage("b.app", 10_002, "B", false))
    private lateinit var apps: InstalledApps

    /** The repository on virtual time, and every list [AllowanceRepository.active] emits. */
    private fun TestScope.repo(): Pair<AllowanceRepository, List<List<ActiveAllowance>>> {
        apps = InstalledApps({ packages }, backgroundScope)
        runCurrent()
        val repo = AllowanceRepository(dao, apps) { base + testScheduler.currentTime }
        val seen = mutableListOf<List<ActiveAllowance>>()
        backgroundScope.launch { repo.active.toList(seen) }
        runCurrent()
        return repo to seen
    }

    @Test fun anAllowanceEndsOnTimeAndItsRowIsDeleted() = runTest {
        val (repo, seen) = repo()
        repo.allow("a.app", 15)
        repo.allow("b.app", 5)
        runCurrent()
        assertEquals(listOf(ActiveAllowance("b.app", 10_002, base + 5 * minute), ActiveAllowance("a.app", 10_001, base + 15 * minute)), seen.last())

        advanceTimeBy(5 * minute - 1)
        assertEquals(2, seen.last().size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("a.app"), seen.last().map { it.packageName })
        assertEquals(listOf("a.app"), dao.allowanceRows.value.map { it.packageName })

        advanceTimeBy(10 * minute)
        runCurrent()
        assertEquals(emptyList<ActiveAllowance>(), seen.last())
        assertEquals(emptyList<AdAllowance>(), dao.allowanceRows.value)
        assertEquals(4, seen.size) // empty, two, one, empty: one wake per end, no polling
    }

    @Test fun allowAgainExtendsAndRevokeEnds() = runTest {
        val (repo, seen) = repo()
        repo.allow("a.app", 5)
        advanceTimeBy(4 * minute)
        repo.allow("a.app", 60)
        runCurrent()
        assertEquals(listOf(base + 64 * minute), seen.last().map { it.until })
        repo.revoke("a.app")
        runCurrent()
        assertEquals(emptyList<ActiveAllowance>(), seen.last())
    }

    @Test fun rowsThatEndedWhileStoppedAreDeletedOnStart() = runTest {
        dao.upsertAllowance(AdAllowance("a.app", base - 1, base - 15 * minute))
        dao.upsertAllowance(AdAllowance("b.app", base + minute, base))
        val (_, seen) = repo()
        assertEquals(listOf("b.app"), seen.last().map { it.packageName })
        assertEquals(listOf("b.app"), dao.allowanceRows.value.map { it.packageName })
    }

    @Test fun theUidFollowsAReinstall() = runTest {
        val (repo, seen) = repo()
        repo.allow("a.app", 15)
        runCurrent()
        assertEquals(10_001, seen.last().single().uid)

        packages = packages.drop(1) // uninstalled: the allowance stays, with no UID to apply to
        apps.refresh()
        runCurrent()
        assertEquals(null, seen.last().single().uid)

        packages = packages + InstalledPackage("a.app", 10_077, "A", false) // reinstalled under a new UID
        apps.refresh()
        runCurrent()
        assertEquals(ActiveAllowance("a.app", 10_077, base + 15 * minute), seen.last().single())
    }
}
