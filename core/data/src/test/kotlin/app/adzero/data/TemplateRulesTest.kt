package app.adzero.data

import org.junit.Assert.assertTrue
import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class TemplateRulesTest {
    private val apps = listOf(
        InstalledPackage("game", 10_001, "Game", false, ApplicationInfo.CATEGORY_GAME),
        InstalledPackage("social", 10_002, "Social", false, ApplicationInfo.CATEGORY_SOCIAL),
        InstalledPackage("social.helper", 10_002, "Social helper", false), // shares the UID, no category
        InstalledPackage("video", 10_003, "Video", true, ApplicationInfo.CATEGORY_VIDEO), // preinstalled still counts
        InstalledPackage("news", 10_004, "News", false, ApplicationInfo.CATEGORY_NEWS),
        InstalledPackage("maps", 10_005, "Maps", false, ApplicationInfo.CATEGORY_MAPS),
    )

    @Test fun eachTemplateBlocksItsKinds() {
        assertEquals(setOf(10_001, 10_002, 10_003), TemplateRules.uids(ProfileTemplate.STUDY, apps))
        assertEquals(setOf(10_001, 10_002, 10_003, 10_004), TemplateRules.uids(ProfileTemplate.SLEEP, apps))
        assertEquals(setOf(10_001, 10_002), TemplateRules.uids(ProfileTemplate.WORK, apps))
        assertEquals(setOf(10_002, 10_003), TemplateRules.uids(ProfileTemplate.GAMING, apps))
        assertEquals(emptySet<Int>(), TemplateRules.uids(ProfileTemplate.HOME, apps))
        assertEquals(emptySet<Int>(), TemplateRules.uids(ProfileTemplate.CUSTOM, apps))
    }

    @Test fun rulesCoverTheWholeSharedUidGroupOnBothNetworks() {
        val rules = TemplateRules.rules(7, ProfileTemplate.WORK, apps, 1)
        assertEquals(setOf("game", "social", "social.helper"), rules.map { it.packageName }.toSet())
        assertTrue(rules.all { it.profileId == 7L && it.blockWifi && it.blockMobile && !it.blockRoaming && !it.blockScreenOff })
    }
}
