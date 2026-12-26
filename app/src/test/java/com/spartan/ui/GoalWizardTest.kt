package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.window.OnBackInvokedCallback
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.domain.engine.AvoidOption
import com.spartan.domain.engine.Goal
import com.spartan.domain.engine.GoalBaselines
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.PlanConstraints
import com.spartan.ui.screens.GoalSetupSheet
import com.spartan.ui.screens.GoalWizardSheet
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.PlanConstraintsSheet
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * Choosing a goal, plan settings and the custom goal, on the JVM: one press per decision, nothing
 * filled in for the person, every limit asked of the engine, and nothing typed lost on the way.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h1900dp")
class GoalWizardTest {

    private val composeRule = createComposeRule()

    /**
     * Release-variant unit tests have no ui-test-manifest activity entry. Robolectric also leaves out
     * the manifest's enableOnBackInvokedCallback, without which no window listens for Back.
     */
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Context>()
            ReflectionHelpers.callInstanceMethod<Any?>(
                app.applicationInfo, "setEnableOnBackInvokedCallback", ClassParameter.from(Boolean::class.javaPrimitiveType, true),
            )
            Shadows.shadowOf(app.packageManager).addOrUpdateActivity(
                ActivityInfo().apply {
                    name = ComponentActivity::class.java.name
                    packageName = app.packageName
                },
            )
        }
    }).around(composeRule)

    private class Started(val preset: GoalPreset, val target: Double, val weeks: Int, val constraints: PlanConstraints)

    private val started = mutableListOf<Started>()
    private var dismissed = 0

    private fun showWizard(state: MainUiState = MainUiState(), current: GoalPreset? = null, onCustomGoal: () -> Unit = {}) {
        composeRule.setContent { SpartanTheme { Wizard(state, current, onCustomGoal) } }
    }

    @Composable
    private fun Wizard(state: MainUiState, current: GoalPreset? = null, onCustomGoal: () -> Unit = {}) = GoalWizardSheet(
        state = state, initialPreset = current,
        onStart = { preset, target, weeks, constraints -> started += Started(preset, target, weeks, constraints) },
        onCustomGoal = onCustomGoal, onDismiss = { dismissed++ },
    )

    private fun press(text: String) = composeRule.onNodeWithText(text).performClick()

    private fun pressNamed(description: String) = composeRule.onNodeWithContentDescription(description).performClick()

    private fun assertStep(number: Int, title: String) {
        composeRule.onNode(isHeading() and hasText(title)).assertExists()
        composeRule.onNodeWithText("Step $number of 4").assert(politelyRead)
    }

    private val politelyRead = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
    private val button = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    // Step 1

    @Test
    fun pressingAGoal_goesStraightToItsTarget() {
        showWizard()
        assertStep(1, "Pick one goal")
        composeRule.onNodeWithText("Next").assertDoesNotExist()

        press("Get fitter")

        assertStep(2, "Make it specific")
        composeRule.onNodeWithText("Do 3 cardio or strength sessions a week and review in 4 weeks.").assertExists()
    }

    @Test
    fun eachGoalIsOneButton_andItsPictureIsSilent() {
        showWizard()
        GoalPreset.entries.forEach {
            composeRule.onNodeWithText(it.label)
                .assert(button)
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
                .assertHeightIsAtLeast(72.dp)
        }
        composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).assertCountEquals(0)
    }

    @Test
    fun changingAGoal_marksTheOneYouHave() {
        showWizard(current = GoalPreset.FEEL_STEADIER)
        composeRule.onAllNodesWithText("Your goal now").assertCountEquals(1)
        composeRule.onNodeWithText("Feel steadier").assertTextContains("Your goal now")
    }

    @Test
    fun aFirstGoal_marksNone() {
        showWizard()
        composeRule.onNodeWithText("Your goal now").assertDoesNotExist()
    }

    @Test
    fun aCustomGoalIsOnePressAway() {
        var custom = 0
        showWizard(onCustomGoal = { custom++ })
        composeRule.onNodeWithText("Set a custom goal").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, custom)
    }

    // Step 2

    @Test
    fun theSentenceFollowsTheSteppers_whichStopWhereTheEngineDoes() {
        showWizard()
        press("Get fitter")
        listOf("Lower the target", "Raise the target", "Fewer weeks", "More weeks").forEach {
            composeRule.onNodeWithContentDescription(it).assertIsEnabled().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }

        // At most six sessions a week, so there is always a rest day.
        repeat(3) { pressNamed("Raise the target") }
        composeRule.onNodeWithText("6 sessions a week").assert(politelyRead).assertTextContains("Target")
        composeRule.onNodeWithText("Do 6 cardio or strength sessions a week and review in 4 weeks.").assertExists()
        composeRule.onNodeWithContentDescription("Raise the target").assertIsNotEnabled()

        repeat(5) { pressNamed("Lower the target") }
        composeRule.onNodeWithText("1 session a week").assertExists()
        composeRule.onNodeWithContentDescription("Lower the target").assertIsNotEnabled()

        repeat(2) { pressNamed("Fewer weeks") }
        composeRule.onNodeWithText("2 weeks").assert(politelyRead).assertTextContains("Review in")
        composeRule.onNodeWithText("Do 1 cardio or strength session a week and review in 2 weeks.").assertExists()
        composeRule.onNodeWithContentDescription("Fewer weeks").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("More weeks").assertIsEnabled()
    }

    @Test
    fun aKnownSleepAverage_showsAShareOfYourOwnNeed_neverHours() {
        showWizard(MainUiState(goalBaselines = GoalBaselines(sleepPerformancePercent = 80.0, sleepHours = 7.1)))
        press("Sleep better")
        composeRule.onNodeWithText("85% of your sleep need").assertExists()
        composeRule.onNodeWithText("your own recent average", substring = true).assertExists()
        composeRule.onNodeWithText("7.1", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("8 hours", substring = true).assertDoesNotExist()
    }

    @Test
    fun goingBackKeepsWhatYouSet_untilYouPickADifferentGoal() {
        showWizard()
        press("Get fitter")
        pressNamed("Raise the target")
        press("Back")
        press("Get fitter")
        composeRule.onNodeWithText("4 sessions a week").assertExists()

        press("Back")
        press("Recover well")
        press("Back")
        press("Get fitter")
        composeRule.onNodeWithText("3 sessions a week").assertExists()
    }

    // Step 3

    private fun openConstraints(state: MainUiState = MainUiState(), goal: String = "Get fitter") {
        showWizard(state)
        press(goal)
        press("Next")
        assertStep(3, "Fit it around your life")
    }

    private fun startPlan(): PlanConstraints {
        press("Next")
        press("Start this plan")
        return started.single().constraints
    }

    @Test
    fun nothingIsFilledInForYou() {
        // Neither a real night nor a sample one becomes a bedtime by itself.
        openConstraints(MainUiState(observedBedMinute = 23 * 60, observedWakeMinute = 6 * 60))
        composeRule.onAllNodesWithText("Not set").assertCountEquals(2)
        assertEquals(PlanConstraints(), startPlan())
    }

    @Test
    fun aBedtimeIsChosenOnTheClock_andCanBeCleared() {
        openConstraints()
        press("Usual bedtime")
        press("Save")
        composeRule.onNodeWithText("Usual bedtime").assertTextContains("10:30 PM")
        composeRule.onAllNodesWithText("Not set").assertCountEquals(1)

        composeRule.onNodeWithContentDescription("Clear your usual bedtime").assertHeightIsAtLeast(48.dp).performClick()
        composeRule.onAllNodesWithText("Not set").assertCountEquals(2)

        press("Usual wake time")
        press("Save")
        composeRule.onNodeWithText("Usual wake time").assertTextContains("7:00 AM")
        assertEquals(PlanConstraints(wakeMinute = 7 * 60), startPlan())
    }

    @Test
    fun theClockOpensAtYourLatestRealNight() {
        openConstraints(MainUiState(whoopIsMock = false, observedBedMinute = 23 * 60 + 10, observedWakeMinute = 6 * 60 + 20))
        press("Usual bedtime")
        press("Save")
        composeRule.onNodeWithText("Usual bedtime").assertTextContains("11:10 PM")
    }

    @Test
    fun theClockNeverOpensAtASampleNight() {
        openConstraints(MainUiState(whoopIsMock = true, observedBedMinute = 23 * 60 + 10, observedWakeMinute = 6 * 60 + 20))
        press("Usual bedtime")
        press("Save")
        composeRule.onNodeWithText("Usual bedtime").assertTextContains("10:30 PM")
    }

    @Test
    fun cancellingTheClock_changesNothing() {
        openConstraints()
        press("Usual bedtime")
        press("Cancel")
        composeRule.onAllNodesWithText("Not set").assertCountEquals(2)
    }

    @Test
    fun timeLimitsAndWontDosReachThePlan() {
        openConstraints()
        composeRule.onNodeWithText("No limit").assertIsSelected()
        press("20 min")
        press("Morning workouts")
        composeRule.onNode(hasSetTextAction()).performTextInput("  left knee  ")
        assertEquals(
            PlanConstraints(minutesPerDay = 20, limitsNote = "left knee", avoid = setOf(AvoidOption.MORNING_SESSIONS)),
            startPlan(),
        )
    }

    @Test
    fun theLimitsNoteStopsAtTwoHundredCharacters() {
        openConstraints()
        composeRule.onNode(hasSetTextAction()).performTextInput("a".repeat(230))
        assertEquals(200, startPlan().limitsNote.length)
    }

    @Test
    fun aWontDoTheGoalIsBuiltOn_isOffAndSaysWhy() {
        val saved = PlanConstraints(avoid = setOf(AvoidOption.BREATHWORK, AvoidOption.MORNING_SESSIONS))
        openConstraints(MainUiState(planConstraints = saved), goal = "Feel steadier")
        composeRule.onNodeWithText("Breathing exercises").assertIsNotEnabled()
        composeRule.onNodeWithText(
            "Breathing exercises: part of Feel steadier, so not available here. Pick another goal to leave this out.",
        ).assertExists()
        composeRule.onNodeWithText("Strength training").assertIsEnabled()
        assertEquals(setOf(AvoidOption.MORNING_SESSIONS), startPlan().avoid)
    }

    // Step 4

    @Test
    fun theFirstWeekSaysHowOftenAndHowLong_inWords() {
        showWizard()
        press("Get fitter")
        repeat(2) { press("Next") }
        assertStep(4, "Your first week")
        composeRule.onNodeWithText("Steady cardio").assertTextContains("2 times this week, about 25 min")
        composeRule.onNodeWithText("Strength session").assertTextContains("Once this week, about 30 min")
        composeRule.onNodeWithText("This week: about 1 action a day, about 15 min a day. Review in a week.").assertExists()

        press("Start this plan")
        val plan = started.single()
        assertEquals(GoalPreset.GET_FITTER, plan.preset)
        assertEquals(3.0, plan.target, 0.0)
        assertEquals(4, plan.weeks)
    }

    @Test
    fun aOneMinuteCueShowsNoLength() {
        showWizard()
        press("Sleep better")
        repeat(2) { press("Next") }
        composeRule.onNodeWithText("In bed at the same time each night").assertTextContains("5 times this week")
    }

    /** On a slow phone two quick presses can both arrive before the next step is drawn. */
    private fun pressTwiceAtOnce(text: String) {
        val click = composeRule.onNodeWithText(text).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        composeRule.runOnUiThread { repeat(2) { click() } }
        composeRule.waitForIdle()
    }

    @Test
    fun aDoublePressMovesOneStep() {
        showWizard()
        press("Get fitter")
        pressTwiceAtOnce("Next")
        assertStep(3, "Fit it around your life")
        pressTwiceAtOnce("Next")
        assertStep(4, "Your first week")
        repeat(2) { press("Back") }
        pressTwiceAtOnce("Back")
        assertStep(1, "Pick one goal")
        assertEquals(emptyList<Started>(), started)
    }

    // Back, and rotation

    /** Android 13 and later ask the window's newest listener; before that the dialog asks its own list. */
    private fun pressDeviceBack(asked: BackVia) {
        composeRule.waitForIdle()
        val dialog = ShadowDialog.getLatestDialog() as ComponentDialog
        composeRule.runOnUiThread {
            when (asked) {
                BackVia.DIALOG -> dialog.onBackPressedDispatcher.onBackPressed()
                BackVia.WINDOW -> ReflectionHelpers.callInstanceMethod<OnBackInvokedCallback>(
                    dialog.window!!.decorView.findOnBackInvokedDispatcher(), "getTopCallback",
                ).onBackInvoked()
            }
        }
        composeRule.waitForIdle()
    }

    private enum class BackVia { DIALOG, WINDOW }

    @Test
    fun deviceBackGoesToTheStepBefore_onEveryAndroid() {
        showWizard()
        BackVia.entries.forEach { way ->
            press("Get fitter")
            press("Next")
            pressDeviceBack(way)
            assertStep(2, "Make it specific")
            pressDeviceBack(way)
            assertStep(1, "Pick one goal")
            assertEquals("$way", 0, dismissed)
        }
    }

    @Test
    fun deviceBackOnTheFirstStep_closesTheSheet_beforeAndroid13() {
        showWizard()
        pressDeviceBack(BackVia.DIALOG)
        assertEquals(1, dismissed)
    }

    @Test
    fun deviceBackOnTheFirstStep_closesTheSheet_fromAndroid13() {
        showWizard()
        pressDeviceBack(BackVia.WINDOW)
        assertEquals(1, dismissed)
    }

    @Test
    fun rotationKeepsTheStepAndEverythingChosen_andBackStillStepsBack() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { SpartanTheme { Wizard(MainUiState()) } }
        press("Get fitter")
        pressNamed("Raise the target")
        press("Next")
        press("30 min")
        press("Usual bedtime")
        press("Save")
        composeRule.onNode(hasSetTextAction()).performTextInput("left knee")

        restoration.emulateSavedInstanceStateRestore()

        assertStep(3, "Fit it around your life")
        composeRule.onNodeWithText("30 min").assertIsSelected()
        composeRule.onNodeWithText("Usual bedtime").assertTextContains("10:30 PM")
        composeRule.onNodeWithText("left knee").assertExists()
        pressDeviceBack(BackVia.WINDOW)
        assertStep(2, "Make it specific")
        composeRule.onNodeWithText("4 sessions a week").assertExists()
        assertEquals(0, dismissed)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h640dp")
    fun eachStepOpensAtItsTop_andRotationKeepsYourPlaceInIt() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { SpartanTheme { Wizard(MainUiState()) } }
        press("Get fitter")
        press("Next")
        composeRule.onNodeWithText("Morning workouts").performScrollTo().assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Morning workouts").assertIsDisplayed()
        press("Next")
        composeRule.onNodeWithText("Step 4 of 4").assertIsDisplayed()
    }

    // Plan settings

    @Test
    fun planSettings_savesWhatChanged_andCancelSavesNothing() {
        val saved = mutableListOf<PlanConstraints>()
        val before = PlanConstraints(minutesPerDay = 30, bedtimeMinute = 23 * 60)
        composeRule.setContent {
            SpartanTheme { PlanConstraintsSheet(MainUiState(planConstraints = before), onSave = { saved += it }, onDismiss = { dismissed++ }) }
        }
        composeRule.onNode(isHeading() and hasText("Plan settings")).assertExists()
        composeRule.onNodeWithText("Step", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("30 min").assertIsSelected()
        press("45 min")
        press("Cancel")
        assertEquals(1, dismissed)
        assertEquals(emptyList<PlanConstraints>(), saved)

        press("Save plan settings")
        assertEquals(listOf(before.copy(minutesPerDay = 45)), saved)
    }

    @Test
    fun planSettings_knowTheGoalYouHave() {
        val goal = Goal("g", GoalType.STRESS_RESILIENCE, 3.0, null, 0, 21)
        composeRule.setContent { SpartanTheme { PlanConstraintsSheet(MainUiState(activeGoal = goal), onSave = {}, onDismiss = {}) } }
        composeRule.onNodeWithText("Breathing exercises").assertIsNotEnabled()
        composeRule.onNodeWithText("part of Feel steadier", substring = true).assertExists()
    }

    // Custom goal

    private val customGoals = mutableListOf<Triple<GoalType, Double, Int>>()

    @Composable
    private fun CustomGoal() = GoalSetupSheet(onSave = { type, target, weeks -> customGoals += Triple(type, target, weeks) }, onDismiss = {})

    private val fields get() = composeRule.onAllNodes(hasSetTextAction())

    @Test
    fun eachKindOfCustomGoalStartsFromItsOwnNumbers() {
        composeRule.setContent { SpartanTheme { CustomGoal() } }
        composeRule.onNodeWithText("Lose weight").assertIsSelected()
        press("Set goal")
        press("Sleep and recovery")
        press("Set goal")
        press("Calm under pressure")
        press("Set goal")
        assertEquals(
            listOf(
                Triple(GoalType.WEIGHT_LOSS, 10.0, 6),
                Triple(GoalType.SLEEP_RECOVERY, 10.0, 3),
                Triple(GoalType.STRESS_RESILIENCE, 5.0, 4),
            ),
            customGoals,
        )
    }

    @Test
    fun aCustomGoalNeedsTwoNumbersAboveZero() {
        composeRule.setContent { SpartanTheme { CustomGoal() } }
        composeRule.onNodeWithText("nearest safer", substring = true).assertExists()
        fields[0].performTextReplacement("")
        composeRule.onNodeWithText("Set goal").assertIsNotEnabled()
        fields[0].performTextReplacement("7.5 lb")
        composeRule.onNodeWithText("Set goal").assertIsEnabled()
        fields[1].performTextReplacement("0")
        composeRule.onNodeWithText("Set goal").assertIsNotEnabled()
        fields[1].performTextReplacement("8")
        press("Set goal")
        assertEquals(listOf(Triple(GoalType.WEIGHT_LOSS, 7.5, 8)), customGoals)
    }

    @Test
    fun aDecimalCommaIsADecimal_notATenTimesBiggerNumber() {
        composeRule.setContent { SpartanTheme { CustomGoal() } }
        fields[0].performTextReplacement("7,5")
        press("Set goal")
        assertEquals(listOf(Triple(GoalType.WEIGHT_LOSS, 7.5, 6)), customGoals)
    }

    @Test
    fun aNumberBeyondReason_saysItsLimit_insteadOfBeingSaved() {
        composeRule.setContent { SpartanTheme { CustomGoal() } }
        composeRule.onNodeWithText("Enter a number", substring = true).assertDoesNotExist()
        fields[0].performTextReplacement("9999")
        composeRule.onNodeWithText("Enter a number up to 300", substring = true, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Set goal").assertIsNotEnabled()

        press("Calm under pressure")
        composeRule.onNodeWithText("Enter a number", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Set goal").assertIsEnabled()
    }

    @Test
    fun rotationKeepsAHalfTypedCustomGoal() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { SpartanTheme { CustomGoal() } }
        press("Calm under pressure")
        fields[0].performTextReplacement("4")
        fields[1].performTextReplacement("9")

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Calm under pressure").assertIsSelected()
        press("Set goal")
        assertEquals(listOf(Triple(GoalType.STRESS_RESILIENCE, 4.0, 9)), customGoals)
    }
}
