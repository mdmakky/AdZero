package app.adzero.engine

/** What a host does for an ad SDK, where known. Networks publish no host lists, so this is best effort. */
enum class AdRole { CONFIG, AD_REQUEST, MEDIA, TRACKING }

/**
 * One ad SDK family in the bundled catalog (`docs/m4/research.md` §1).
 *
 * @param id stable key stored in the database, such as "applovin".
 * @param hosts registrable domains or host names, each covering its subdomains, with their role.
 * @param source where the hosts were taken from.
 */
data class AdFamily(val id: String, val name: String, val hosts: Map<String, AdRole>, val source: String)

/** What AdZero concludes about one ad activity. Never a statement about rewards (`docs/m4/README.md`). */
enum class AdFinding {
    /** Every ad request or media lookup of the family was blocked: the ad probably did not load. */
    NOT_LOADED_PROBABLY,
    PARTLY_BLOCKED,
    ALLOWED,
}

enum class Confidence { HIGH, MEDIUM, LOW }
