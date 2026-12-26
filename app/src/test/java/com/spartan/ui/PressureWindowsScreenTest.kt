package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.spartan.R
import com.spartan.domain.engine.PressureWindow
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.PressureWindowsScreen
import com.spartan.ui.theme.SpartanTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * High-pressure windows: the hours that are usually tense, each saying when it is, and a sheet to add
 * one. The page promises exactly the nudge that comes: how long before, and on which days.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h1600dp")
class PressureWindowsScreenTest {
    private val compose = createComposeRule()

    /** As in LottieMomentsTest: release-variant unit tests have no ui-test-manifest activity entry. */
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Context>()
            Shadows.shadowOf(app.packageManager).addOrUpdateActivity(
                ActivityInfo().apply {
                    name = ComponentActivity::class.java.name
                    packageName = app.packageName
                },
            )
        }
    }).around(compose)

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val restoration = StateRestorationTester(compose)
    private val windows = mutableStateOf(emptyList<PressureWindow>())

    private fun show(vararg initial: PressureWindow) {
        windows.value = initial.toList()
        restoration.setContent {
            SpartanTheme {
                PressureWindowsScreen(
                    MainUiState(pressureWindows = windows.value),
                    onAddWindow = { days, start, end, label -> windows.value += PressureWindow("new", days, start, end, label) },
                    onRemoveWindow = { id -> windows.value = windows.value.filter { it.id != id } },
                    onBack = {},
                )
            }
        }
    }

    private val review = PressureWindow("review", daysOfWeekMask = 0b0001010, startMinuteOfDay = 11 * 60, endMinuteOfDay = 12 * 60, label = "Weekly review")
    private val unnamed = PressureWindow("unnamed", daysOfWeekMask = 0b0000101, startMinuteOfDay = 14 * 60 + 30, endMinuteOfDay = 24 * 60, label = "")

    /** One row, one stop: what it is called and when it is, heard together. */
    private fun assertRow(name: String, whenItIs: String) = compose.onNode(hasText(name) and hasText(whenItIs)).assertExists()

    private fun pickTime(row: String, half: String) {
        compose.onNode(hasClickAction() and hasText(row)).performClick()
        compose.onNodeWithText(half).performClick()
        compose.onNodeWithText("Save").performClick()
    }

    @Test
    fun thePageStatesTheRealMinutesAndWhenTheNudgeComes() {
        show()

        compose.onNodeWithText("On days you open Spartan, a notification 5 minutes before each window starts suggests a short breathing reset.").assertExists()
        compose.onNodeWithText("one whose time has already passed is skipped", substring = true).assertExists()
        compose.onNodeWithText("notifications on", substring = true).assertExists()
        compose.onNodeWithText("overnight quiet hours", substring = true).assertExists()
        compose.onNodeWithText("%", substring = true).assertDoesNotExist()
        assertEquals("1 minute", context.resources.getQuantityString(R.plurals.you_windows_lead, 1, 1))
        assertEquals("5 minutes", context.resources.getQuantityString(R.plurals.you_windows_lead, 5, 5))
    }

    @Test
    fun noneYet_saysWhatToAdd() {
        show()

        compose.onNodeWithText("Add the hours that are usually tense, such as a weekly review.").assertExists()
        compose.onNodeWithText("Remove").assertDoesNotExist()
        compose.onNodeWithText("Add a window").assertIsEnabled()
    }

    @Test
    fun eachWindowSaysWhenItIs_andOneWithoutANameGoesByItsDays() {
        show(review, unnamed)

        assertRow("Weekly review", "Tue, Thu 11:00 AM to 12:00 PM")
        assertRow("Mon, Wed", "2:30 PM to 12:00 AM")
        compose.onNodeWithText("Add the hours that are usually tense, such as a weekly review.").assertDoesNotExist()
    }

    @Test
    fun theHoursFollowTheDevicesTwentyFourHourClock() {
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        show(review.copy(daysOfWeekMask = 0b0011111), unnamed)

        assertRow("Weekly review", "Weekdays 11:00 to 12:00")
        assertRow("Mon, Wed", "14:30 to 00:00")
    }

    @Test
    fun removingOne_asksFirst_andSaysWhichOne() {
        show(review, unnamed)

        compose.onNodeWithContentDescription("Remove Weekly review").performClick()
        compose.onNodeWithText("Remove Weekly review?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf(review, unnamed), windows.value)

        compose.onNodeWithContentDescription("Remove Mon, Wed 2:30 PM to 12:00 AM").performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Remove Mon, Wed 2:30 PM to 12:00 AM?").assertExists()
        compose.onNode(hasText("Remove") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf(review), windows.value)
        compose.onNodeWithText("Mon, Wed").assertDoesNotExist()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
    }

    @Test
    fun addWindow_isOffUntilADayIsPicked_andSaysWhy() {
        show()
        compose.onNodeWithText("Add a window").performClick()
        compose.onNodeWithText("Pick at least one day").assertExists()
        compose.onNodeWithText("Add window").assertIsNotEnabled()

        compose.onNodeWithText("Name (optional)").performTextInput("Weekly review")
        compose.onNodeWithText("Tue").performClick()
        compose.onNodeWithText("Thu").performClick()
        compose.onNodeWithText("Pick at least one day").assertDoesNotExist()
        compose.onNodeWithText("Add window").assertIsEnabled().performClick()

        assertEquals(listOf(review.copy(id = "new")), windows.value)
        compose.onNodeWithText("Add window").assertDoesNotExist()
        assertRow("Weekly review", "Tue, Thu 11:00 AM to 12:00 PM")
    }

    @Test
    fun theEndMustBeAfterTheStart_andMidnightEndsTheDay() {
        show()
        compose.onNodeWithText("Add a window").performClick()
        compose.onNodeWithText("Mon").performClick()

        pickTime("Starts", "PM")
        compose.onNodeWithText("The end must be after the start").assertExists()
        compose.onNodeWithText("Add window").assertIsNotEnabled()

        pickTime("Ends", "AM")
        compose.onNodeWithText("The end must be after the start").assertDoesNotExist()
        compose.onNodeWithText("Add window").performClick()
        assertEquals(listOf(PressureWindow("new", 1, 23 * 60, 24 * 60, "")), windows.value)
    }

    @Test
    fun whatIsTypedAndPicked_survivesRotation() {
        show()
        compose.onNodeWithText("Add a window").performClick()
        compose.onNodeWithText("Name (optional)").performTextInput("Standup")
        compose.onNodeWithText("Fri").performClick()
        pickTime("Ends", "AM")

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Standup").assertExists()
        compose.onNodeWithText("Fri").assertIsSelected()
        compose.onNodeWithText("Add window").performClick()
        assertEquals(listOf(PressureWindow("new", 0b0010000, 11 * 60, 24 * 60, "Standup")), windows.value)
    }
}
