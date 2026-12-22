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

/** Looks up names in a set of families. Built once; read from any thread. */
class AdCatalog(val families: List<AdFamily>) {
    private val byHost = HashMap<String, Pair<AdFamily, AdRole>>().apply {
        for (f in families) for ((host, role) in f.hosts) {
            require(put(host, f to role) == null) { "$host is listed twice" }
        }
    }

    /** Family and role of [domain], or null. Suffix match on label boundaries; the most specific host wins; unknown role = AD_REQUEST. */
    fun match(domain: String): Pair<AdFamily, AdRole>? {
        var d = domain.trimEnd('.').lowercase()
        while (true) {
            byHost[d]?.let { return it }
            val dot = d.indexOf('.')
            if (dot < 0) return null
            d = d.substring(dot + 1)
        }
    }
}

/**
 * The bundled catalog, written by hand from vendor docs and public catalogues (`docs/m4/research.md` §1, decision R8).
 * It classifies lookups; it never blocks anything. Roles are best effort, and a host without a known role is AD_REQUEST.
 */
object AdNetworks {
    private const val ADGUARD = "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/MobileFilter/sections/adservers.txt"
    private val R = AdRole.AD_REQUEST

    val families: List<AdFamily> = listOf(
        AdFamily(
            "admob", "Google AdMob",
            mapOf(
                "googleads.g.doubleclick.net" to R,
                "pubads.g.doubleclick.net" to R,
                "pagead2.googlesyndication.com" to R,
                "googleadservices.com" to AdRole.TRACKING,
            ),
            "https://developers.google.com/admob/android/ad-load-errors",
        ),
        AdFamily(
            "unity", "Unity Ads",
            mapOf("unityads.unity3d.com" to R, "config.unityads.unity3d.com" to AdRole.CONFIG),
            "https://www.netify.ai/resources/applications/unity-ads",
        ),
        AdFamily(
            "applovin", "AppLovin",
            mapOf("applovin.com" to R, "applvn.com" to R, "safedk.com" to AdRole.TRACKING),
            "https://www.netify.ai/resources/applications/applovin",
        ),
        AdFamily(
            "ironsource", "ironSource",
            mapOf("supersonicads.com" to R, "ironsrc.com" to R, "ironsrc.mobi" to R, "isappcloud.com" to R),
            ADGUARD,
        ),
        AdFamily(
            "liftoff", "Liftoff Vungle",
            mapOf("vungle.com" to R, "liftoff.io" to R, "liftoff-creatives.io" to AdRole.MEDIA),
            ADGUARD,
        ),
        AdFamily("mintegral", "Mintegral", mapOf("mintegral.com" to R, "rayjump.com" to R, "mtgglobals.com" to R), ADGUARD),
        AdFamily(
            "pangle", "Pangle",
            mapOf(
                "pangle.io" to R,
                "tiktokpangle.us" to R,
                // ponytail: exact hosts only; byteoversea.com as a whole also serves TikTok, not just ads.
                "p16-ad.byteoversea.com" to AdRole.MEDIA,
                "v16-ad.byteoversea.com" to AdRole.MEDIA,
            ),
            ADGUARD,
        ),
        AdFamily("meta", "Meta Audience Network", mapOf("an.facebook.com" to R), ADGUARD),
        AdFamily("chartboost", "Chartboost", mapOf("chartboost.com" to R, "chartboosts.com" to R), ADGUARD),
        AdFamily(
            "inmobi", "InMobi",
            mapOf(
                "ads.inmobi.com" to R,
                "config.inmobi.com" to AdRole.CONFIG,
                "sdk.inmobi.com" to R,
                "appgw.inmobi.com" to R,
                "inmobicdn.net" to AdRole.MEDIA,
            ),
            ADGUARD,
        ),
        AdFamily(
            "fyber", "Digital Turbine Fyber",
            mapOf("fyber.com" to R, "inner-active.com" to R, "inner-active.mobi" to R),
            ADGUARD,
        ),
    )

    val catalog = AdCatalog(families)

    /** Test-only family for the probe's simulated SDK; the app adds it in debug builds only. */
    val LAB = AdFamily(
        "adzero-lab", "AdZero lab SDK",
        mapOf(
            "req.sdk-a.adzero-lab.test" to R,
            "cdn.sdk-a.adzero-lab.test" to AdRole.MEDIA,
            "trk.sdk-a.adzero-lab.test" to AdRole.TRACKING,
        ),
        "docs/m4/test-plan.md",
    )
}
