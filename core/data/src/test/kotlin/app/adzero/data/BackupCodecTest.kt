package app.adzero.data

import app.adzero.engine.Category
import app.adzero.engine.DnsProvider
import app.adzero.engine.Mask
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BackupCodecTest {
    @Test fun writesExactlyTheBackupSections() {
        val json = JSONObject(BackupCodec.write(SAMPLE))
        assertEquals(
            setOf(
                "format", "version", "createdAt", "app", "settings", "rules", "lists", "profiles", "appRules",
                "domainRules", "rewardApps", "schedules",
            ),
            json.keys().asSequence().toSet(),
        )
        assertEquals(BackupCodec.FORMAT, json.getString("format"))
        assertEquals(Backup.FORMAT_VERSION, json.getInt("version"))
        assertEquals(JSONObject.NULL, json.getJSONArray("lists").getJSONObject(1).get("url"))
    }

    /** D9 and B5: device state, logs, statistics, ad sessions and allowances have no place in the file. */
    @Test fun neverWritesExcludedData() {
        val text = BackupCodec.write(SAMPLE).lowercase()
        for (word in listOf("onboarding", "protection", "manualprofile", "event", "flow", "stat", "session", "allowance", "uid")) {
            assertFalse("\"$word\" in the file", word in text)
        }
    }

    companion object {
        val SAMPLE = Backup(
            createdAt = 1_797_552_000_000L,
            appVersion = "0.5.0",
            settings = BackupSettings(
                themeMode = ThemeMode.DARK,
                dnsProvider = DnsProvider.QUAD9,
                logActivity = false,
                firewallEnabled = true,
                blockUnknownTraffic = true,
                activeProfileId = 2,
                autoUpdate = true,
                updateIntervalHours = 24,
                updateUnmeteredOnly = false,
            ),
            rules = listOf(Rule("ads.example", false), Rule("ok.example", true)),
            lists = listOf(
                BackupList("StevenBlack hosts", "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts", true, Category.GENERAL, true),
                BackupList("my-list.txt", null, true, Category.TRACKERS, false),
                BackupList("HaGeZi Light", "https://example.org/light.txt", false, Category.ADS, false),
            ),
            profiles = listOf(
                FirewallProfile(1, "Default"),
                FirewallProfile(2, "Work", Mask.MOBILE, ProfileTemplate.WORK, 1_797_000_000_000L),
            ),
            appRules = listOf(
                AppRule.of(1, "com.example.game", Mask.ALL_NETWORKS, 5),
                AppRule.of(2, "com.example.chat", Mask.SCREEN_OFF or Mask.ROAMING, 6),
            ),
            profileRules = listOf(ProfileRule(2, "news.example", false)),
            rewardApps = listOf(RewardApp("com.example.game", monitor = true, notify = true)),
            schedules = listOf(ProfileSchedule(1, 2, days = 0b0011111, startMinute = 540, endMinute = 1020)),
        )
    }
}
