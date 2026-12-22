package app.adzero.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.adzero.engine.DeviceState
import app.adzero.engine.FirewallPolicy
import app.adzero.engine.FlowVerdict
import app.adzero.engine.Mask
import app.adzero.engine.NetworkKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class FirewallRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val wifi = DeviceState(NetworkKind.WIFI, roaming = false, interactive = true)
    private val mobile = DeviceState(NetworkKind.MOBILE, roaming = false, interactive = true)

    private fun pkg(name: String, uid: Int) = InstalledPackage(name, uid, name.uppercase(), system = false)

    private fun rule(name: String, mask: Int, profile: Long = 1) = AppRule.of(profile, name, mask, 0)

    // --- pure compilation ---

    @Test fun packageRuleBecomesUidMask() {
        val groups = groupsOf(listOf(pkg("a", 10_001), pkg("b", 10_002)), listOf(rule("a", Mask.MOBILE)))
        val policy = policyOf(groups, FirewallProfile(1, "Default"), Settings(firewallEnabled = true))
        assertEquals(FlowVerdict.BLOCKED_BY_RULE, policy.decide(10_001, mobile))
        assertEquals(FlowVerdict.ALLOWED, policy.decide(10_001, wifi))
        assertEquals(FlowVerdict.ALLOWED, policy.decide(10_002, mobile))
    }

    @Test fun sharedUidTakesUnionAndFlagsConflict() {
        val groups = groupsOf(
            listOf(pkg("s1", 10_050), pkg("s2", 10_050)),
            listOf(rule("s1", Mask.WIFI), rule("s2", Mask.MOBILE)),
        )
        val group = groups.single()
        assertEquals(Mask.WIFI or Mask.MOBILE, group.mask)
        assertTrue(group.conflicting)
        assertTrue(group.shared)
    }

    @Test fun sharedUidWithOneRuledPackageConflicts() {
        val group = groupsOf(listOf(pkg("s1", 10_050), pkg("s2", 10_050)), listOf(rule("s1", Mask.WIFI))).single()
        assertEquals(Mask.WIFI, group.mask)
        assertTrue(group.conflicting)
    }

    @Test fun groupsAreSortedByLabel() {
        val groups = groupsOf(listOf(pkg("zed", 10_003), pkg("alpha", 10_001), pkg("mid", 10_002)), emptyList())
        assertEquals(listOf("alpha", "mid", "zed"), groups.map { it.packages.single().packageName })
        assertEquals(null, groups.first().mask)
    }

    @Test fun reinstallWithNewUidMovesRule() {
        val rules = listOf(rule("x", Mask.ALL_NETWORKS))
        val before = policyOf(groupsOf(listOf(pkg("x", 10_200)), rules), FirewallProfile(1, "Default"), Settings(firewallEnabled = true))
        val after = policyOf(groupsOf(listOf(pkg("x", 10_300)), rules), FirewallProfile(1, "Default"), Settings(firewallEnabled = true))
        assertEquals(FlowVerdict.BLOCKED_BY_RULE, before.decide(10_200, wifi))
        assertEquals(FlowVerdict.BLOCKED_BY_RULE, after.decide(10_300, wifi))
        assertEquals(FlowVerdict.ALLOWED, after.decide(10_200, wifi))
    }

    @Test fun reusedUidGetsUnruledDefault() {
        // X (10200, blocked) was removed; Y reuses 10200 without a rule.
        val groups = groupsOf(listOf(pkg("y", 10_200)), listOf(rule("x", Mask.ALL_NETWORKS)))
        val policy = policyOf(groups, FirewallProfile(1, "Default", blockUnruled = Mask.MOBILE), Settings(firewallEnabled = true))
        assertEquals(FlowVerdict.ALLOWED, policy.decide(10_200, wifi))
        assertEquals(FlowVerdict.BLOCKED_BY_DEFAULT, policy.decide(10_200, mobile))
    }

    @Test fun unknownUidFollowsSetting() {
        val profile = FirewallProfile(1, "Default")
        assertEquals(FlowVerdict.ALLOWED_UNKNOWN, policyOf(emptyList(), profile, Settings(firewallEnabled = true)).decide(-1, wifi))
        assertEquals(
            FlowVerdict.BLOCKED_UNKNOWN,
            policyOf(emptyList(), profile, Settings(firewallEnabled = true, blockUnknownTraffic = true)).decide(-1, wifi),
        )
    }

    @Test fun firewallOffIsOpen() {
        val groups = groupsOf(listOf(pkg("a", 10_001)), listOf(rule("a", Mask.ALL_NETWORKS)))
        assertSame(FirewallPolicy.OPEN, policyOf(groups, FirewallProfile(1, "Default"), Settings(firewallEnabled = false)))
    }

    // --- repository over a fake DAO and a real DataStore ---

    private fun TestScope.repo(packages: List<InstalledPackage>, dao: FakeFirewallDao = FakeFirewallDao()): Triple<FirewallRepository, FakeFirewallDao, SettingsRepository> {
        val settings = SettingsRepository(PreferenceDataStoreFactory.create { tmp.root.resolve("s.preferences_pb") })
        val apps = InstalledApps({ packages }, backgroundScope)
        runCurrent()
        return Triple(FirewallRepository(dao, apps, settings), dao, settings)
    }

    @Test fun setRuleWritesEveryPackageOfTheGroupAndClearRuleRemovesIt() = runTest {
        val (repo, dao) = repo(listOf(pkg("s1", 10_050), pkg("s2", 10_050), pkg("other", 10_051)))
        repo.setRule(10_050, Mask.WIFI)
        assertEquals(mapOf("s1" to Mask.WIFI, "s2" to Mask.WIFI), dao.rules.value.associate { it.packageName to it.mask })

        repo.clearRule(10_050)
        assertEquals(emptyList<AppRule>(), dao.rules.value)
    }

    @Test fun maskZeroIsAnExplicitAllowThatBeatsABlockingDefault() = runTest {
        val (repo, _, settings) = repo(listOf(pkg("allowed", 10_060), pkg("unruled", 10_061)))
        settings.setFirewallEnabled(true)
        repo.setUnruledDefault(Mask.ALL_NETWORKS)
        repo.setRule(10_060, 0)
        val policy = repo.policy.first { it.decide(10_061, wifi).blocked }
        assertEquals(FlowVerdict.ALLOWED, policy.decide(10_060, wifi))
        assertEquals(FlowVerdict.BLOCKED_BY_DEFAULT, policy.decide(10_061, wifi))
        assertEquals(0, repo.groups.first().first { it.uid == 10_060 }.mask)
    }

    @Test fun orphanRulesAreKeptAndListed() = runTest {
        val dao = FakeFirewallDao().apply { rules.value = listOf(rule("gone", Mask.ALL_NETWORKS), rule("a", Mask.WIFI)) }
        val (repo) = repo(listOf(pkg("a", 10_001)), dao)
        assertEquals(listOf("gone"), repo.orphans.first().map { it.packageName })
        assertEquals(listOf(10_001), repo.groups.first().map { it.uid })

        repo.removeUninstalled("gone")
        assertEquals(listOf("a"), dao.rules.value.map { it.packageName })
    }

    @Test fun missingActiveProfileFallsBackToProfile1() = runTest {
        val dao = FakeFirewallDao().apply { profiles.value = listOf(FirewallProfile(1, "Default", blockUnruled = Mask.WIFI)) }
        val (repo, _, settings) = repo(listOf(pkg("a", 10_001)), dao)
        settings.setFirewallEnabled(true)
        settings.setActiveProfileId(42)
        assertEquals(1L, repo.activeProfile.first().id)
        assertEquals(FlowVerdict.BLOCKED_BY_DEFAULT, repo.policy.first().decide(10_001, wifi))
    }

    @Test fun switchingProfileEmitsExactlyOneNewPolicy() = runTest {
        val dao = FakeFirewallDao().apply {
            profiles.value = listOf(FirewallProfile(1, "Default"), FirewallProfile(2, "Strict", blockUnruled = Mask.ALL_NETWORKS))
            rules.value = listOf(rule("a", Mask.WIFI, profile = 1), rule("a", 0, profile = 2))
        }
        val (repo, _, settings) = repo(listOf(pkg("a", 10_001), pkg("b", 10_002)), dao)
        settings.setFirewallEnabled(true)
        val seen = java.util.concurrent.CopyOnWriteArrayList<FirewallPolicy>()
        backgroundScope.launch(Dispatchers.Default) { repo.policy.collect { seen += it } }
        settle { seen.size == 1 }

        settings.setActiveProfileId(2)
        settle { seen.size >= 2 }
        withContext(Dispatchers.Default) { delay(500) } // room for a stray intermediate policy

        assertEquals(2, seen.size)
        // Profile 2 as a whole: its explicit allow for a and its blocking default for b. No mix of the two profiles.
        assertEquals(FlowVerdict.ALLOWED, seen.last().decide(10_001, wifi))
        assertEquals(FlowVerdict.BLOCKED_BY_DEFAULT, seen.last().decide(10_002, wifi))
        settings.setThemeMode(ThemeMode.DARK) // unrelated settings make no policy
        withContext(Dispatchers.Default) { delay(300) }
        assertEquals(2, seen.size)
    }

    private suspend fun settle(done: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(5_000) { while (!done()) delay(10) }
    }

    @Test fun policyIsOpenUntilFirewallEnabled() = runTest {
        val dao = FakeFirewallDao().apply { rules.value = listOf(rule("a", Mask.ALL_NETWORKS)) }
        val (repo, _, settings) = repo(listOf(pkg("a", 10_001)), dao)
        assertSame(FirewallPolicy.OPEN, repo.policy.first())
        settings.setFirewallEnabled(true)
        assertEquals(FlowVerdict.BLOCKED_BY_RULE, repo.policy.first().decide(10_001, wifi))
    }

    @Test fun setUnruledDefaultWritesActiveProfile() = runTest {
        val (repo, dao) = repo(listOf(pkg("a", 10_001)))
        repo.setUnruledDefault(Mask.MOBILE)
        assertEquals(Mask.MOBILE, dao.profiles.value.single().blockUnruled)
    }

    @Test fun profileScopedEditsLeaveTheActiveProfileAndItsPolicyAlone() = runTest {
        val dao = FakeFirewallDao().apply {
            profiles.value = listOf(FirewallProfile(1, "Default"), FirewallProfile(2, "Work"))
            rules.value = listOf(rule("gone", Mask.WIFI, profile = 2))
        }
        val (repo, _, settings) = repo(listOf(pkg("a", 10_001)), dao)
        settings.setFirewallEnabled(true)
        repo.setRule(10_001, Mask.ALL_NETWORKS, profileId = 2)
        repo.setUnruledDefault(Mask.MOBILE, profileId = 2)

        assertEquals(Mask.ALL_NETWORKS, repo.groupsIn(2).first().single().mask)
        assertEquals(listOf("gone"), repo.orphansIn(2).first().map { it.packageName })
        assertEquals(Mask.MOBILE, repo.unruledIn(2).first())
        // Profile 1 is active and untouched.
        assertEquals(null, repo.groups.first().single().mask)
        assertEquals(0, dao.profiles.value.first { it.id == 1L }.blockUnruled)
        assertEquals(FlowVerdict.ALLOWED, repo.policy.first().decide(10_001, wifi))

        repo.clearRule(10_001, profileId = 2)
        assertEquals(null, repo.groupsIn(2).first().single().mask)
    }

    @Test fun installedAppsRefreshReplacesTheList() = runTest {
        var list = listOf(pkg("a", 10_001))
        val apps = InstalledApps({ list }, backgroundScope)
        runCurrent()
        assertEquals(listOf("a"), apps.packages.value.map { it.packageName })
        list = listOf(pkg("b", 10_002))
        apps.refresh()
        runCurrent()
        assertEquals(listOf("b"), apps.packages.value.map { it.packageName })
    }
}

/** In-memory [FirewallDao] for one profile set; JVM tests cannot open Room. */
private class FakeFirewallDao : FirewallDao {
    val profiles = MutableStateFlow(listOf(FirewallProfile(1, "Default")))
    val rules = MutableStateFlow(emptyList<AppRule>())

    override fun profiles(): Flow<List<FirewallProfile>> = profiles
    override fun rules(profileId: Long): Flow<List<AppRule>> = rules.map { all -> all.filter { it.profileId == profileId } }
    override suspend fun put(rules: List<AppRule>) {
        val keys = rules.map { it.profileId to it.packageName }.toSet()
        this.rules.value = this.rules.value.filter { (it.profileId to it.packageName) !in keys } + rules
    }
    override suspend fun clear(profileId: Long, packages: List<String>) {
        rules.value = rules.value.filterNot { it.profileId == profileId && it.packageName in packages }
    }
    override suspend fun forget(packageName: String) {
        rules.value = rules.value.filterNot { it.packageName == packageName }
    }
    override suspend fun setUnruledDefault(profileId: Long, mask: Int) {
        profiles.value = profiles.value.map { if (it.id == profileId) it.copy(blockUnruled = mask) else it }
    }
    override suspend fun insert(profile: FirewallProfile): Long = error("unused")
    override suspend fun delete(id: Long) = error("unused")
}
