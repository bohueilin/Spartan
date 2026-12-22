package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.spartan.R
import com.spartan.data.local.UserProfileEntity
import com.spartan.domain.engine.Goal
import com.spartan.domain.engine.GoalEngine
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.ProjectionEngine
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.WeeklyReviewSummary
import com.spartan.ui.screens.DAY_CHECK_MILLIS
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.ProgressScreen
import com.spartan.ui.screens.habitSessionsThisWeek
import com.spartan.ui.screens.rememberCurrentDay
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
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The whole Progress screen with spec §1's real week: with no goal the goal hero comes first and
 * its setup is the action, the week stats follow as context under a header that does not repeat
 * the rolling dates, projections stay off the screen, and a trend row opens its metric and tells TalkBack where
 * it goes; with a habit goal its weekly count is said once, in the hero, and the active days once,
 * on their tile; and the day the week is read from follows the clock past midnight. A tall window
 * composes every item of the list at once.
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

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** Seven daily readings ending two days ago, as when the newest WHOOP data is from Friday. */
    private fun signal(metric: MetricType, low: Double, high: Double, vararg values: Double): Signal {
        val newest = LocalDate.now().minusDays(2)
        val dates = values.indices.map { newest.minusDays((values.size - 1 - it).toLong()) }
        return Signal(metric, values.last(), values.toList(), low, high, SignalPosition.WITHIN, dates)
    }

    private val state = MainUiState(
        profile = UserProfileEntity(),
        whoopIsMock = false,
        consistencyDays7 = 1,
        consistencyFlags = listOf(false, false, false, false, false, false, true),
        signals = listOf(
            signal(MetricType.RECOVERY_SCORE, 49.0, 78.0, 52.0, 58.0, 61.0, 81.0, 59.0, 63.0, 64.0),
            signal(MetricType.HRV_RMSSD, 28.0, 38.0, 29.0, 30.0, 31.0, 30.0, 32.0, 31.0, 33.0),
            signal(MetricType.SLEEP_PERFORMANCE, 73.0, 83.0, 78.0, 80.0, 77.0, 79.0, 76.0, 78.0, 77.0),
        ),
        projections = ProjectionEngine().project(66.0, 33.0, 64, 1),
        review = WeeklyReviewSummary(
            adherencePercent = 0, zone2Minutes = 0, strengthSessions = 0,
            latestWeight = null, sevenDayWeightAverage = null, latestRhr = null, sevenDayRhrAverage = null,
            latestBp = null, latestFastingGlucose = null,
            improved = listOf("You collected data to make next week more informed."),
            needsAttention = listOf("No changes suggested for your activity plan."),
            nextWeekFocus = "Keep the parts of your routine that fit your week.",
        ),
    )

    private fun show(onOpenMetric: (MetricType) -> Unit = {}, state: MainUiState = this.state, fontScale: Float = 1f) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SpartanTheme {
                    ProgressScreen(
                        state = state,
                        onSaveGoal = { _, _, _ -> },
                        onAbandonGoal = {},
                        onDismissGoalNotice = {},
                        onOpenMetric = onOpenMetric,
                        onOpenTrainingWeek = {},
                    )
                }
            }
        }
    }

    private fun top(text: String) = composeRule.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    @Test
    fun noGoal_theGoalHeroComesFirst_andTheWeekIsContextBelowIt() {
        show()

        composeRule.onNodeWithText("Progress").assertExists()
        composeRule.onNodeWithText("Set one focused goal").assertExists()
        assertTrue(top("One focused goal shapes your week") < top("At a glance"))
        assertTrue(top("At a glance") < top("Consistency"))
        composeRule.onAllNodesWithText("Last 7 days", substring = true).assertCountEquals(1)
        composeRule.onNodeWithText("This week", substring = true).assertDoesNotExist()
        assertTrue(top("Consistency") < top("Weekly review"))
        composeRule.onNodeWithText("Avg sleep performance").assertExists()
        composeRule.onNodeWithText("Strength sessions").assertExists()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h1000dp")
    fun atDoubleText_theSevenDayRangeStaysTogether() {
        show(fontScale = 2f)

        val node = composeRule.onNodeWithText("Last 7 days", substring = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        val layout = results.single()
        val text = layout.layoutInput.text.text.replace('\u00a0', ' ')
        val today = LocalDate.now()
        val fmt = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
        val dates = "${today.minusDays(6).format(fmt)} – ${today.format(fmt)}"
        assertTrue(text, text.endsWith(dates))
        assertEquals(text, layout.getLineForOffset(text.indexOf(dates)), layout.getLineForOffset(text.lastIndex))
        assertTrue(text, !layout.hasVisualOverflow)
    }

    @Test
    fun unusableWearableHistory_showsNoSampleBadgeOrTrend() {
        val future = signal(MetricType.RECOVERY_SCORE, 40.0, 70.0, 55.0, 60.0)
            .copy(dates = listOf(LocalDate.now().plusDays(1), LocalDate.now().plusDays(2)))
        val invalid = signal(MetricType.HRV_RMSSD, 28.0, 38.0, Double.NaN, Double.POSITIVE_INFINITY)
        show(state = state.copy(whoopIsMock = true, signals = listOf(future, invalid)))

        composeRule.onNodeWithText("Avg recovery").assertDoesNotExist()
        composeRule.onNodeWithText("Avg HRV").assertDoesNotExist()
        composeRule.onNodeWithText("Your trends").assertDoesNotExist()
        composeRule.onNodeWithText("SAMPLE DATA").assertDoesNotExist()
    }

    @Test
    fun mixedHistory_usesTheLatestEligibleReadingInTheTrendAndMean() {
        val today = LocalDate.now()
        val recovery = signal(MetricType.RECOVERY_SCORE, 40.0, 70.0, 40.0, 60.0, Double.NaN, 99.0)
            .copy(dates = listOf(today.minusDays(2), today.minusDays(1), today, today.plusDays(1)))
        show(state = state.copy(whoopIsMock = true, signals = listOf(recovery)))

        composeRule.onNodeWithText("SAMPLE DATA").assertExists()
        composeRule.onNodeWithText("50%").assertExists()
        composeRule.onNode(hasText("60%", substring = true) and hasClickAction()).assertExists()
        composeRule.onNodeWithText("99%", substring = true).assertDoesNotExist()
    }

    @Test
    fun theReviewKeepsItsRealCopy_withoutPredictiveProjections() {
        show()

        composeRule.onNodeWithText(ProjectionEngine.DISCLAIMER).assertDoesNotExist()
        composeRule.onNodeWithText("Keep the parts of your routine that fit your week.").assertExists()
        composeRule.onNodeWithText("Where this can take you").assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.wellness_disclaimer)).assertDoesNotExist()
        // The projections say what their ranges are; no medical line rides along with them.
        composeRule.onNodeWithText("medical advice", substring = true).assertDoesNotExist()
        // The training week is the last item, so nothing after it was missed.
        composeRule.onNodeWithText("Your training week").assertExists()
    }

    @Test
    fun sleepGoal_displaysRecordedAverageAndTargetAndCountsOnlyActualDays() {
        val today = LocalDate.now()
        val epoch = today.toEpochDay()
        val goal = Goal("sleep", GoalType.SLEEP_RECOVERY, 5.0, 80.0, epoch - 8, epoch + 20)
        val sleep = signal(MetricType.SLEEP_PERFORMANCE, 75.0, 85.0, 81.0, 83.0)
        val strain = signal(MetricType.DAY_STRAIN, 6.0, 10.0, 4.0, 9.0, 11.0)
        val readings = sleep.dates.zip(sleep.history) { date, value -> MetricReading(sleep.metric, value, date) }
        show(state = state.copy(
            activeGoal = goal,
            goalProgress = GoalEngine.progress(goal, readings, epoch),
            signals = listOf(sleep, strain),
        ))

        assertTrue(top("82% average") < top("At a glance"))
        composeRule.onNodeWithText("Goal 84% · 2 recorded nights").assertExists()
        composeRule.onNodeWithText("3 recorded days").assertExists()
        composeRule.onNodeWithText("Avg recovery").assertDoesNotExist()
        composeRule.onNodeWithText("Days with an action").assertExists()
        val weekday = today.format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))
        composeRule.onNodeWithContentDescription("$weekday, action completed", substring = true).assertExists()
    }

    @Test
    fun aTrendRow_opensItsMetric() {
        val opened = mutableListOf<MetricType>()
        show(onOpenMetric = { opened += it })

        composeRule.onNodeWithText("Your trends").assertExists()
        composeRule.onNode(hasText("HRV", substring = true) and hasClickAction()).performClick()
        assertEquals(listOf(MetricType.HRV_RMSSD), opened)
    }

    @Test
    fun aTrendRow_tellsTalkBackWhereItGoes() {
        show()

        val row = composeRule.onNode(hasText("HRV", substring = true) and hasClickAction()).fetchSemanticsNode()
        assertEquals(context.getString(R.string.checkin_open_metric, "HRV"), row.config[SemanticsActions.OnClick].label)
    }

    @Test
    fun aHabitGoal_isCountedOnceInTheHero_andTheActiveDaysOnceOnTheirTile() {
        val today = LocalDate.now().toEpochDay()
        val fitness = Goal("g", GoalType.FITNESS, targetValue = 3.0, baselineValue = 62.0, startEpochDay = today - 7, targetEpochDay = today + 21)
        show(state = state.copy(activeGoal = fitness, weeklyReviewDue = true, goalProgress = GoalEngine.progress(fitness, emptyList(), today, trainingSessionsThisWeek = 2)))

        val spoken = composeRule.onAllNodes(SemanticsMatcher("any node") { true }).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } +
                node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
        }
        assertEquals(spoken.toString(), listOf("2 of 3 in the last 7 days"), spoken.filter { Regex("""\b2 of 3\b""").containsMatchIn(it) })
        // Active on 1 of 7 days: the stat tile says it, and the Consistency card frames the run instead.
        assertEquals(spoken.toString(), listOf("1 of 7"), spoken.filter { Regex("""\b1 of (the last )?7\b""").containsMatchIn(it) })
        composeRule.onNodeWithText("Your activity streak has started.").assertExists()
        composeRule.onNodeWithText("Your weekly check-in").assertExists()
        composeRule.onNodeWithText("this week", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("goal session", substring = true).assertDoesNotExist()
    }

    @Test
    fun aHabitGoal_creditsSessionsOnDifferentDays_whileTheStripStillCountsDaysWithAnAction() {
        val today = LocalDate.now()
        val epoch = today.toEpochDay()
        val fitness = Goal("g", GoalType.FITNESS, targetValue = 3.0, baselineValue = 62.0, startEpochDay = epoch - 7, targetEpochDay = epoch + 21)
        // GoalCardRingTest's arrangement: a check-off four days ago and a workout logged two days ago.
        val sessions = habitSessionsThisWeek(mapOf(epoch - 4 to 1), mapOf(epoch - 2 to 1), epoch)
        show(state = state.copy(
            activeGoal = fitness,
            weeklyReviewDue = true,
            goalProgress = GoalEngine.progress(fitness, emptyList(), epoch, trainingSessionsThisWeek = sessions),
            // A logged workout never marks a day: only the check-off's day is active.
            consistencyDays7 = 1,
            consistencyFlags = listOf(false, false, true, false, false, false, false),
        ))

        val spoken = composeRule.onAllNodes(SemanticsMatcher("any node") { true }).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } +
                node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
        }
        // The screen states one session count, the ring's, and the active days once, on their tile.
        assertEquals(spoken.toString(), listOf("2 of 3 in the last 7 days"), spoken.filter { Regex("""\b\d+ of 3\b""").containsMatchIn(it) })
        assertEquals(spoken.toString(), listOf("1 of 7"), spoken.filter { Regex("""\b\d+ of (the last )?7\b""").containsMatchIn(it) })
        val fmt = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault())
        composeRule.onNodeWithContentDescription("${today.minusDays(4).format(fmt)}, action completed", substring = true).assertExists()
        composeRule.onNodeWithContentDescription("${today.minusDays(2).format(fmt)}, no action logged", substring = true).assertExists()
        composeRule.onNodeWithText("On track").assertExists()
        composeRule.onNodeWithText("Your weekly check-in").assertExists()
        composeRule.onNodeWithText("this week", substring = true).assertDoesNotExist()
    }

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
