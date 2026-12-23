package app.adzero.data

import app.adzero.engine.Category
import app.adzero.engine.DnsProvider
import app.adzero.engine.Mask
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupCodecTest {
    @Test fun writesExactlyTheBackupSections() {
        val json = JSONObject(BackupCodec.write(SAMPLE))
        assertEquals(
            setOf(
                "format", "version", "createdAt", "app", "settings", "rules", "lists", "profiles", "appRules",
                "domainRules", "rewardApps", "schedules", "automation",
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

    @Test fun roundTrip() {
        assertEquals(SAMPLE, BackupCodec.parse(BackupCodec.write(SAMPLE).toByteArray()))
    }

    @Test fun rejectsAResolverThisAppCannotUse() {
        val text = BackupCodec.write(SAMPLE).replace("preset:CLOUDFLARE:DOH", "plain:8.8.8.8")
        assertTrue(rejected(text.toByteArray(), "resolver").any { "settings.fallbackResolver" in it })
    }

    @Test fun corpusBaseIsValid() {
        BackupCodec.parse(corpus("valid.json").readBytes())
    }

    /** B2: every malformed file is refused, with a message that names the problem. */
    @Test fun rejectsEveryMalformedFile() {
        val files = corpus("valid.json").parentFile!!.listFiles()!!.filter { it.name != "valid.json" }
        assertEquals(EXPECTED.keys, files.map { it.name }.toSet())
        for (file in files) {
            val errors = rejected(file.readBytes(), file.name)
            assertTrue("${file.name}: $errors", errors.any { EXPECTED.getValue(file.name) in it })
        }
    }

    /** B8: its own message. */
    @Test fun newerFormatHasItsOwnMessage() {
        assertEquals(
            listOf("This backup was made by a newer AdZero (format 99). Update AdZero to restore it."),
            rejected(corpus("version-99.json").readBytes(), "version-99"),
        )
    }

    @Test fun rejectsAFileOverOneMegabyte() {
        val text = BackupCodec.write(SAMPLE)
        val padded = text.dropLast(1) + ", \"pad\": \"" + "x".repeat(BackupCodec.MAX_BYTES) + "\"}"
        val bytes = padded.toByteArray().copyOf(BackupCodec.MAX_BYTES + 1)
        assertTrue(rejected(bytes, "oversized").single().startsWith("The file is larger than 1 MB"))
    }

    @Test fun rejectsTooManyRules() {
        val many = SAMPLE.copy(rules = (0..10_000).map { Rule("d$it.example", false) })
        val bytes = BackupCodec.write(many).toByteArray()
        assertTrue(bytes.size < BackupCodec.MAX_BYTES)
        assertEquals(listOf("rules: more than 10000 entries"), rejected(bytes, "10001 rules"))
    }

    @Test fun listsEveryProblemNotOnlyTheFirst() {
        val json = JSONObject(BackupCodec.write(SAMPLE))
        json.getJSONArray("rules").getJSONObject(0).put("domain", "bad domain")
        json.getJSONArray("schedules").getJSONObject(0).put("days", 200)
        assertEquals(2, rejected(json.toString().toByteArray(), "two problems").size)
    }

    private fun rejected(bytes: ByteArray, name: String): List<String> = try {
        BackupCodec.parse(bytes)
        fail("$name was accepted")
        emptyList()
    } catch (e: BackupException) {
        e.errors
    }

    private fun corpus(name: String) = File(javaClass.getResource("/backup/$name")!!.toURI())

    companion object {
        /** Corpus file to a fragment of the message it must produce. */
        private val EXPECTED = mapOf(
            "empty.json" to "not valid JSON",
            "not-json.json" to "not an AdZero backup", // org.json reads a bare word as a string,
            "top-array.json" to "not an AdZero backup",
            "truncated.json" to "not valid JSON",
            "trailing-text.json" to "not valid JSON",
            "invalid-utf8.json" to "not UTF-8",
            "bom.json" to "byte order mark",
            "duplicate-key.json" to "\"version\" appears twice",
            "deep-nesting.json" to "nested too deeply",
            "wrong-format.json" to "not an AdZero backup",
            "missing-version.json" to "no format version",
            "version-0.json" to "unknown format version (0)",
            "version-99.json" to "newer AdZero (format 99)",
            "unknown-top-key.json" to "file.events: unknown field",
            "missing-section.json" to "file.schedules: missing",
            "missing-field.json" to "rules[0].allow: missing",
            "unknown-field.json" to "profiles[1].uid: unknown field",
            "number-as-string.json" to "settings.activeProfileId: expected a whole number",
            "bool-as-string.json" to "rules[0].allow: expected true or false",
            "fraction.json" to "schedules[0].days: expected a whole number",
            "null-required.json" to "settings.themeMode: expected text",
            "section-not-list.json" to "rules: expected a list",
            "bad-domain.json" to "rules[0].domain: \"not a domain\" is not a valid domain name",
            "bad-domain-rule.json" to "domainRules[0].domain",
            "http-url.json" to "not an HTTPS address",
            "unknown-category.json" to "lists[1].category: unknown value \"SOCIAL\"",
            "unknown-theme.json" to "settings.themeMode: unknown value",
            "unknown-template.json" to "profiles[1].template: unknown value",
            "mask-unknown-bits.json" to "appRules[0].mask: 16 is out of range",
            "mask-zero.json" to "appRules[0].mask: 0 is out of range",
            "profile-mask-unknown-bits.json" to "profiles[1].blockUnruled: 255 is out of range",
            "app-rule-missing-profile.json" to "appRules[0].profileId: no profile 7",
            "domain-rule-missing-profile.json" to "domainRules[0].profileId: no profile 7",
            "schedule-missing-profile.json" to "schedules[0].profileId: no profile 7",
            "active-profile-missing.json" to "settings.activeProfileId: no profile 7",
            "two-profiles-id-1.json" to "profiles: 1 appears more than once",
            "no-profile-1.json" to "profile 1 (Default) is missing",
            "duplicate-rule.json" to "rules: ads.example appears more than once",
            "duplicate-app-rule.json" to "appRules: (2, com.example.chat) appears more than once",
            "duplicate-schedule-id.json" to "schedules: 1 appears more than once",
            "two-default-lists.json" to "more than one default list",
            "package-with-space.json" to "is not a valid package name",
            "schedule-minute-out-of-range.json" to "schedules[0].endMinute: 1440 is out of range",
            "schedule-minute-negative.json" to "schedules[0].startMinute: -1 is out of range",
            "days-out-of-range.json" to "schedules[0].days: 128 is out of range",
            "empty-name.json" to "profiles[1].name: empty",
            "interval-zero.json" to "settings.updateIntervalHours: 0 is out of range",
        )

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
                primaryResolver = "dot:dns.example:853|192.0.2.1",
                fallbackResolver = "preset:CLOUDFLARE:DOH",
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
            automation = listOf(AutomationRule(condition = app.adzero.engine.Trigger.SCREEN_OFF, profileId = 2)),
        )
    }
}
