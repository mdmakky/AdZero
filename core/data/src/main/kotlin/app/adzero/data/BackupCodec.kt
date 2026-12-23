package app.adzero.data

import app.adzero.engine.Category
import app.adzero.engine.DnsProvider
import app.adzero.engine.Trigger
import app.adzero.engine.Domains
import app.adzero.engine.Mask
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** A file that was refused. [errors] are plain-English lines, each naming the place in the file. */
class BackupException(val errors: List<String>) : Exception(errors.joinToString("; "))

/**
 * The backup file format (decision D10): one plain UTF-8 JSON object, written and read with the platform's
 * `org.json`. Not encrypted; the UI says so before export.
 */
object BackupCodec {
    const val FORMAT = "adzero-backup"

    /** D11: a backup is rules and names; anything larger is not one. */
    const val MAX_BYTES = 1024 * 1024

    // ponytail: caps sized for a person's settings, not measured; raise them if a real backup hits one.
    private const val MAX_ROWS = 10_000
    private const val MAX_LISTS = 100
    private const val MAX_PROFILES = 64
    private const val MAX_SCHEDULES = 1_000
    private const val MAX_NAME = 255
    private const val MAX_DEPTH = 8
    private const val MAX_INTERVAL_HOURS = 24L * 366
    private const val ALL_MASK = Mask.WIFI or Mask.MOBILE or Mask.ROAMING or Mask.SCREEN_OFF
    private const val ALL_DAYS = 0b111_1111
    private const val LAST_MINUTE = 24 * 60 - 1

    /** Android package-name syntax; one segment is allowed for the system package `android`. */
    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*")

    private val TOP_KEYS = setOf(
        "format", "version", "createdAt", "app", "settings", "rules", "lists", "profiles", "appRules", "domainRules",
        "rewardApps", "schedules",
    )
    private val SETTINGS_KEYS = setOf(
        "themeMode", "dnsProvider", "logActivity", "firewallEnabled", "blockUnknownTraffic", "activeProfileId",
        "autoUpdate", "updateIntervalHours", "updateUnmeteredOnly",
    )

    /** Added in M7; files from older versions lack them. */
    private val OPTIONAL_SETTINGS_KEYS = setOf("primaryResolver", "fallbackResolver")
    private val LIST_KEYS = setOf("name", "url", "enabled", "category", "default")
    private val PROFILE_KEYS = setOf("id", "name", "blockUnruled", "template", "createdAt")
    private val APP_RULE_KEYS = setOf("profileId", "packageName", "mask", "updatedAt")
    private val AUTOMATION_KEYS = setOf("condition", "profileId", "enabled")
    private val SCHEDULE_KEYS = setOf("id", "profileId", "days", "startMinute", "endMinute", "enabled")

    /** Pretty-printed, so a user can read what the file reveals before sharing it. */
    fun write(backup: Backup): String = JSONObject()
        .put("format", FORMAT)
        .put("version", backup.formatVersion)
        .put("createdAt", backup.createdAt)
        .put("app", backup.appVersion)
        .put("settings", backup.settings.toJson())
        .put("rules", backup.rules.json { JSONObject().put("domain", it.domain).put("allow", it.allow) })
        .put(
            "lists",
            backup.lists.json {
                JSONObject().put("name", it.name).put("url", it.url ?: JSONObject.NULL).put("enabled", it.enabled)
                    .put("category", it.category.name).put("default", it.isDefault)
            },
        )
        .put(
            "profiles",
            backup.profiles.json {
                JSONObject().put("id", it.id).put("name", it.name).put("blockUnruled", it.blockUnruled)
                    .put("template", it.template.name).put("createdAt", it.createdAt)
            },
        )
        .put(
            "appRules",
            backup.appRules.json {
                JSONObject().put("profileId", it.profileId).put("packageName", it.packageName).put("mask", it.mask)
                    .put("updatedAt", it.updatedAt)
            },
        )
        .put(
            "domainRules",
            backup.profileRules.json {
                JSONObject().put("profileId", it.profileId).put("domain", it.domain).put("allow", it.allow)
            },
        )
        .put(
            "rewardApps",
            backup.rewardApps.json {
                JSONObject().put("packageName", it.packageName).put("monitor", it.monitor).put("notify", it.notify)
            },
        )
        .put(
            "schedules",
            backup.schedules.json {
                JSONObject().put("id", it.id).put("profileId", it.profileId).put("days", it.days)
                    .put("startMinute", it.startMinute).put("endMinute", it.endMinute).put("enabled", it.enabled)
            },
        )
        .put("automation", backup.automation.json { JSONObject().put("condition", it.condition.name).put("profileId", it.profileId).put("enabled", it.enabled) })
        .toString(2)

    private fun BackupSettings.toJson() = JSONObject()
        .put("themeMode", themeMode.name)
        .put("dnsProvider", dnsProvider.name)
        .put("logActivity", logActivity)
        .put("firewallEnabled", firewallEnabled)
        .put("blockUnknownTraffic", blockUnknownTraffic)
        .put("activeProfileId", activeProfileId)
        .put("autoUpdate", autoUpdate)
        .put("updateIntervalHours", updateIntervalHours)
        .put("updateUnmeteredOnly", updateUnmeteredOnly)
        .put("primaryResolver", primaryResolver)
        .put("fallbackResolver", fallbackResolver)

    private fun <T> List<T>.json(item: (T) -> JSONObject) = JSONArray().also { array -> forEach { array.put(item(it)) } }

    /**
     * Reads and validates a whole file, writing nothing (D11). Throws [BackupException] with every problem found,
     * so a file is either accepted entirely or not at all.
     */
    fun parse(bytes: ByteArray): Backup {
        if (bytes.size > MAX_BYTES) reject("The file is larger than 1 MB. An AdZero backup is much smaller.")
        val text = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            reject("The file is not UTF-8 text.")
        }
        if (text.startsWith('\uFEFF')) reject("The file starts with a byte order mark. AdZero never writes one.")
        scan(text)?.let(::reject)
        val root = try {
            val tokener = JSONTokener(text)
            tokener.nextValue().also { if (tokener.nextClean() != '\u0000') throw JSONException("Text after the end") }
        } catch (e: JSONException) {
            reject("The file is not valid JSON (${e.message}).")
        }
        if (root !is JSONObject || root.opt("format") != FORMAT) reject("This is not an AdZero backup.")
        when (val version = root.opt("version")) {
            !is Int -> reject("The backup has no format version.")
            in 1..Backup.FORMAT_VERSION -> Unit
            in Backup.FORMAT_VERSION + 1..Int.MAX_VALUE ->
                reject("This backup was made by a newer AdZero (format $version). Update AdZero to restore it.")
            else -> reject("The backup has an unknown format version ($version).")
        }
        return Check().run { backup(root) }.also { it.errors.takeIf(List<*>::isNotEmpty)?.let(::reject) }.backup!!
    }

    private fun reject(errors: List<String>): Nothing =
        throw BackupException(if (errors.size <= 20) errors else errors.take(20) + "… and ${errors.size - 20} more")

    private fun reject(error: String): Nothing = reject(listOf(error))

    /**
     * Android's `org.json` keeps the last of two equal keys and recurses without a depth limit, so this pass
     * rejects both before parsing. Structure errors are left to `org.json`.
     * ponytail: keys are compared as written, so `"a"` and `"\u0061"` are not seen as equal; a strict file
     * check still follows.
     */
    private fun scan(text: String): String? {
        val keys = ArrayDeque<MutableSet<String>?>() // null: inside an array
        var expectKey = false
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '{' -> keys.addLast(mutableSetOf()).also { expectKey = true }
                '[' -> keys.addLast(null).also { expectKey = false }
                '}', ']' -> keys.removeLastOrNull().also { expectKey = false }
                ',' -> expectKey = keys.lastOrNull() != null
                ':' -> expectKey = false
                '"' -> {
                    val start = ++i
                    while (i < text.length && text[i] != '"') i += if (text[i] == '\\') 2 else 1
                    val key = text.substring(start, minOf(i, text.length))
                    if (expectKey && !keys.last()!!.add(key)) return "The key \"$key\" appears twice in one object."
                }
            }
            if (keys.size > MAX_DEPTH) return "The file is nested too deeply for an AdZero backup."
            i++
        }
        return null
    }

    private class Parsed(val backup: Backup?, val errors: List<String>)

    private fun Check.backup(root: JSONObject): Parsed {
        val top = obj(root, "file", TOP_KEYS, setOf("automation"))
        val createdAt = top?.let { long(it, "createdAt", "file", 0..Long.MAX_VALUE) }
        val appVersion = top?.let { string(it, "app", "file") }
        val settings = top?.let { obj(it.opt("settings"), "settings", SETTINGS_KEYS, OPTIONAL_SETTINGS_KEYS) }?.let { settings(it) }
        val profiles = items(top, "profiles", MAX_PROFILES, PROFILE_KEYS) { o, at ->
            FirewallProfile(
                id = long(o, "id", at, 1..Long.MAX_VALUE) ?: 0,
                name = name(o, at),
                blockUnruled = int(o, "blockUnruled", at, 0..ALL_MASK) ?: 0,
                template = enum<ProfileTemplate>(o, "template", at) ?: ProfileTemplate.CUSTOM,
                createdAt = long(o, "createdAt", at, 0..Long.MAX_VALUE) ?: 0,
            )
        }
        val ids = profiles.map { it.id }.toSet()
        unique(profiles, "profiles") { it.id }
        if (FirewallProfile.DEFAULT_ID !in ids) fail("profiles", "profile 1 (Default) is missing")
        fun profileId(o: JSONObject, at: String) =
            long(o, "profileId", at, 1..Long.MAX_VALUE)?.also { if (it !in ids) fail("$at.profileId", "no profile $it in the file") } ?: 0

        settings?.activeProfileId?.let { if (it !in ids) fail("settings.activeProfileId", "no profile $it in the file") }
        val rules = items(top, "rules", MAX_ROWS, setOf("domain", "allow")) { o, at -> Rule(domain(o, at), bool(o, "allow", at) ?: false) }
        unique(rules, "rules") { it.domain }
        val lists = items(top, "lists", MAX_LISTS, LIST_KEYS) { o, at ->
            BackupList(
                name = name(o, at),
                url = o.opt("url").takeIf { it != JSONObject.NULL }?.let { https(it, "$at.url") },
                enabled = bool(o, "enabled", at) ?: false,
                category = enum<Category>(o, "category", at) ?: Category.GENERAL,
                isDefault = bool(o, "default", at) ?: false,
            )
        }
        if (lists.count { it.isDefault } > 1) fail("lists", "more than one default list")
        unique(lists.filter { it.url != null }, "lists") { it.url }
        val appRules = items(top, "appRules", MAX_ROWS, APP_RULE_KEYS) { o, at ->
            AppRule.of(profileId(o, at), packageName(o, at), int(o, "mask", at, 1..ALL_MASK) ?: 0, long(o, "updatedAt", at, 0..Long.MAX_VALUE) ?: 0)
        }
        unique(appRules, "appRules") { it.profileId to it.packageName }
        val domainRules = items(top, "domainRules", MAX_ROWS, setOf("profileId", "domain", "allow")) { o, at ->
            ProfileRule(profileId(o, at), domain(o, at), bool(o, "allow", at) ?: false)
        }
        unique(domainRules, "domainRules") { it.profileId to it.domain }
        val rewardApps = items(top, "rewardApps", MAX_ROWS, setOf("packageName", "monitor", "notify")) { o, at ->
            RewardApp(packageName(o, at), bool(o, "monitor", at) ?: false, bool(o, "notify", at) ?: false)
        }
        unique(rewardApps, "rewardApps") { it.packageName }
        val schedules = items(top, "schedules", MAX_SCHEDULES, SCHEDULE_KEYS) { o, at ->
            ProfileSchedule(
                id = long(o, "id", at, 1..Long.MAX_VALUE) ?: 0,
                profileId = profileId(o, at),
                days = int(o, "days", at, 0..ALL_DAYS) ?: 0,
                startMinute = int(o, "startMinute", at, 0..LAST_MINUTE) ?: 0,
                endMinute = int(o, "endMinute", at, 0..LAST_MINUTE) ?: 0,
                enabled = bool(o, "enabled", at) ?: false,
            )
        }
        unique(schedules, "schedules") { it.id }
        val automation = items(top, "automation", Trigger.entries.size, AUTOMATION_KEYS) { o, at ->
            AutomationRule(
                condition = enum<Trigger>(o, "condition", at) ?: Trigger.SCREEN_OFF,
                profileId = profileId(o, at),
                enabled = bool(o, "enabled", at) ?: false,
            )
        }
        unique(automation, "automation") { it.condition }
        if (errors.isNotEmpty() || settings == null || createdAt == null || appVersion == null) return Parsed(null, errors)
        return Parsed(
            Backup(
                createdAt = createdAt,
                appVersion = appVersion,
                settings = settings,
                rules = rules,
                lists = lists,
                profiles = profiles,
                appRules = appRules,
                profileRules = domainRules,
                rewardApps = rewardApps,
                schedules = schedules,
                automation = automation,
            ),
            errors,
        )
    }

    private fun Check.settings(o: JSONObject) = BackupSettings(
        themeMode = enum<ThemeMode>(o, "themeMode", "settings") ?: ThemeMode.SYSTEM,
        dnsProvider = enum<DnsProvider>(o, "dnsProvider", "settings") ?: DnsProvider.CLOUDFLARE,
        logActivity = bool(o, "logActivity", "settings") ?: true,
        firewallEnabled = bool(o, "firewallEnabled", "settings") ?: false,
        blockUnknownTraffic = bool(o, "blockUnknownTraffic", "settings") ?: false,
        activeProfileId = long(o, "activeProfileId", "settings", 1..Long.MAX_VALUE) ?: FirewallProfile.DEFAULT_ID,
        autoUpdate = bool(o, "autoUpdate", "settings") ?: false,
        updateIntervalHours = long(o, "updateIntervalHours", "settings", 1..MAX_INTERVAL_HOURS) ?: Settings.DEFAULT_UPDATE_INTERVAL_HOURS,
        updateUnmeteredOnly = bool(o, "updateUnmeteredOnly", "settings") ?: true,
        primaryResolver = resolver(o, "primaryResolver"),
        fallbackResolver = resolver(o, "fallbackResolver"),
    )

    /** Optional (M7); a present value must decode, so a restore never installs a resolver the app cannot use. */
    private fun Check.resolver(o: JSONObject, key: String): String {
        if (!o.has(key)) return ""
        val text = string(o, key, "settings") ?: return ""
        if (text.isNotEmpty() && app.adzero.engine.Resolver.decode(text) == null) fail("settings.$key", "not a resolver this app can use")
        return text
    }

    /**
     * Collects problems with their place in the file, so the user sees all of them at once. Each reader returns
     * null (or a placeholder) after recording a problem; the placeholders are never applied, because [parse]
     * rejects the file when any problem was found.
     */
    private class Check {
        val errors = mutableListOf<String>()

        fun fail(at: String, problem: String) {
            errors += "$at: $problem"
        }

        /** [value] as an object with exactly [keys]: none missing, none unknown (strict in format 1). */
        fun obj(value: Any?, at: String, keys: Set<String>, optional: Set<String> = emptySet()): JSONObject? {
            if (value !is JSONObject) return null.also { fail(at, "expected an object") }
            keys.filterNot(value::has).forEach { fail("$at.$it", "missing") }
            value.keys().asSequence().filterNot { it in keys || it in optional }.forEach { fail("$at.$it", "unknown field") }
            return value.takeIf { keys.all(value::has) }
        }

        fun <T> items(top: JSONObject?, key: String, max: Int, keys: Set<String>, item: Check.(JSONObject, String) -> T): List<T> {
            val array = top?.opt(key) as? JSONArray ?: return emptyList<T>().also { if (top?.has(key) == true) fail(key, "expected a list") }
            if (array.length() > max) return emptyList<T>().also { fail(key, "more than $max entries") }
            return (0 until array.length()).mapNotNull { i -> obj(array.opt(i), "$key[$i]", keys)?.let { item(it, "$key[$i]") } }
        }

        fun <T> unique(rows: List<T>, at: String, key: (T) -> Any?) =
            rows.groupingBy(key).eachCount().filterValues { it > 1 }.keys.forEach { fail(at, "$it appears more than once") }

        fun string(o: JSONObject, key: String, at: String): String? =
            o.opt(key) as? String ?: null.also { fail("$at.$key", "expected text") }

        fun bool(o: JSONObject, key: String, at: String): Boolean? =
            o.opt(key) as? Boolean ?: null.also { fail("$at.$key", "expected true or false") }

        fun long(o: JSONObject, key: String, at: String, range: LongRange): Long? {
            val value = when (val v = o.opt(key)) {
                is Int -> v.toLong()
                is Long -> v
                else -> return null.also { fail("$at.$key", "expected a whole number") }
            }
            return value.takeIf { it in range } ?: null.also { fail("$at.$key", "$value is out of range") }
        }

        fun int(o: JSONObject, key: String, at: String, range: IntRange): Int? =
            long(o, key, at, range.first.toLong()..range.last.toLong())?.toInt()

        inline fun <reified E : Enum<E>> enum(o: JSONObject, key: String, at: String): E? {
            val name = string(o, key, at) ?: return null
            return enumValues<E>().find { it.name == name } ?: null.also { fail("$at.$key", "unknown value \"$name\"") }
        }

        fun name(o: JSONObject, at: String): String =
            string(o, "name", at)?.takeIf { it.isNotBlank() && it.length <= MAX_NAME } ?: "".also {
                if (o.opt("name") is String) fail("$at.name", "empty or longer than $MAX_NAME characters")
            }

        /** Stored normalised, as everywhere else in the app. */
        fun domain(o: JSONObject, at: String): String {
            val text = string(o, "domain", at) ?: return ""
            return Domains.normalize(text) ?: "".also { fail("$at.domain", "\"$text\" is not a valid domain name") }
        }

        fun packageName(o: JSONObject, at: String): String {
            val text = string(o, "packageName", at) ?: return ""
            return text.takeIf { it.length <= MAX_NAME && PACKAGE.matches(it) }
                ?: "".also { fail("$at.packageName", "\"$text\" is not a valid package name") }
        }

        /** Same rule as adding a list by URL ([FilterRepository.addFromUrl]): HTTPS only. */
        fun https(value: Any, at: String): String? {
            val url = value as? String ?: return null.also { fail(at, "expected text or null") }
            return url.takeIf { it.toHttpUrlOrNull()?.isHttps == true } ?: null.also { fail(at, "\"$url\" is not an HTTPS address") }
        }
    }
}
