package com.spartan.ui

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import java.time.format.TextStyle
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.local.UserProfileEntity
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.Goal
import com.spartan.domain.engine.GoalEngine
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.GoalProgress
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.PlanEngine
import com.spartan.domain.engine.ReviewEngine
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.WeeklyDecision
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.domain.model.TimeOfDay
import com.spartan.domain.model.WeeklyReviewSummary
import com.spartan.ui.screens.DAY_CHECK_MILLIS
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.ProgressScreen
import com.spartan.ui.screens.habitSessionsThisWeek
import com.spartan.ui.screens.rememberCurrentDay
import com.spartan.ui.theme.SpartanTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Progress answers one question, what the person did on the last seven days: the headline counts the
 * days, the week shows which ones, and until the first action there is one button, into today's plan.
 * Readings stay on Insights, so the sample label shows only when the goal itself carries one. The
 * weekly check-in, the goal's notice, the review and the way into the weekly plan each do what they
 * say, and the day the week is read from follows the clock past midnight.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h3200dp")
class ProgressScreenTest {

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

    private val today: LocalDate = LocalDate.now()
    private val epoch = today.toEpochDay()

    /** Everything the page asked for, in order. */
    private val asked = mutableListOf<String>()

    private val fitness = Goal("fit", GoalType.FITNESS, targetValue = 3.0, baselineValue = 62.0, startEpochDay = epoch - 7, targetEpochDay = epoch + 21)

    private fun week(vararg daysAgo: Int) = MainUiState(
        profile = UserProfileEntity(),
        weeklyPlan = PlanEngine().defaultPlan(emptyList()),
        consistencyDays7 = daysAgo.size,
        consistencyFlags = List(7) { 6 - it in daysAgo },
    )

    /** Daily readings, the newest [newestDaysAgo] days old. */
    private fun signal(metric: MetricType, newestDaysAgo: Long, vararg values: Double): Signal {
        val dates = values.indices.map { today.minusDays(newestDaysAgo + values.lastIndex - it) }
        return Signal(metric, values.last(), values.toList(), null, null, SignalPosition.LEARNING, dates)
    }

    private fun MainUiState.withGoal(goal: Goal, progress: GoalProgress) = copy(activeGoal = goal, goalProgress = progress)

    private fun show(state: MainUiState, fontScale: Float = 1f) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SpartanTheme {
                    ProgressScreen(
                        state = state,
                        onSaveGoal = { _, _, _ -> },
                        onAbandonGoal = { asked += "retire $it" },
                        onDismissGoalNotice = { asked += "dismiss notice" },
                        onOpenTrainingWeek = { asked += "weekly plan" },
                        onStartGoalPlan = { preset, target, weeks, constraints -> asked += "start $preset $target $weeks $constraints" },
                        onWeeklyDecision = { asked += "decide $it" },
                        onOpenToday = { asked += "today" },
                        onOpenConnections = { asked += "connections" },
                    )
                }
            }
        }
    }

    private fun top(text: String) = composeRule.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    /** Every text and spoken description on the page, as TalkBack hears them. */
    private fun spoken(): List<String> =
        composeRule.onAllNodes(SemanticsMatcher("any node") { true }).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } +
                node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
        }.map { it.replace('\u00a0', ' ') }

    private fun assertOnPage(text: String) = assertEquals(spoken().toString(), 1, spoken().count { it == text })

    // --- The week ---

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun aWideWindow_putsTheWeekBesideTheGoalAndThePlan() {
        show(week(0, 2))
        val week = composeRule.onNodeWithContentDescription("An action on 2 of the", substring = true).getUnclippedBoundsInRoot()
        val plan = composeRule.onNodeWithText("Weekly plan").getUnclippedBoundsInRoot()
        assertTrue("$plan beside $week", plan.left >= week.right && maxOf(plan.bottom, week.bottom) <= 800.dp)
    }

    @Test
    fun nothingDoneYet_theWeekStartsWithTodaysPlan_onOneScreen() {
        show(week())

        assertOnPage("Your week starts with one action")
        assertOnPage("Check off one thing on Today and it shows up here.")
        composeRule.onNodeWithText("Open today's plan").performClick()
        assertEquals(listOf("today"), asked)
        // A 891dp phone less its status bar, tab bar and gesture area leaves about 750dp.
        val end = composeRule.onNodeWithText("Weekly plan").fetchSemanticsNode().boundsInRoot.bottom
        assertTrue("the page ends at $end", with(composeRule.density) { end.toDp().value } <= 750f)
    }

    @Test
    fun threeDays_theHeadlineCounts_andTheWeekNamesThem() {
        show(week(0, 2, 5))

        assertOnPage("An action on 3 of the last 7 days")
        assertOnPage("Missed days don't undo the rest.")
        composeRule.onNodeWithText("Open today's plan").assertDoesNotExist()
        val fmt = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault())
        val days = (6L downTo 0L).joinToString(". ") { ago ->
            "${today.minusDays(ago).format(fmt)}, ${if (ago in listOf(0L, 2L, 5L)) "action completed" else "no action logged"}"
        }
        composeRule.onNodeWithContentDescription(days).assertExists()
        // The large number is read out as the sentence, never as a bare "3".
        composeRule.onAllNodesWithText("3").assertCountEquals(0)
    }

    @Test
    fun theWeek_comesBeforeTheGoal_withOrWithoutOne() {
        show(week(0, 2))
        assertTrue(top("Missed days don't undo the rest.") < top("Pick one goal"))
        composeRule.onNodeWithText("Choose a goal").assertExists()
    }

    @Test
    fun theWeeklyPlan_looksTwoDaysAhead_butNotOnAGentleDay() {
        val tomorrow = today.plusDays(1).dayOfWeek
        val rest = DailyActivity(
            id = "s", title = "Take an easy walk", category = ActivityCategory.ZONE2, priority = ActivityPriority.RECOMMENDED, whyItMatters = "",
            estimatedMinutes = 15, intensity = Intensity.EASY, bestTimeOfDay = TimeOfDay.ANYTIME, ruleId = RuleIds.LOW_RECOVERY,
        )
        val name = tomorrow.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val ready = week(0).let { it.copy(todayActivities = listOf(rest), weeklyPlan = it.weeklyPlan!!.copy(workouts = listOf(it.weeklyPlan!!.workouts.first().copy(day = name)))) }
        var state by mutableStateOf(ready)
        composeRule.setContent { SpartanTheme { WeekAhead(state) } }
        assertEquals(1, spoken().count { it == name })
        composeRule.runOnIdle { state = ready.copy(todayActivities = listOf(rest.copy(ruleId = RuleIds.PAIN_DELOAD))) }
        composeRule.waitForIdle()
        assertEquals(0, spoken().count { it == name })
    }

    @Composable
    private fun WeekAhead(state: MainUiState) = ProgressScreen(
        state = state, onSaveGoal = { _, _, _ -> }, onAbandonGoal = {}, onDismissGoalNotice = {}, onOpenTrainingWeek = {},
        onStartGoalPlan = { _, _, _, _ -> }, onWeeklyDecision = {}, onOpenToday = {}, onOpenConnections = {},
    )

    @Test
    fun allSevenDays_theHeadlineSaysSo_andLeavesRoomForRest() {
        show(week(0, 1, 2, 3, 4, 5, 6))
        assertOnPage("An action on each of the last 7 days")
        assertOnPage("Rest days belong in a week too.")
    }

    @Test
    fun whileThePageLoads_itClaimsNothing() {
        show(MainUiState())
        assertOnPage("Your last 7 days")
        for (words in listOf("Open today's plan", "Pick one goal", "Weekly plan")) composeRule.onNodeWithText(words).assertDoesNotExist()
    }

    // --- Readings belong to Insights ---

    @Test
    fun noReadingShows_andNothingIsLabelledSample_untilTheGoalCarriesOne() {
        val sample = week(0).copy(
            whoopIsMock = true,
            signals = listOf(signal(MetricType.RECOVERY_SCORE, 0, 58.0, 61.0, 64.0), signal(MetricType.HRV_RMSSD, 0, 31.0, 33.0)),
        )
        show(sample)

        composeRule.onNodeWithText("Sample data").assertDoesNotExist()
        val readings = spoken().filter { Regex("""%|\bms\b|bpm|HRV|Recovery|recovery|average|trend""").containsMatchIn(it) }
        assertEquals(emptyList<String>(), readings.filterNot { it.startsWith("Today: ") })
    }

    @Test
    fun aGoalThatShowsASampleReading_isLabelled_andTheLabelOpensConnections() {
        val restingHr = (0..6).map { MetricReading(MetricType.RESTING_HEART_RATE, 60.5, today.minusDays(it.toLong())) }
        show(week(0).copy(whoopIsMock = true).withGoal(fitness, GoalEngine.progress(fitness, restingHr, epoch, trainingSessionsThisWeek = 2)))

        composeRule.onNodeWithText("Resting HR down 1.5 bpm since your goal started", substring = true).assertExists()
        composeRule.onNodeWithText("Sample data").performClick()
        assertEquals(listOf("connections"), asked)
    }

    @Test
    fun aSleepGoal_averagesOnlyTheNightsRecordedThisWeek() {
        val sleepGoal = Goal("sleep", GoalType.SLEEP_RECOVERY, 5.0, 80.0, epoch - 8, epoch + 20)
        // The third reading is not a number and the last is dated tomorrow: neither is a night this week.
        val nights = signal(MetricType.SLEEP_PERFORMANCE, -1, 81.0, 83.0, Double.NaN, 99.0)
        val readings = nights.dates.zip(nights.history).take(2).map { (date, value) -> MetricReading(nights.metric, value, date) }
        show(week(0).copy(signals = listOf(nights)).withGoal(sleepGoal, GoalEngine.progress(sleepGoal, readings, epoch)))

        composeRule.onNodeWithText("84% of your sleep need").assertExists()
        assertTrue(spoken().toString(), spoken().any { it.endsWith("Averaging 82% over 2 nights") })
        composeRule.onNodeWithText("99%", substring = true).assertDoesNotExist()
    }

    @Test
    fun afterAFailedSync_onlyAGoalThatShowsAReadingSaysSo() {
        val failed = week(0).copy(syncFailed = true)
        val sleepGoal = Goal("sleep", GoalType.SLEEP_RECOVERY, 5.0, 80.0, epoch - 8, epoch + 20)
        val readings = listOf(81.0, 83.0).mapIndexed { ago, value -> MetricReading(MetricType.SLEEP_PERFORMANCE, value, today.minusDays(ago.toLong())) }
        show(failed.copy(signals = listOf(signal(MetricType.SLEEP_PERFORMANCE, 0, 83.0, 81.0))).withGoal(sleepGoal, GoalEngine.progress(sleepGoal, readings, epoch)))

        composeRule.onNodeWithText("refresh WHOOP", substring = true).assertExists()
    }

    @Test
    fun afterAFailedSync_aPageWithoutReadingsHasNothingToWarnAbout() {
        show(week(0).copy(profile = null, syncFailed = true))
        composeRule.onNodeWithText("refresh WHOOP", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Pick one goal").assertExists()
    }

    // --- The goal ---

    @Test
    fun aHabitGoal_isCountedOnce_andSoAreTheDays() {
        // A check-off four days ago and a workout logged two days ago: only the check-off marks a day.
        val sessions = habitSessionsThisWeek(mapOf(epoch - 4 to 1), mapOf(epoch - 2 to 1), epoch)
        show(week(4).copy(weeklyReviewDue = true).withGoal(fitness, GoalEngine.progress(fitness, emptyList(), epoch, trainingSessionsThisWeek = sessions)))

        val spoken = spoken()
        assertEquals(spoken.toString(), listOf("2 of 3 in the last 7 days"), spoken.filter { Regex("""\b\d+ of 3\b""").containsMatchIn(it) })
        assertEquals(spoken.toString(), listOf("An action on 1 of the last 7 days"), spoken.filter { Regex("""\b\d+ of (the last )?7\b""").containsMatchIn(it) })
        composeRule.onNodeWithText("this week", substring = true).assertDoesNotExist()
    }

    @Test
    fun choosingAGoal_startsItWithWhatTheWizardWasTold_andClosesTheWizard() {
        show(week(0))
        composeRule.onNodeWithText("Choose a goal").performClick()
        composeRule.onNodeWithText("Get fitter").performClick()
        while (composeRule.onAllNodesWithText("Next").fetchSemanticsNodes().isNotEmpty()) composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Start this plan").performClick()

        val start = asked.single()
        assertTrue(start, start.startsWith("start ${GoalPreset.GET_FITTER} ") && start.endsWith(" ${PlanConstraints()}"))
        composeRule.onNodeWithText("Start this plan").assertDoesNotExist()
    }

    @Test
    fun theGoalsNotice_isAnnounced_andGoesWhenRead() {
        show(week(0).copy(goalNotice = "Goal set. The weekly plan now leans toward it."))

        composeRule.onNode(
            hasText("Goal set. The weekly plan now leans toward it.") and
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
        ).assertExists()
        composeRule.onNodeWithText("Got it").performClick()
        assertEquals(listOf("dismiss notice"), asked)
    }

    // --- Weekly check-in ---

    private fun showCheckIn() = show(week(0).copy(weeklyReviewDue = true).withGoal(fitness, GoalEngine.progress(fitness, emptyList(), epoch, trainingSessionsThisWeek = 2)))

    @Test
    fun whenTheWeekIsUp_theCheckInComesBeforeTheGoal_andKeepAndPauseAreRecorded() {
        showCheckIn()

        assertTrue(top("How should next week go?") < top("Change goal"))
        composeRule.onNodeWithText("Keep it").performClick()
        composeRule.onNodeWithText("Pause").performClick()
        assertEquals(listOf("decide ${WeeklyDecision.KEEP}", "decide ${WeeklyDecision.PAUSE}"), asked)
    }

    @Test
    fun changeIt_opensTheWizard_andRecordsNothing_soBackingOutLeavesTheCheckIn() {
        showCheckIn()

        composeRule.onAllNodesWithText("Sleep better").assertCountEquals(0)
        composeRule.onNodeWithText("Change it").performClick()
        // The wizard is the only place that names a goal other than the person's own.
        composeRule.onAllNodesWithText("Sleep better").assertCountEquals(1)
        assertEquals(emptyList<String>(), asked)
        composeRule.onNodeWithText("How should next week go?").assertExists()
    }

    @Test
    fun beforeTheWeekIsUp_nothingAsks() {
        show(week(0).withGoal(fitness, GoalEngine.progress(fitness, emptyList(), epoch, trainingSessionsThisWeek = 2)))
        composeRule.onNodeWithText("How should next week go?").assertDoesNotExist()
    }

    // --- Weekly review ---

    private fun review(strength: Int = 0, needsAttention: List<String> = listOf(ReviewEngine.NOTHING_NEEDS_ATTENTION), fromReflections: List<String> = emptyList()) =
        WeeklyReviewSummary(
            adherencePercent = 0, zone2Minutes = 0, strengthSessions = strength,
            latestWeight = 80.0, sevenDayWeightAverage = 81.0, latestRhr = 60.0, sevenDayRhrAverage = 61.0,
            latestBp = "118/76", latestFastingGlucose = 95.0,
            improved = listOf("You collected data to make next week more informed."), needsAttention = needsAttention,
            nextWeekFocus = "Keep the parts of your routine that fit your week.", fromReflections = fromReflections,
        )

    @Test
    fun theReview_readsOneRowAtATime_withEveryReflectionLine() {
        show(week(0).copy(review = review(strength = 2, needsAttention = listOf("Pain was reported."), fromReflections = listOf("Tough days came after short nights.", "Strong days came after long ones."))))

        val rows = listOf(
            listOf("For next week", "Keep the parts of your routine that fit your week."),
            listOf("What improved", "You collected data to make next week more informed."),
            listOf("Worth a look", "Pain was reported."),
            listOf("How your days felt", "Tough days came after short nights.\nStrong days came after long ones."),
            listOf("Strength sessions", "2"),
        )
        for (row in rows) composeRule.onNode(row.map { hasText(it) }.reduce(SemanticsMatcher::and)).assertExists()
        assertEquals(rows.map { it.first() }, rows.map { it.first() }.sortedBy(::top))
        // Blood pressure and the averages it carries are not this page's to show.
        assertEquals(emptyList<String>(), spoken().filter { "118" in it || "81" in it || "95" in it })
    }

    @Test
    fun aReviewWithNothingToRaise_leavesThoseRowsOut() {
        show(week(0).copy(review = review()))
        composeRule.onNodeWithText("What improved").assertExists()
        for (row in listOf("Worth a look", "How your days felt", "Strength sessions")) composeRule.onNodeWithText(row).assertDoesNotExist()
        composeRule.onNodeWithText("0").assertDoesNotExist()
    }

    @Test
    fun withoutAReview_thereIsNoEmptySection() {
        show(week(0))
        composeRule.onNodeWithText("Weekly review").assertDoesNotExist()
    }

    // --- Weekly plan ---

    @Test
    fun theWeeklyPlanRow_saysTodaysRealPlan_andOpensIt() {
        val steady = CoachingEngine().buildPlan(ReadinessSnapshot(epoch, recoveryScore = 60, band = ReadinessBand.fromRecovery(60)))
        show(week(0).copy(todayActivities = steady.activities, weeklyPlan = null)) // null: no weekly review on a Sunday
        composeRule.onNode(hasText("Weekly plan") and hasClickAction()).performClick()
        assertEquals(listOf("weekly plan"), asked)
        assertEquals("Today: steady cardio, 25 min", spoken().single { it.startsWith("Today: ") })
    }

    @Test
    fun beforeTodaysPlanIsReady_theWeeklyPlanRowClaimsNothing() {
        show(week(0))
        assertEquals(emptyList<String>(), spoken().filter { it.startsWith("Today: ") })
    }

    @Test
    fun onAGentleDay_nothingAsksForMore() {
        val rest = DailyActivity(
            id = "rest", title = "Rest", category = ActivityCategory.RECOVERY, priority = ActivityPriority.RECOMMENDED, whyItMatters = "",
            estimatedMinutes = 10, intensity = Intensity.REST, bestTimeOfDay = TimeOfDay.ANYTIME, ruleId = RuleIds.PAIN_DELOAD,
        )
        show(week().copy(todayActivities = listOf(rest)).withGoal(fitness, GoalEngine.progress(fitness, emptyList(), epoch)))

        composeRule.onNodeWithText("Today stays gentle").assertExists()
        assertEquals(emptyList<String>(), spoken().filter { "to go" in it || "Keep going" in it || it.startsWith("Today: ") })
    }

    // --- Large text, small phone ---

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // glyphs are really measured
    @Config(qualifiers = "w320dp-h900dp-xhdpi")
    fun atDoubleTextOnASmallPhone_wordsWrapWhole_andNothingIsCut() {
        val reviewed = review(strength = 2, needsAttention = listOf("Pain was reported."))
        show(
            week(0, 2).copy(review = reviewed, weeklyReviewDue = true, goalNotice = "Goal set. The weekly plan now leans toward it.")
                .withGoal(fitness, GoalEngine.progress(fitness, emptyList(), epoch, trainingSessionsThisWeek = 2)),
            fontScale = 2f,
        )

        val seen = mutableSetOf<String>()
        for (landmark in listOf("Progress", "Change it", "Retire goal", "Got it", "Worth a look", "Weekly plan")) {
            composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(landmark))
            seen += composeRule.wordsShownWhole()
        }
        assertTrue(seen.toString(), seen.containsAll(listOf("How should next week go?", "Retire goal", "Strength sessions", "Weekly plan")))
    }

    // --- Midnight ---

    @Test
    fun theDay_followsTheClockPastMidnight_whileTheScreenStaysOpen() {
        // The minute ticker never ends, so time moves only when the test says so.
        composeRule.mainClock.autoAdvance = false
        var clock = LocalDate.of(2026, 10, 25)
        composeRule.setContent { Text(rememberCurrentDay { clock }.toString()) }
        composeRule.onNodeWithText("2026-10-25").assertExists()

        clock = LocalDate.of(2026, 10, 26)
        composeRule.mainClock.advanceTimeBy(DAY_CHECK_MILLIS)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("2026-10-26").assertExists()
        composeRule.onNodeWithText("2026-10-25").assertDoesNotExist()
    }
}

/** Every text on screen, once none of them is cut off or breaks inside a word. Needs real glyphs ([GraphicsMode.Mode.NATIVE]). */
internal fun SemanticsNodeInteractionsProvider.wordsShownWhole(): List<String> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().map { node ->
        val layout = mutableListOf<TextLayoutResult>().also { node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(it) }.single()
        val text = layout.layoutInput.text.text
        assertFalse("cut off: $text", layout.didOverflowHeight || layout.multiParagraph.didExceedMaxLines)
        for (line in 0 until layout.lineCount - 1) {
            val end = layout.getLineEnd(line)
            assertTrue("\"$text\" breaks inside a word after \"${text.take(end)}\"", text[end - 1].isWhitespace() || text[end].isWhitespace())
        }
        text
}
