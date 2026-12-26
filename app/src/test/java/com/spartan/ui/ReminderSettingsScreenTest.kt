package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.local.ReminderEntity
import com.spartan.data.local.ReminderFrequency
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.ReminderSettingsScreen
import com.spartan.ui.theme.SpartanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Reminders: three switches, each saying when it comes. A reminder that is on also shows its time
 * and days to change, and every change is saved at once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h1600dp")
class ReminderSettingsScreenTest {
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
    private val state = mutableStateOf(MainUiState())
    private val saved = mutableListOf<ReminderEntity>()

    /** Shows the page. A saved reminder comes back in the state, as the app does once it may notify. */
    private fun show(initial: MainUiState = MainUiState()) {
        state.value = initial
        restoration.setContent {
            SpartanTheme {
                ReminderSettingsScreen(
                    onBack = {},
                    state = state.value,
                    onPlanRemindersChange = { state.value = state.value.copy(planRemindersEnabled = it) },
                    onSave = { reminder ->
                        saved += reminder
                        state.value = state.value.copy(reminders = state.value.reminders.filter { it.id != reminder.id } + reminder)
                    },
                )
            }
        }
    }

    private val exercise = ReminderEntity("exercise", "Exercise", "Time for your planned movement.", 8, 0, enabled = true)
    private val logging = ReminderEntity("logging", "Health logging", "Log today's health signals.", 20, 30, enabled = true)

    private fun switch(title: String) = compose.onNode(isToggleable() and hasText(title))

    private fun row(title: String) = compose.onNode(hasClickAction() and hasText(title))

    /** What a screen reader hears for the switch called [title]: its name, then when it comes. */
    private fun spoken(title: String) = switch(title).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }

    private fun assertLast(expected: ReminderEntity) = assertEquals(expected, saved.last().copy(updatedAtMillis = expected.updatedAtMillis))

    @Test
    fun planRemindersCanBeControlledSeparatelyFromExerciseAndLogging() {
        show()

        switch("Plan reminders").assertIsOff().performClick()
        switch("Plan reminders").assertIsOn().performClick()
        switch("Plan reminders").assertIsOff()
        switch("Exercise").assertIsOff()
        switch("Health logging").assertIsOff()
        assertEquals(emptyList<ReminderEntity>(), saved)
    }

    /** With nothing to change, a time or a day can never turn a reminder on by accident. */
    @Test
    fun aReminderThatIsOff_saysWhenItWouldCome_andHasNothingToChange() {
        show()

        assertEquals(listOf("Exercise", "8:00 AM, every day"), spoken("Exercise"))
        assertEquals(listOf("Health logging", "8:30 PM, every day"), spoken("Health logging"))
        listOf("Time", "Repeat", "Every day", "Weekdays", "Save reminder").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test
    fun turningOneOnAndOff_keepsItsTimeAndDays() {
        show()

        switch("Exercise").performClick()
        assertLast(exercise)
        switch("Exercise").performClick()
        assertLast(exercise.copy(enabled = false))

        switch("Health logging").performClick()
        assertLast(logging)
    }

    @Test
    fun aNewTime_isSavedAtOnce() {
        show(MainUiState(reminders = listOf(exercise)))
        val change = row("Time").fetchSemanticsNode().config[SemanticsActions.OnClick].label
        assertEquals("Change the time for Exercise", change)

        row("Time").performClick()
        compose.onNodeWithText("PM").performClick()
        compose.onNodeWithText("Save").performClick()

        assertLast(exercise.copy(hour = 20))
        assertEquals(listOf("Exercise", "8:00 PM, every day"), spoken("Exercise"))
        compose.onNodeWithText("Cancel").assertDoesNotExist()
    }

    @Test
    fun aCancelledClock_changesNothing_andAnOpenOneSurvivesRotation() {
        show(MainUiState(reminders = listOf(exercise)))
        row("Time").performClick()
        compose.onNodeWithText("PM").performClick()

        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
        assertEquals(emptyList<ReminderEntity>(), saved)
    }

    @Test
    fun newDays_areSavedAtOnce() {
        show(MainUiState(reminders = listOf(logging)))
        compose.onNodeWithText("Every day").assertIsSelected()
        compose.onNodeWithText("Custom").assertDoesNotExist()

        compose.onNodeWithText("Weekends").performClick()
        assertLast(logging.copy(frequency = ReminderFrequency.WEEKENDS, daysOfWeekMask = 96))
        compose.onNodeWithText("Weekends").assertIsSelected()
        compose.onNodeWithText("Every day").assertIsNotSelected()
        assertEquals(listOf("Health logging", "8:30 PM, weekends"), spoken("Health logging"))

        compose.onNodeWithText("Weekdays").performClick()
        assertLast(logging.copy(frequency = ReminderFrequency.WEEKDAYS, daysOfWeekMask = 31))
        compose.onNodeWithText("Every day").performClick()
        assertLast(logging)
    }

    /** Days of someone's own cannot be chosen here, but saved ones are shown and kept. */
    @Test
    fun savedCustomDays_areShownAndKept() {
        val custom = exercise.copy(frequency = ReminderFrequency.CUSTOM_DAYS, daysOfWeekMask = 0b0000101)
        show(MainUiState(reminders = listOf(custom)))
        assertEquals(listOf("Exercise", "8:00 AM, Mon, Wed"), spoken("Exercise"))
        compose.onNodeWithText("Custom").assertIsSelected()

        row("Time").performClick()
        compose.onNodeWithText("PM").performClick()
        compose.onNodeWithText("Save").performClick()
        assertLast(custom.copy(hour = 20))
    }

    @Test
    fun whenNotificationsAreDenied_thatIsSaidFirst() {
        val denied = "Notifications are currently denied in system settings."
        show(MainUiState(notificationDenied = true, planRemindersEnabled = true))

        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes().map { node -> node.config[SemanticsProperties.Text].joinToString(" ") { it.text } }
        assertEquals(listOf("Reminders", denied), texts.take(2))
        // Turning one off still works.
        switch("Plan reminders").assertIsOn().performClick()
        switch("Plan reminders").assertIsOff()

        state.value = MainUiState()
        compose.onNodeWithText(denied).assertDoesNotExist()
    }

    @Test
    fun everyTime_followsTheDevicesTwentyFourHourClock() {
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        show(MainUiState(reminders = listOf(logging)))

        assertEquals(listOf("Health logging", "20:30, every day"), spoken("Health logging"))
        assertEquals(listOf("Plan reminders", "A morning summary around 07:15 and a nudge around 18:00 if activities are still open."), spoken("Plan reminders"))
        assertTrue(compose.onAllNodesWithText("PM", substring = true).fetchSemanticsNodes().isEmpty())
    }
}
