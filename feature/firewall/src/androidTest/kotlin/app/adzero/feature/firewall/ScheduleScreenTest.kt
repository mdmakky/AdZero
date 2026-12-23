package app.adzero.feature.firewall

import app.adzero.design.TIPS_TAG
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.adzero.data.ProfileSchedule
import app.adzero.data.ProfileSummary
import app.adzero.data.ProfileTemplate
import app.adzero.design.AdZeroTheme
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScheduleScreenTest {
    @get:Rule val compose = createComposeRule()

    private val profiles = listOf(
        ProfileSummary(1, "Default", ProfileTemplate.CUSTOM, 0, appRules = 0, domainRules = 0, active = true),
        ProfileSummary(2, "Work", ProfileTemplate.WORK, 0, appRules = 3, domainRules = 0, active = false),
    )
    private val work = ProfileSchedule(id = 7, profileId = 2, days = 0b1_1111, startMinute = 540, endMinute = 1020)
    private val saved = mutableListOf<ProfileSchedule>()
    private val deleted = mutableListOf<Long>()
    private var schedules by mutableStateOf<List<ProfileSchedule>?>(listOf(work))

    private fun show(fontScale: Float = 1f) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            AdZeroTheme(darkTheme = false) {
                SchedulesScreen(schedules, profiles, onSave = { saved += it }, onDelete = { deleted += it }, onBack = {})
            }
        }
    }

    private fun t(minute: Int) = LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

    @Test fun emptyStateWithTheLatenessCopy() {
        schedules = emptyList()
        show()
        compose.onNodeWithTag(ScheduleTags.EMPTY).assertIsDisplayed()
        compose.onNode(isHeading() and hasText("Schedules")).assertIsDisplayed()
        compose.onNodeWithTag(ScheduleTags.ADD).assertIsDisplayed()
        compose.onNodeWithTag(TIPS_TAG).performClick() // the how-it-works copy is behind the tips bulb
        compose.onNodeWithText("Switches within a few minutes of the set time, later if the phone is idle.").assertIsDisplayed()
    }

    @Test fun rowReadsAsOneSwitchAndTogglesEnabled() {
        show()
        val row = compose.onNodeWithTag(ScheduleTags.row(7))
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertIsOn()
        row.assertTextContains("Work").assertTextContains("Mon, Tue, Wed, Thu, Fri · ${t(540)}–${t(1020)}")
        row.performClick()
        assertEquals(listOf(work.copy(enabled = false)), saved)
    }

    @Test fun disabledRowIsOff() {
        schedules = listOf(work.copy(enabled = false))
        show()
        compose.onNodeWithTag(ScheduleTags.row(7)).assertIsOff()
    }

    @Test fun acrossMidnightSaysNextDay() {
        schedules = listOf(work.copy(days = 0b111_1111, startMinute = 22 * 60, endMinute = 6 * 60))
        show()
        compose.onNodeWithTag(ScheduleTags.row(7)).assertTextContains("Every day · ${t(1320)}–${t(360)} next day")
    }

    @Test fun addPicksProfileDaysAndSaves() {
        show()
        compose.onNodeWithTag(ScheduleTags.ADD).performClick()
        compose.onNode(hasText("Work") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithTag(ScheduleTags.day(DayOfWeek.SATURDAY)).performClick()
        compose.onNodeWithTag(ScheduleTags.day(DayOfWeek.MONDAY)).performClick()
        compose.onNodeWithTag(ScheduleTags.SAVE).performClick()
        assertEquals(listOf(ProfileSchedule(profileId = 2, days = 0b11_1110, startMinute = 540, endMinute = 1020)), saved)
    }

    @Test fun saveNeedsADay() {
        show()
        compose.onNodeWithTag(ScheduleTags.ADD).performClick()
        DayOfWeek.entries.take(5).forEach { compose.onNodeWithTag(ScheduleTags.day(it)).performClick() }
        compose.onNodeWithTag(ScheduleTags.SAVE).assertIsNotEnabled()
        compose.onNodeWithText("Pick at least one day.").assertIsDisplayed()
        compose.onNodeWithTag(ScheduleTags.day(DayOfWeek.SUNDAY)).performClick()
        compose.onNodeWithTag(ScheduleTags.SAVE).assertIsEnabled()
    }

    @Test fun saveNeedsDifferentTimes() {
        schedules = listOf(work.copy(endMinute = 540))
        show()
        compose.onNodeWithContentDescription("Edit schedule for Work").performClick()
        compose.onNodeWithTag(ScheduleTags.SAVE).assertIsNotEnabled()
        compose.onNodeWithText("Start and end must differ.").assertIsDisplayed()
    }

    @Test fun editShowsTimesAndDeletes() {
        show()
        compose.onNodeWithContentDescription("Edit schedule for Work").performClick()
        compose.onNodeWithTag(ScheduleTags.START).assertTextContains(t(540))
        compose.onNodeWithTag(ScheduleTags.END).assertTextContains(t(1020))
        compose.onNodeWithTag(ScheduleTags.START).performClick()
        compose.onNodeWithText("OK").performClick() // the time picker, unchanged
        compose.onNodeWithTag(ScheduleTags.DELETE).performClick()
        assertEquals(listOf(7L), deleted)
        assertEquals(emptyList<ProfileSchedule>(), saved)
    }

    @Test fun twoHundredPercentFontGrowsTheRow() {
        show(fontScale = 2f)
        compose.onNodeWithTag(ScheduleTags.row(7)).assertHeightIsAtLeast(60.dp).assertTextContains("Work")
    }
}
