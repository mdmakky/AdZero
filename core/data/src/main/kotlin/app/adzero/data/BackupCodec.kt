package app.adzero.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * The backup file format (decision D10): one plain UTF-8 JSON object, written and read with the platform's
 * `org.json`. Not encrypted; the UI says so before export.
 */
object BackupCodec {
    const val FORMAT = "adzero-backup"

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

    private fun <T> List<T>.json(item: (T) -> JSONObject) = JSONArray().also { array -> forEach { array.put(item(it)) } }
}
