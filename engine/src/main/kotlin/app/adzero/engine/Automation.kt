package app.adzero.engine

/**
 * M7 firewall automation conditions. Declaration order is precedence: when several rules match, the first wins,
 * so two rules can never fight. One rule per condition.
 */
enum class Trigger { SCREEN_OFF, MOBILE, WIFI, METERED, UNMETERED }

/** What the running service sees; [network] NONE matches no network rule. */
data class Signals(val screenOn: Boolean, val network: NetworkKind, val metered: Boolean)

/** Mirrors `:core:data`'s `AutomationRule`. */
data class TriggerRule(val id: Long, val trigger: Trigger, val profileId: Long, val enabled: Boolean = true)

object Automation {
    fun matches(t: Trigger, s: Signals): Boolean = when (t) {
        Trigger.SCREEN_OFF -> !s.screenOn
        Trigger.MOBILE -> s.network == NetworkKind.MOBILE
        // Wi-Fi rules also cover OTHER (Ethernet, …), as the firewall's Wi-Fi mask does (open question N1).
        Trigger.WIFI -> s.network == NetworkKind.WIFI || s.network == NetworkKind.OTHER
        Trigger.METERED -> s.network != NetworkKind.NONE && s.metered
        Trigger.UNMETERED -> s.network != NetworkKind.NONE && !s.metered
    }

    /** The winning enabled rule, or null. Null [signals]: protection is not running, so nothing is known. */
    fun match(rules: List<TriggerRule>, signals: Signals?): TriggerRule? =
        signals?.let { s -> rules.filter { it.enabled && matches(it.trigger, s) }.minByOrNull { it.trigger.ordinal } }

    /** Rules that can never win, because a higher one always matches when they do. Shown as a hint in the UI. */
    fun shadowed(rules: List<TriggerRule>): Set<Long> {
        val on = rules.filter { it.enabled }.map { it.trigger }.toSet()
        return rules.filter { r ->
            r.enabled && when (r.trigger) {
                Trigger.METERED, Trigger.UNMETERED -> Trigger.MOBILE in on && Trigger.WIFI in on
                else -> false
            }
        }.map { it.id }.toSet()
    }
}
