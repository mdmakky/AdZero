package app.adzero.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutomationTest {
    private val rules = listOf(
        TriggerRule(1, Trigger.UNMETERED, 10),
        TriggerRule(2, Trigger.SCREEN_OFF, 20),
        TriggerRule(3, Trigger.MOBILE, 30),
        TriggerRule(4, Trigger.WIFI, 40, enabled = false),
    )

    @Test fun precedenceIsFixedAndDisabledRulesNeverMatch() {
        assertEquals(20L, Automation.match(rules, Signals(false, NetworkKind.MOBILE, true))?.profileId)
        assertEquals(30L, Automation.match(rules, Signals(true, NetworkKind.MOBILE, true))?.profileId)
        assertEquals(10L, Automation.match(rules, Signals(true, NetworkKind.WIFI, false))?.profileId)
        assertNull(Automation.match(rules, Signals(true, NetworkKind.WIFI, true)))
        assertNull(Automation.match(rules, Signals(true, NetworkKind.NONE, false)))
        assertNull(Automation.match(rules, null))
    }

    @Test fun meteredRulesAreShadowedOnlyWhenBothNetworkRulesExist() {
        assertEquals(emptySet<Long>(), Automation.shadowed(rules))
        assertEquals(setOf(1L), Automation.shadowed(rules.map { if (it.id == 4L) it.copy(enabled = true) else it }))
    }
}
