package app.adzero.vpn

import app.adzero.engine.ResolverStatus
import java.util.concurrent.TimeUnit

/** OFF: turned off by choice (not a gap for optional parts). UNSUPPORTED: this phone cannot do it. */
enum class HealthLevel { OK, WARNING, OFF, UNSUPPORTED }

enum class HealthPart { PROTECTION, FILTERING, ENCRYPTED_DNS, FALLBACK, THREATS, FIREWALL, AUTOMATION }

/** Screens a health item can open. Opening is all the overview ever does. */
enum class HealthAction { TURN_ON, ENCRYPTED_DNS, FILTERS, THREATS, FIREWALL, AUTOMATION }

/** There is deliberately no "fully protected": AdZero cannot see everything (risks.md). */
enum class Overall { PROTECTED, GAPS, NOT_PROTECTED }

data class HealthItem(val part: HealthPart, val level: HealthLevel, val summary: String, val detail: String, val action: HealthAction? = null)

data class Health(val overall: Overall, val items: List<HealthItem>)

/** A blocklist as health sees it. */
data class ThreatList(val enabled: Boolean, val updatedAt: Long, val lastError: String?)

data class HealthInputs(
    val state: ProtectionState,
    val privateDnsHost: String?,
    val failuresInARow: Int,
    val enabledLists: Int,
    val resolvers: ResolverStatus?,
    val protocol: String,
    val primary: String,
    val fallback: String?,
    val firewallSupported: Boolean,
    val firewallOn: Boolean,
    val firewallRunning: Boolean,
    val threats: List<ThreatList>,
    val automationRules: Int,
    val now: Long,
)

/** Pure, so the JVM tests pin it. */
object ProtectionHealth {
    const val THREAT_STALE_DAYS = 3L

    /** The parts whose gap makes the overall result "with gaps". Firewall, fallback and automation are optional. */
    private val ESSENTIAL = setOf(HealthPart.PROTECTION, HealthPart.FILTERING, HealthPart.ENCRYPTED_DNS, HealthPart.THREATS)

    fun assess(i: HealthInputs): Health {
        val on = i.state == ProtectionState.ON
        val items = listOf(protection(i), filtering(i, on), dns(i, on), fallback(i, on), threats(i), firewall(i, on), automation(i))
        val overall = when {
            !on -> Overall.NOT_PROTECTED
            items.any { it.part in ESSENTIAL && it.level != HealthLevel.OK } -> Overall.GAPS
            else -> Overall.PROTECTED
        }
        return Health(overall, items)
    }

    private fun lists(n: Int) = if (n == 1) "1 list" else "$n lists"

    private fun protection(i: HealthInputs) = when (i.state) {
        ProtectionState.ON -> HealthItem(HealthPart.PROTECTION, HealthLevel.OK, "Protection is on", "AdZero's VPN is running")
        ProtectionState.OFF -> HealthItem(HealthPart.PROTECTION, HealthLevel.OFF, "Protection is off", "Nothing is filtered", HealthAction.TURN_ON)
        ProtectionState.OFF_REVOKED -> HealthItem(HealthPart.PROTECTION, HealthLevel.WARNING, "Android stopped protection", "Another VPN took over, or permission was withdrawn", HealthAction.TURN_ON)
        ProtectionState.OFF_FAILED -> HealthItem(HealthPart.PROTECTION, HealthLevel.WARNING, "Protection could not start", "Turn it on again", HealthAction.TURN_ON)
        ProtectionState.BLOCKED -> HealthItem(HealthPart.PROTECTION, HealthLevel.WARNING, "Internet blocked by the kill switch", "Protection stopped; AdZero is trying again")
        ProtectionState.PAUSED -> HealthItem(HealthPart.PROTECTION, HealthLevel.WARNING, "Paused for a banking app", "Nothing is filtered until you leave it")
        else -> HealthItem(HealthPart.PROTECTION, HealthLevel.WARNING, "Protection is changing state", "Lookups may not be filtered right now")
    }

    private fun filtering(i: HealthInputs, on: Boolean) = when {
        i.enabledLists == 0 -> HealthItem(HealthPart.FILTERING, HealthLevel.WARNING, "No blocklist is on", "Only your own rules apply", HealthAction.FILTERS)
        !on -> HealthItem(HealthPart.FILTERING, HealthLevel.OFF, "Not filtering", "${lists(i.enabledLists)} ready for when protection is on", HealthAction.FILTERS)
        else -> HealthItem(HealthPart.FILTERING, HealthLevel.OK, "DNS filtering is active", "${lists(i.enabledLists)} on", HealthAction.FILTERS)
    }

    private fun dns(i: HealthInputs, on: Boolean): HealthItem {
        val what = "${i.protocol} to ${i.primary}"
        val r = i.resolvers
        return when {
            !on || r == null -> HealthItem(HealthPart.ENCRYPTED_DNS, HealthLevel.OFF, "Encrypted DNS is not running", what, HealthAction.ENCRYPTED_DNS)
            i.privateDnsHost != null -> HealthItem(HealthPart.ENCRYPTED_DNS, HealthLevel.WARNING, "Android's Private DNS bypasses AdZero", "Private DNS is set to ${i.privateDnsHost}", HealthAction.ENCRYPTED_DNS)
            r.primary.ok == false && r.fallback?.ok != true ->
                HealthItem(HealthPart.ENCRYPTED_DNS, HealthLevel.WARNING, "Lookups are failing", "${r.primary.label}: ${r.primary.error}. Lookups fail; none are sent unencrypted.", HealthAction.ENCRYPTED_DNS)
            r.usingFallback -> HealthItem(HealthPart.ENCRYPTED_DNS, HealthLevel.WARNING, "Using the fallback resolver", "${r.primary.label} is not answering: ${r.primary.error}", HealthAction.ENCRYPTED_DNS)
            i.failuresInARow >= 3 -> HealthItem(HealthPart.ENCRYPTED_DNS, HealthLevel.WARNING, "Recent lookups got no answer", "${i.failuresInARow} in a row", HealthAction.ENCRYPTED_DNS)
            else -> HealthItem(HealthPart.ENCRYPTED_DNS, HealthLevel.OK, "Lookups are encrypted", "$what; never sent unencrypted", HealthAction.ENCRYPTED_DNS)
        }
    }

    private fun fallback(i: HealthInputs, on: Boolean): HealthItem {
        val f = i.resolvers?.fallback
        return when {
            i.fallback == null -> HealthItem(HealthPart.FALLBACK, HealthLevel.OFF, "No fallback resolver", "If ${i.primary} stops answering, lookups fail", HealthAction.ENCRYPTED_DNS)
            on && f?.ok == false -> HealthItem(HealthPart.FALLBACK, HealthLevel.WARNING, "The fallback is not answering", "${f.label}: ${f.error}", HealthAction.ENCRYPTED_DNS)
            on && i.resolvers?.usingFallback == true -> HealthItem(HealthPart.FALLBACK, HealthLevel.OK, "The fallback is in use", i.fallback, HealthAction.ENCRYPTED_DNS)
            else -> HealthItem(HealthPart.FALLBACK, HealthLevel.OK, "Fallback ready", i.fallback, HealthAction.ENCRYPTED_DNS)
        }
    }

    private fun threats(i: HealthInputs): HealthItem {
        val on = i.threats.filter { it.enabled }
        val stale = TimeUnit.DAYS.toMillis(THREAT_STALE_DAYS)
        val newest = on.maxOfOrNull { it.updatedAt } ?: 0
        return when {
            on.isEmpty() -> HealthItem(HealthPart.THREATS, HealthLevel.WARNING, "No malware or phishing list is on", "Known threat sites are not blocked", HealthAction.THREATS)
            newest == 0L -> HealthItem(HealthPart.THREATS, HealthLevel.WARNING, "Threat lists not downloaded yet", "${lists(on.size)} on", HealthAction.THREATS)
            on.any { it.lastError != null } -> HealthItem(HealthPart.THREATS, HealthLevel.WARNING, "A threat list failed to update", "The previous version is still used", HealthAction.THREATS)
            i.now - newest > stale -> HealthItem(HealthPart.THREATS, HealthLevel.WARNING, "Threat lists are out of date", "Not updated for over $THREAT_STALE_DAYS days", HealthAction.THREATS)
            else -> HealthItem(HealthPart.THREATS, HealthLevel.OK, "Threat lists are current", "${lists(on.size)} on", HealthAction.THREATS)
        }
    }

    private fun firewall(i: HealthInputs, on: Boolean) = when {
        !i.firewallSupported -> HealthItem(HealthPart.FIREWALL, HealthLevel.UNSUPPORTED, "Firewall not available", "It needs a 64-bit phone; DNS blocking still works")
        !i.firewallOn -> HealthItem(HealthPart.FIREWALL, HealthLevel.OFF, "Firewall is off", "Optional: blocks apps by your rules", HealthAction.FIREWALL)
        i.firewallRunning -> HealthItem(HealthPart.FIREWALL, HealthLevel.OK, "Firewall is filtering apps", "Your app rules apply", HealthAction.FIREWALL)
        on -> HealthItem(HealthPart.FIREWALL, HealthLevel.WARNING, "Firewall is starting", "App rules apply once it runs", HealthAction.FIREWALL)
        else -> HealthItem(HealthPart.FIREWALL, HealthLevel.OFF, "Firewall waits for protection", "On, but protection is off", HealthAction.FIREWALL)
    }

    private fun automation(i: HealthInputs) = when (i.automationRules) {
        0 -> HealthItem(HealthPart.AUTOMATION, HealthLevel.OFF, "No automation rules", "Optional", HealthAction.AUTOMATION)
        else -> HealthItem(HealthPart.AUTOMATION, HealthLevel.OK, "${i.automationRules} automation rule${if (i.automationRules == 1) "" else "s"}", "Applied only while protection is on", HealthAction.AUTOMATION)
    }
}
