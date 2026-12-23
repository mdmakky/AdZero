package app.adzero.data

import android.content.pm.ApplicationInfo
import app.adzero.engine.Mask

/** The kinds of app a profile template blocks, from the category each app declares to Android. */
enum class AppKind { GAMES, SOCIAL, VIDEO, NEWS }

/**
 * Starter rules for a new profile: Study, Sleep, Work and Gaming block whole kinds of app on Wi-Fi and mobile data.
 * Home and Custom start empty. Apps choose their own category, so some apps are missed; the user adds those by hand.
 */
object TemplateRules {
    fun kinds(t: ProfileTemplate): List<AppKind> = when (t) {
        ProfileTemplate.STUDY -> listOf(AppKind.GAMES, AppKind.SOCIAL, AppKind.VIDEO)
        ProfileTemplate.SLEEP -> listOf(AppKind.GAMES, AppKind.SOCIAL, AppKind.VIDEO, AppKind.NEWS)
        ProfileTemplate.WORK -> listOf(AppKind.GAMES, AppKind.SOCIAL)
        ProfileTemplate.GAMING -> listOf(AppKind.VIDEO, AppKind.SOCIAL)
        ProfileTemplate.HOME, ProfileTemplate.CUSTOM -> emptyList()
    }

    private fun kindOf(category: Int): AppKind? = when (category) {
        ApplicationInfo.CATEGORY_GAME -> AppKind.GAMES
        ApplicationInfo.CATEGORY_SOCIAL -> AppKind.SOCIAL
        ApplicationInfo.CATEGORY_VIDEO -> AppKind.VIDEO
        ApplicationInfo.CATEGORY_NEWS -> AppKind.NEWS
        else -> null
    }

    /** The UIDs [t] blocks among [installed]. A UID is one app, even when several packages share it. */
    fun uids(t: ProfileTemplate, installed: List<InstalledPackage>): Set<Int> {
        val kinds = kinds(t)
        return installed.filter { kindOf(it.category) in kinds }.mapTo(HashSet()) { it.uid }
    }

    /** One rule per package of every blocked UID, so shared-UID groups stay whole. */
    fun rules(profileId: Long, t: ProfileTemplate, installed: List<InstalledPackage>, now: Long): List<AppRule> {
        val uids = uids(t, installed)
        return installed.filter { it.uid in uids }.map { AppRule.of(profileId, it.packageName, Mask.ALL_NETWORKS, now) }
    }
}
