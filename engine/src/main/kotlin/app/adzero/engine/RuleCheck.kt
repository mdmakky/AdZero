package app.adzero.engine

/** M8: something worth knowing about one of the user's own rules. */
enum class RuleNote {
    /** A block rule for a name the enabled lists already block. Harmless; it keeps working if a list is removed. */
    ALREADY_LISTED,

    /** An allow rule for a name a malware or phishing list blocks. Allowed on purpose, but worth a second look. */
    ALLOWS_THREAT,

    /** A rule under a rule of the other kind for a parent name, e.g. block a.com and allow x.a.com. The more specific one wins. */
    OVERRIDES_PARENT,
}

object RuleCheck {
    /** Notes for [rules] (domain to allow) against [filter]'s lists. Rules with nothing to note are left out. */
    fun check(rules: Map<String, Boolean>, filter: Filter): Map<String, RuleNote> = buildMap {
        for ((domain, allow) in rules) {
            val parent = generateSequence(domain.substringAfter('.', "").ifEmpty { null }) {
                it.substringAfter('.', "").ifEmpty { null }
            }.firstNotNullOfOrNull { rules[it] }
            val listed = filter.listed(domain)
            when {
                allow && listed == Category.MALWARE -> put(domain, RuleNote.ALLOWS_THREAT)
                parent != null && parent != allow -> put(domain, RuleNote.OVERRIDES_PARENT)
                !allow && listed != null -> put(domain, RuleNote.ALREADY_LISTED)
            }
        }
    }
}
