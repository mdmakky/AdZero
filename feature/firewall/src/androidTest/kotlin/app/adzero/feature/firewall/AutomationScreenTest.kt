package app.adzero.feature.firewall

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import app.adzero.data.AutomationRule
import app.adzero.data.ProfileSummary
import app.adzero.data.ProfileTemplate
import app.adzero.design.AdZeroTheme
import app.adzero.engine.Trigger
import org.junit.Rule
import org.junit.Test

/** RC1: with no rule the service watches nothing, so the screen must not claim protection is off. */
class AutomationScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun show(rules: List<AutomationRule>) = compose.setContent {
        AdZeroTheme {
            AutomationScreen(rules, listOf(ProfileSummary(1, "Work", ProfileTemplate.WORK, 0, appRules = 0, domainRules = 0, active = false)), null, { _, _ -> }, {})
        }
    }

    @Test fun noRuleSaysNothingIsSet() {
        show(emptyList())
        compose.onNodeWithTag(AutomationTags.NOW).assertTextEquals("No condition is set, so none is being watched.")
    }

    @Test fun ruleWithoutSignalsSaysProtectionIsOff() {
        show(listOf(AutomationRule(1, Trigger.SCREEN_OFF, 1)))
        compose.onNodeWithTag(AutomationTags.NOW).assertTextEquals("Protection is off, so no condition is being watched.")
    }
}
