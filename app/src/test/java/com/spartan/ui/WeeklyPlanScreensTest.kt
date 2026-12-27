package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.PlanEngine
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.domain.model.TimeOfDay
import com.spartan.domain.model.WorkoutType
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.TrainingWeekScreen
import com.spartan.ui.screens.WorkoutCompletionScreen
import com.spartan.ui.theme.SpartanTheme
import java.time.LocalDate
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
import org.robolectric.annotation.GraphicsMode

/**
 * The weekly plan answers what the week is and what today is: seven rows, today's marked in words.
 * A day opens to its sessions, whose minutes save as they move, and leads on to logging one. The log
 * page takes any number of minutes, the effort and whether anything hurt, and says when the same
 * session is already logged. The effort and the pain switch decide how gentle next week is, so both
 * are always there and always named.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class WeeklyPlanScreensTest {

    private val composeRule = createComposeRule()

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
    }).around(composeRule)

    private val thursday = LocalDate.of(2026, 12, 24)
    private val sunday = LocalDate.of(2026, 12, 27)

    private var state by mutableStateOf(MainUiState(
        weeklyPlan = PlanEngine().defaultPlan(emptyList(), thursday), todayActivities = planFor(60),
    ))

    /** Today's real plan at a recovery [score]. */
    private fun planFor(score: Int) =
        CoachingEngine().buildPlan(ReadinessSnapshot(1L, recoveryScore = score, band = ReadinessBand.fromRecovery(score))).activities

    /** Everything the page asked for, in order. */
    private val asked = mutableListOf<String>()

    /** False while an edited plan is still on its way back from storage. */
    private var planComesBack = true

    /** What the app does when the log page is done. */
    private var leave: () -> Unit = {}

    @Composable
    private fun Week(today: LocalDate) = SpartanTheme {
        TrainingWeekScreen(
            state = state,
            onEditMinutes = { slot, minutes ->
                asked += "$slot $minutes"
                if (planComesBack) setMinutes(slot, minutes)
            },
            onComplete = { asked += "log ${it.type} ${it.minutes}" },
            onOpenToday = { asked += "today" },
            onBack = {},
            today = today,
        )
    }

    /** What the view model does with an edit: the plan comes back with the new minutes. */
    private fun setMinutes(slot: String, minutes: Int) {
        val plan = state.weeklyPlan!!
        state = state.copy(weeklyPlan = plan.copy(workouts = plan.workouts.map { if ("${it.day}-${it.type.name}" == slot) it.copy(minutes = minutes) else it }))
    }

    @Composable
    private fun Log(type: WorkoutType = WorkoutType.ZONE_2, alreadyLogged: Boolean = false) = SpartanTheme {
        WorkoutCompletionScreen(
            type, planned = 35, alreadyLoggedToday = alreadyLogged,
            onSave = { saved, planned, minutes, effort, pain -> asked += "save $saved $planned $minutes $effort $pain" },
            onDone = { asked += "done"; leave() },
        )
    }

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), content = content)
    }

    private fun openDay(name: String) = composeRule.onNode(hasText(name) and hasClickAction()).performClick()

    private fun gentle(rule: String) = DailyActivity(
        id = rule, title = "Rest", category = ActivityCategory.RECOVERY, priority = ActivityPriority.REQUIRED, whyItMatters = "",
        estimatedMinutes = 10, intensity = Intensity.REST, bestTimeOfDay = TimeOfDay.ANYTIME, ruleId = rule,
    )

    // --- The week ---

    @Test
    fun theWeek_isOneRowADay_andTodaysSaysSo_allOnOnePhoneScreen() {
        show { Week(thursday) }

        val rows = composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).fetchSemanticsNodes()
            .mapNotNull { row -> row.config.getOrNull(SemanticsProperties.Text)?.joinToString(" | ") { it.text.replace('\u00a0', ' ') } }
        assertEquals(
            listOf(
                "Monday | Steady cardio, 30 min",
                "Tuesday | Strength, 35 min",
                "Wednesday | Steady cardio, 30 min",
                "Thursday | Steady cardio, 25 min | Today",
                "Friday | Strength, 35 min",
                "Saturday | Steady cardio, 30 min",
                "Sunday | Recovery 20 min, weekly review 15 min",
            ),
            rows,
        )
        composeRule.onNodeWithText("Repeat a week you can manage.").assertIsDisplayed()
        composeRule.onNodeWithText("Pain means stop, scale down, or choose recovery. Seek clinical guidance for concerning symptoms.").assertIsDisplayed()
    }

    @Test
    fun todaysRow_isTodaysRealPlan_atEveryKindOfScore() {
        val rows = listOf(
            20 to "Loosen hips and shoulders 10\u00a0min, take an easy walk 15\u00a0min",
            60 to "Steady cardio, 25\u00a0min",
            80 to "Strength session, 35\u00a0min",
        )
        show { Week(thursday) }
        for ((score, words) in rows) {
            state = state.copy(todayActivities = planFor(score))
            composeRule.onNode(hasText("Thursday") and hasText(words) and hasText("Today")).assertExists()
            composeRule.onNodeWithText("Mobility", substring = true).assertDoesNotExist()
        }
        composeRule.onNodeWithText("Today follows your recovery. The other days show your usual week.").assertIsDisplayed()
    }

    @Test
    fun onSunday_theWeeklyReviewStaysBesideTodaysPlan() {
        show { Week(sunday) }
        composeRule.onNode(hasText("Sunday") and hasText("Steady cardio 25\u00a0min, weekly review 15\u00a0min") and hasText("Today")).assertExists()
        openDay("Sunday")
        composeRule.onNode(hasText("Steady cardio") and isHeading()).assertExists()
        composeRule.onNode(hasText("Recovery") and isHeading()).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Log as done today, weekly review").performScrollTo().performClick()
        assertEquals(listOf("log REVIEW 15"), asked)
    }

    @Test
    fun today_opensToItsRealSteps_andLeadsToToday() {
        state = state.copy(todayActivities = planFor(80).map { it.copy(status = ActivityStatus.DONE) })
        show { Week(thursday) }
        openDay("Thursday")

        composeRule.onNode(hasText("Strength session") and isHeading()).assertExists()
        composeRule.onNodeWithText("35\u00a0min, done").assertExists()
        composeRule.onNodeWithText("Log as done today").assertDoesNotExist()
        composeRule.onNodeWithText("Open Today").performClick()
        assertEquals(listOf("today"), asked)
        composeRule.onNodeWithText("Open Today").assertDoesNotExist()
    }

    @Test
    fun whenTodayHasNoSession_theWeekSaysWhy() {
        state = state.copy(todayActivities = planFor(80).map { it.copy(status = ActivityStatus.SKIPPED) })
        show { Week(thursday) }
        composeRule.onNode(hasText("Thursday") and hasText("No session")).assertExists()

        state = state.copy(todayActivities = emptyList())
        composeRule.onNode(hasText("Thursday") and hasText("Not ready yet")).assertExists()
        openDay("Thursday")
        composeRule.onNodeWithText("Open Today").assertExists()
    }

    @Test
    fun onAGentleDay_thePageNeverAsksForMore() {
        val more = "Add a little, if you feel recovered."
        state = state.copy(weeklyPlan = state.weeklyPlan!!.copy(focus = more), todayActivities = listOf(gentle(RuleIds.CLINICIAN_REFERRAL)))
        show { Week(thursday) }

        composeRule.onNodeWithText(more).assertDoesNotExist()
        composeRule.onNodeWithText("Today stays gentle. The other days show your usual week, and it can wait.").assertIsDisplayed()
        composeRule.onNodeWithText("Today follows your recovery", substring = true).assertDoesNotExist()
        composeRule.onNode(hasText("Thursday") and hasText("Stays gentle")).assertExists()
    }

    @Test
    fun afterPain_theWeeksOwnAdviceStays() {
        val advice = "Keep training gentle and pain-free while you recover."
        state = state.copy(weeklyPlan = state.weeklyPlan!!.copy(focus = advice), todayActivities = listOf(gentle(RuleIds.PAIN_DELOAD)))
        show { Week(thursday) }

        composeRule.onNodeWithText(advice).assertIsDisplayed()
        composeRule.onNodeWithText("Today stays gentle. The other days show your usual week, and it can wait.").assertIsDisplayed()
    }

    @Test
    fun beforeThePlanIsReady_nothingIsClaimed() {
        state = MainUiState()
        show { Week(thursday) }
        composeRule.onNodeWithText("Weekly plan").assertIsDisplayed()
        composeRule.onNodeWithText("Today", substring = true).assertDoesNotExist()
    }

    // --- A day ---

    @Test
    fun aDay_opensToEachOfItsSessions_howHardAndHow() {
        show { Week(thursday) }
        composeRule.onNode(hasText("Sunday") and SemanticsMatcher("says what it opens") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open Sunday" }).performClick()

        for (title in listOf("Sunday", "Recovery", "Weekly review")) composeRule.onNode(hasText(title) and isHeading()).assertExists()
        for (words in listOf("Easy", "Walk, stretch, or rest based on how you feel.", "20 min", "Reflective", "Review trends and set next week focus.", "15 min")) {
            composeRule.onNodeWithText(words).assertExists()
        }
    }

    @Test
    fun minutes_moveByFive_saveAtOnce_andAreReadOut() {
        show { Week(thursday) }
        openDay("Monday")

        composeRule.onNodeWithContentDescription("Five minutes more steady cardio").performClick()
        composeRule.onNode(hasText("35 min") and SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)).assertExists()
        composeRule.onNodeWithContentDescription("Five minutes less steady cardio").performClick()
        composeRule.onNodeWithContentDescription("Five minutes less steady cardio").performClick()
        assertEquals(listOf("Mon-ZONE_2 35", "Mon-ZONE_2 30", "Mon-ZONE_2 25"), asked)
    }

    @Test
    fun quickPresses_allCount_beforeTheSavedPlanComesBack() {
        planComesBack = false
        show { Week(sunday) }
        openDay("Thursday")
        repeat(3) { composeRule.onNodeWithContentDescription("Five minutes more mobility").performClick() }
        composeRule.onNodeWithText("35 min").assertExists()
        composeRule.onNodeWithText("Log as done today").performClick()
        assertEquals(listOf("Thu-MOBILITY 25", "Thu-MOBILITY 30", "Thu-MOBILITY 35", "log MOBILITY 35"), asked)
    }

    @Test
    fun minutes_stopAtFive() {
        setMinutes("Thu-MOBILITY", 8)
        show { Week(sunday) }
        openDay("Thursday")
        composeRule.onNodeWithContentDescription("Five minutes less mobility").performClick().assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Five minutes more mobility").assertIsEnabled()
        assertEquals(listOf("Thu-MOBILITY 5"), asked)
    }

    @Test
    fun minutes_stopAt180() {
        setMinutes("Thu-MOBILITY", 178)
        show { Week(sunday) }
        openDay("Thursday")
        composeRule.onNodeWithContentDescription("Five minutes more mobility").performClick().assertIsNotEnabled()
        assertEquals(listOf("Thu-MOBILITY 180"), asked)
    }

    @Test
    fun loggingASession_takesItsMinutesAlong_andClosesTheDay() {
        show { Week(thursday) }
        openDay("Monday")
        composeRule.onNodeWithContentDescription("Five minutes more steady cardio").performClick()
        composeRule.onNodeWithText("Log as done today").performClick()

        assertEquals(listOf("Mon-ZONE_2 35", "log ZONE_2 35"), asked)
        composeRule.onNodeWithText("Log as done today").assertDoesNotExist()
    }

    @Test
    fun aDayWithTwoSessions_namesEachLogButton() {
        show { Week(thursday) }
        openDay("Sunday")
        composeRule.onNodeWithContentDescription("Log as done today, recovery").assertExists()
        composeRule.onNodeWithContentDescription("Log as done today, weekly review").performScrollTo().performClick()
        assertEquals(listOf("log REVIEW 15"), asked)
    }

    @Test
    fun anOpenDay_survivesRotation() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { Week(thursday) }
        openDay("Friday")
        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNode(hasText("Strength") and isHeading()).assertExists()
    }

    // --- Logging a session ---

    @Test
    fun aSession_savesAsShown_thenThePageLeaves() {
        show { Log() }

        composeRule.onNode(hasText("Log steady cardio") and isHeading()).assertExists()
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf("save ZONE_2 35 35 5 false", "done"), asked)
    }

    @Test
    fun aSecondPress_whileThePageFadesOut_savesNothing() {
        // A page on its way out can still be pressed, but its lifecycle has already stepped down.
        val page = object : LifecycleOwner { override val lifecycle = LifecycleRegistry(this) }
        composeRule.runOnUiThread { page.lifecycle.currentState = Lifecycle.State.RESUMED }
        leave = { page.lifecycle.currentState = Lifecycle.State.CREATED }
        show { CompositionLocalProvider(LocalLifecycleOwner provides page) { Log() } }

        repeat(2) { composeRule.onNodeWithText("Save").performClick() }
        assertEquals(listOf("save ZONE_2 35 35 5 false", "done"), asked)
    }

    @Test
    fun minutes_takeAnyNumber_byTypingOrByFives() {
        show { Log() }

        val field = composeRule.onNode(hasSetTextAction())
        field.performTextReplacement("42 min")
        composeRule.onNodeWithContentDescription("Five minutes more steady cardio").performClick()
        composeRule.onNodeWithText("Save").performClick()
        field.performTextReplacement("3")
        composeRule.onNodeWithContentDescription("Five minutes less steady cardio").performClick()
        composeRule.onNodeWithContentDescription("Five minutes less steady cardio").assertIsNotEnabled()
        composeRule.onNodeWithText("Save").performClick()
        field.performTextReplacement("")
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf(47, 0, 0).map { "save ZONE_2 35 $it 5 false" }, asked.filter { it.startsWith("save") })
    }

    @Test
    fun theMinuteButtons_sayWhereTheNumberIsNow() {
        show { Log() }
        composeRule.onNodeWithContentDescription("Five minutes more steady cardio").performClick()
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "40 min") and
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Five minutes more steady cardio"))).assertExists()
    }

    @Test
    fun effort_isOneNamedSlider_thatSaysItsNumber() {
        show { Log() }
        val slider = composeRule.onNodeWithContentDescription("Effort, 1 to 10")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(8f) }

        assertEquals("8 of 10", slider.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        composeRule.onNodeWithText("8 of 10").assertDoesNotExist() // seen, but heard only from the slider
        composeRule.onNodeWithText("Save").performClick()
        assertEquals("save ZONE_2 35 35 8 false", asked.first())
    }

    @Test
    fun pain_isOneSwitch_alwaysInView_andIsSaved() {
        show { Log() }
        val pain = composeRule.onNode(hasText("Pain or concerning symptoms") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        pain.assertIsDisplayed().assertIsOff().performClick().assertIsOn()
        composeRule.onNodeWithText("Save").performClick()
        assertEquals("save ZONE_2 35 35 5 true", asked.first())
    }

    @Test
    fun aSessionAlreadyLoggedToday_isSaidBeforeItIsSavedAgain() {
        show { Log(WorkoutType.REVIEW, alreadyLogged = true) }
        composeRule.onNodeWithText("Log weekly review").assertIsDisplayed()
        composeRule.onNodeWithText("You already logged weekly review today. Saving adds another session.").assertIsDisplayed()
    }

    @Test
    fun aFirstSession_hasNothingToWarnAbout() {
        show { Log() }
        composeRule.onNodeWithText("already logged", substring = true).assertDoesNotExist()
    }

    @Test
    fun whatWasEntered_survivesRotation() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { Log() }
        composeRule.onNode(hasSetTextAction()).performTextReplacement("12")
        composeRule.onNodeWithContentDescription("Effort, 1 to 10").performSemanticsAction(SemanticsActions.SetProgress) { it(9f) }
        composeRule.onNodeWithText("Pain or concerning symptoms").performClick()
        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("Save").performClick()
        assertEquals("save ZONE_2 35 12 9 true", asked.first())
    }

    // --- Large text, small phone ---

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // glyphs are really measured
    @Config(qualifiers = "w320dp-h900dp-xhdpi")
    fun atDoubleTextOnASmallPhone_theWeekAndADay_wrapBetweenWords() {
        show(fontScale = 2f) { Week(sunday) }

        val seen = mutableSetOf<String>()
        for (landmark in listOf("Weekly plan", "Wednesday", "Sunday", "Seek clinical guidance")) {
            composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(landmark, substring = true))
            seen += composeRule.wordsShownWhole()
        }
        assertTrue(seen.toString(), seen.containsAll(listOf("Wednesday", "Saturday", "Sunday")))
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Sunday"))
        openDay("Sunday")
        assertTrue("Log as done today" in composeRule.wordsShownWhole())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h900dp-xhdpi")
    fun atDoubleTextOnASmallPhone_theLogPage_wrapsBetweenWords() {
        show(fontScale = 2f) { Log(alreadyLogged = true) }
        val seen = composeRule.wordsShownWhole()
        assertTrue(seen.toString(), seen.containsAll(listOf("Log steady cardio", "Very easy", "Very hard", "Save")))
    }
}
