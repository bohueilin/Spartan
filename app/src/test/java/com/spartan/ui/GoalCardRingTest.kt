package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.domain.engine.Goal
import com.spartan.domain.engine.GoalBaselines
import com.spartan.domain.engine.GoalEngine
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.GoalProgress
import com.spartan.domain.engine.GoalStatus
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.OneShotKey
import com.spartan.ui.screens.GOAL_RING_STROKE
import com.spartan.ui.screens.GoalCard
import com.spartan.ui.screens.GoalWizardSheet
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.habitSessionsThisWeek
import com.spartan.ui.screens.progressReadings
import com.spartan.ui.theme.SpartanTheme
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
import java.time.LocalDate

/**
 * The goal card: a habit goal's ring says the real, uncapped count (and before the first session,
 * what is to go, never a big 0), and the count is said once; an outcome goal's ring states its real
 * share of the way to the goal in words that cannot be read as the metric, and no words ever cross
 * the ring's stroke at 100% or 200% text; retiring asks first; with no goal the card's one button
 * opens the wizard, and a paused goal can be resumed. No state is taller than 160dp at normal text.
 * A plain Application keeps app start-up out of UI tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GoalCardRingTest {

    private val composeRule = createComposeRule()

    /** As in CalmThemeTest: release-variant unit tests have no ui-test-manifest activity entry. */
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

    private val today = LocalDate.now().toEpochDay()

    private val buttons = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    /** "2 of 3", "7 of 5", "3 to go": a statement of this week's session count. */
    private val weeklyCount = Regex("""\b\d+ of \d+\b|\b\d+ to go\b""")

    /** Every text and content description: as TalkBack hears them (merged), or as drawn (unmerged). */
    private fun strings(unmerged: Boolean): List<String> =
        composeRule.onAllNodes(SemanticsMatcher("any node") { true }, useUnmergedTree = unmerged).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } +
                node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
        }

    private fun showGoalCard(
        state: MainUiState,
        onOpenWizard: (GoalPreset?) -> Unit = {},
        onAbandon: (String) -> Unit = {},
        onResume: (String) -> Unit = {},
    ) {
        composeRule.setContent {
            SpartanTheme {
                GoalCard(state, LocalDate.now(), onOpenWizard, onAbandon, onResume)
            }
        }
    }

    /** The goal card in a 312dp column (a 360dp phone less its gutters) at a font scale that can change. */
    private fun showGoalCardAt(state: MainUiState, fontScale: () -> Float) {
        composeRule.setContent {
            SpartanTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale())) {
                    Box(Modifier.width(312.dp)) { GoalCard(state, LocalDate.now(), onOpenWizard = {}, onAbandon = {}, onResume = {}) }
                }
            }
        }
    }

    /** The ring's own square: its canvas, the one node carrying [OneShotKey]. */
    private fun ringBounds(): Rect =
        composeRule.onNode(SemanticsMatcher.keyIsDefined(OneShotKey), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun drawnBounds(text: String): Rect = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    /** True when [box] lies wholly inside the ring's inner circle (inside its stroke). */
    private fun insideTheStroke(box: Rect, ring: Rect): Boolean {
        val inner = ring.width / 2 - with(composeRule.density) { GOAL_RING_STROKE.toPx() }
        return listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight).all { (it - ring.center).getDistance() <= inner + 0.5f }
    }

    private fun fitness(target: Double) =
        Goal("g", GoalType.FITNESS, targetValue = target, baselineValue = 62.0, startEpochDay = today - 7, targetEpochDay = today + 21)

    @Test
    fun habitGoal_ringSaysTheUncappedCount_once_besideItsTargetStatusAndContext() {
        // Resting HR 60.5 bpm this week against a 62 bpm baseline: the engine's real context note.
        val restingHr = (0..6).map { MetricReading(MetricType.RESTING_HEART_RATE, 60.5, LocalDate.ofEpochDay(today - it)) }
        val progress = GoalEngine.progress(fitness(5.0), restingHr, today, trainingSessionsThisWeek = 7)
        showGoalCard(MainUiState(activeGoal = fitness(5.0), goalProgress = progress))

        // Not "5 of 5": the ring is full, but the words count every session.
        composeRule.onNodeWithContentDescription("7 of 5 in the last 7 days").assertExists()
        composeRule.onNodeWithText("Get fitter").assertExists()
        composeRule.onNodeWithText("5 training sessions a\u00a0week").assertExists()
        composeRule.onNodeWithText("On track. Resting HR down 1.5 bpm since your goal started").assertExists()
        composeRule.onNodeWithText("baseline", substring = true).assertDoesNotExist()
        // The engine's summary repeats the count, so the card leaves it out.
        composeRule.onNodeWithText(progress.summary, substring = true).assertDoesNotExist()
        val spoken = strings(unmerged = false)
        assertEquals(spoken.toString(), listOf("7 of 5 in the last 7 days"), spoken.filter { weeklyCount.containsMatchIn(it) })
    }

    @Test
    fun habitGoal_beforeTheFirstSession_saysWhatIsToGo_once_neverZeroOf() {
        // No readings this week, so the engine has no context note either.
        val progress = GoalEngine.progress(fitness(3.0), emptyList(), today)
        showGoalCard(MainUiState(activeGoal = fitness(3.0), goalProgress = progress))

        composeRule.onNodeWithContentDescription("None logged in the last 7 days, 3 to go").assertExists()
        val spoken = strings(unmerged = false)
        assertEquals(spoken.toString(), listOf("None logged in the last 7 days, 3 to go"), spoken.filter { weeklyCount.containsMatchIn(it) })
        // Neither TalkBack nor the screen says "0 of 3", nor shows a lone 0.
        (spoken + strings(unmerged = true)).forEach { assertFalse(it, it.contains("0 of")) }
        composeRule.onNodeWithText("0", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Keep going", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("On track", substring = true).assertDoesNotExist()
    }

    @Test
    fun habitGoal_creditsACheckOffAndALogOnDifferentDays() {
        // A check-off four days ago and a workout logged two days ago (as ProgressScreenTest shows them).
        val sessions = habitSessionsThisWeek(mapOf(today - 4 to 1), mapOf(today - 2 to 1), today)
        showGoalCard(MainUiState(activeGoal = fitness(3.0), goalProgress = GoalEngine.progress(fitness(3.0), emptyList(), today, trainingSessionsThisWeek = sessions)))

        val spoken = strings(unmerged = false)
        assertEquals(spoken.toString(), listOf("2 of 3 in the last 7 days"), spoken.filter { weeklyCount.containsMatchIn(it) })
        composeRule.onNodeWithText("2", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("of 3", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("On track").assertExists()
        composeRule.onNodeWithText("Keep going", substring = true).assertDoesNotExist()
    }

    @Test
    fun habitGoal_aCheckedAndDebriefedSessionCountsOnce() {
        // Checked off and debriefed today: in both sources, one session.
        val sessions = habitSessionsThisWeek(mapOf(today to 1), mapOf(today to 1), today)
        showGoalCard(MainUiState(activeGoal = fitness(3.0), goalProgress = GoalEngine.progress(fitness(3.0), emptyList(), today, trainingSessionsThisWeek = sessions)))

        val spoken = strings(unmerged = false)
        assertEquals(spoken.toString(), listOf("1 of 3 in the last 7 days"), spoken.filter { weeklyCount.containsMatchIn(it) })
        composeRule.onNodeWithText("Keep going").assertExists()
        (spoken + strings(unmerged = true)).forEach { assertFalse(it, it.contains("2 of 3")) }
    }

    @Test
    fun aNewHabitGoalDoesNotEarnAStatusJustBecauseItIsNew() {
        val goal = fitness(3.0).copy(startEpochDay = today)
        showGoalCard(MainUiState(activeGoal = goal, goalProgress = GoalEngine.progress(goal, emptyList(), today)))

        composeRule.onNodeWithContentDescription("None logged in the last 7 days, 3 to go").assertExists()
        composeRule.onNodeWithText("On track", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Keep going", substring = true).assertDoesNotExist()
    }

    @Test
    fun sleepGoal_waitsForANewNightBeforeShowingPaceOrADelta() {
        val goal = Goal("g", GoalType.SLEEP_RECOVERY, 5.0, 81.0, today, today + 14)
        val history = (0..13).map {
            MetricReading(MetricType.SLEEP_PERFORMANCE, if (it < 7) 80.0 else 82.0, LocalDate.ofEpochDay(today - it))
        }
        val nextDay = today + 1
        assertTrue(goal.progressReadings(history, nextDay).isEmpty())
        val updated = history + MetricReading(MetricType.SLEEP_PERFORMANCE, 87.0, LocalDate.ofEpochDay(nextDay))
        assertEquals(updated, goal.progressReadings(updated, nextDay))
        val progress = GoalEngine.progress(goal, goal.progressReadings(history, today), today)
        showGoalCard(MainUiState(activeGoal = goal, goalProgress = progress))

        composeRule.onNodeWithText("Sleep better", substring = true).assertExists()
        composeRule.onNodeWithText("Your starting average is set. Check back after your next recorded night.").assertExists()
        composeRule.onNodeWithText("On track", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Keep going", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("since your goal started", substring = true).assertDoesNotExist()
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(OneShotKey), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun oneLateWeightEntryIsABaselineEvenWhenRepeatedOrMixedWithOtherMetrics() {
        val goal = Goal("g", GoalType.WEIGHT_LOSS, 6.0, 78.0, today - 3, today + 25)
        val first = MetricReading(MetricType.WEIGHT, 78.0, LocalDate.ofEpochDay(today - 2))
        val entries = listOf(
            first, first.copy(value = 78.1), first.copy(recordedAt = LocalDate.ofEpochDay(today + 1)),
            MetricReading(MetricType.SLEEP_PERFORMANCE, 80.0, LocalDate.ofEpochDay(today)),
        )
        assertTrue(goal.progressReadings(entries, today).isEmpty())
        val updated = entries + first.copy(value = 77.5, recordedAt = LocalDate.ofEpochDay(today))
        assertEquals(updated, goal.progressReadings(updated, today))
        val progress = GoalEngine.progress(goal, goal.progressReadings(entries, today), today)
        showGoalCard(MainUiState(activeGoal = goal, goalProgress = progress))
        composeRule.onNodeWithText("Log your weight on another day to see how it changes.").assertExists()
        composeRule.onNodeWithText("On track", substring = true).assertDoesNotExist()
    }

    @Test
    fun oldHistoryDoesNotClaimAHabitChangeButTheRollingCountIsPreserved() {
        val goal = fitness(3.0).copy(startEpochDay = today - 1)
        val entries = listOf(MetricReading(MetricType.RESTING_HEART_RATE, 60.0, LocalDate.ofEpochDay(today - 1)))
        val progress = GoalEngine.progress(goal, goal.progressReadings(entries, today), today, trainingSessionsThisWeek = 1)
        assertEquals(1, progress.sessionsThisWeek)
        assertEquals(null, progress.contextNote)
        val updated = entries + MetricReading(MetricType.RESTING_HEART_RATE, 61.0, LocalDate.ofEpochDay(today))
        assertEquals(updated, goal.progressReadings(updated, today))
    }

    @Test
    fun outcomeGoal_keepsItsSummary_andItsRealShare_withoutAWeeklyCount() {
        val summary = "3.0 of 6 lb down, 3 wk left"
        showGoalCard(
            MainUiState(
                activeGoal = Goal("g", GoalType.WEIGHT_LOSS, targetValue = 6.0, baselineValue = 80.0, startEpochDay = today - 7, targetEpochDay = today + 21),
                goalProgress = GoalProgress(fraction = 0.5, timeFraction = 0.25, onTrack = true, summary = summary),
            ),
        )

        composeRule.onNodeWithText("Lose weight").assertExists()
        composeRule.onNodeWithText("6 lb to lose").assertExists()
        composeRule.onNodeWithText("On track. $summary").assertExists()
        // "50% there", never a bare "of target" that could be read as the metric itself.
        composeRule.onNodeWithContentDescription("50% of the way to your goal").assertExists()
        composeRule.onNodeWithText("there", useUnmergedTree = true).assertExists()
        (strings(unmerged = false) + strings(unmerged = true)).forEach { assertFalse(it, it.contains("of target") || it.contains("of your target")) }
        composeRule.onNodeWithText("this week", substring = true).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("this week", substring = true).assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // glyphs are really measured
    @Config(qualifiers = "w360dp-h2000dp")
    fun outcomeWords_neverCrossTheRingStroke_at100And200PercentText() {
        var scale by mutableFloatStateOf(1f)
        val weight = Goal("g", GoalType.WEIGHT_LOSS, targetValue = 6.0, baselineValue = 80.0, startEpochDay = today - 7, targetEpochDay = today + 21)
        showGoalCardAt(MainUiState(activeGoal = weight, goalProgress = GoalProgress(fraction = 0.5, timeFraction = 0.25, onTrack = true, summary = "3.0 of 6 lb down, 3 wk left"))) { scale }

        for (fontScale in listOf(1f, 2f)) {
            scale = fontScale
            composeRule.waitForIdle()
            val ring = ringBounds()
            val caption = drawnBounds("there")
            assertTrue("at ${fontScale}x: caption $caption is really measured", caption.width > 0f && caption.height > 0f)
            assertTrue("at ${fontScale}x: caption $caption, ring $ring", insideTheStroke(caption, ring))
            assertTrue("at ${fontScale}x: numeral ${drawnBounds("50%")}, ring $ring", insideTheStroke(drawnBounds("50%"), ring))
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // glyphs are really measured
    @Config(qualifiers = "w360dp-h2000dp")
    fun habitCaptions_stayInsideTheRingStroke_at100And200PercentText() {
        var scale by mutableFloatStateOf(1f)
        val goal = fitness(5.0)
        showGoalCardAt(MainUiState(activeGoal = goal, goalProgress = GoalEngine.progress(goal, emptyList(), today))) { scale }

        for (fontScale in listOf(1f, 2f)) {
            scale = fontScale
            composeRule.waitForIdle()
            val ring = ringBounds()
            assertTrue("at ${fontScale}x: to go ${drawnBounds("to go")}, ring $ring", insideTheStroke(drawnBounds("to go"), ring))
            assertTrue("at ${fontScale}x: numeral ${drawnBounds("5")}, ring $ring", insideTheStroke(drawnBounds("5"), ring))
        }
    }

    @Test
    fun outcomeGoal_withNoReadings_claimsNoStatus_andSaysHowToGetData() {
        val sleep = Goal("g", GoalType.SLEEP_RECOVERY, targetValue = 10.0, baselineValue = null, startEpochDay = today, targetEpochDay = today + 28)
        showGoalCard(MainUiState(activeGoal = sleep, goalProgress = GoalEngine.progress(sleep, emptyList(), today)))

        composeRule.onNodeWithText("On track", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Keep going", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Import your WHOOP export with sleep performance from the last 7 days.").assertExists()
    }

    @Test
    fun pausedSleepGoalWithoutReadings_keepsItsRelativeTarget() {
        val paused = Goal("g", GoalType.SLEEP_RECOVERY, 13.333, null, today, today + 21, GoalStatus.PAUSED)
        showGoalCard(MainUiState(pausedGoal = paused))
        composeRule.onNodeWithText("Sleep better").assertExists()
        composeRule.onNodeWithText("Paused. About 13% above your starting average").assertExists()
        composeRule.onNodeWithText("Resume").assertExists()
    }

    @Test
    @Config(qualifiers = "w411dp-h1500dp")
    fun sleepWizardWithoutHistory_stepperAndPreviewDescribeTheSavedGain() {
        var saved: Double? = null
        composeRule.setContent {
            SpartanTheme {
                GoalWizardSheet(
                    state = MainUiState(), initialPreset = GoalPreset.SLEEP_BETTER,
                    onStart = { _, gain, _, _ -> saved = gain }, onCustomGoal = {}, onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Sleep better").performClick()
        composeRule.onNodeWithText("About 13% above your starting average").assertExists()
        composeRule.onNodeWithText("85%", substring = true).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Raise the target").performClick()
        composeRule.onNodeWithText("About 20% above your starting average").assertExists()
        repeat(2) { composeRule.onNodeWithText("Next").performClick() }
        composeRule.onNodeWithText("about 20% above your starting average", substring = true).assertExists()
        composeRule.onNodeWithText("Start this plan").performClick()
        assertEquals(20.0, saved)
    }

    @Test
    @Config(qualifiers = "w411dp-h1500dp")
    fun personalWorkoutAverage_isNotLabelledAsSampleWhenTheWearableFeedIsMock() {
        val state = MainUiState(
            whoopIsMock = true,
            signals = SignalEngine.signals(listOf(MetricReading(MetricType.RECOVERY_SCORE, 55.0, LocalDate.now()))),
            goalBaselines = GoalBaselines(trainingSessionsPerWeek = 2.0),
        )
        composeRule.setContent {
            SpartanTheme {
                GoalWizardSheet(
                    state = state, initialPreset = GoalPreset.GET_FITTER,
                    onStart = { _, _, _, _ -> }, onCustomGoal = {}, onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Get fitter").performClick()
        composeRule.onNodeWithText("one more than your usual 2", substring = true).assertExists()
        composeRule.onNodeWithText("your own recent average", substring = true).assertExists()
        composeRule.onNodeWithText("sample data", substring = true, ignoreCase = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun weightGoalWithoutPersonalReadings_pointsToManualEntry() {
        val goal = Goal("g", GoalType.WEIGHT_LOSS, 4.0, null, today, today + 28)
        showGoalCard(MainUiState(activeGoal = goal, goalProgress = GoalEngine.progress(goal, emptyList(), today)))

        composeRule.onNodeWithText("On track", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Keep going", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("In Insights, open Lab results and body to log your weight.").assertExists()
    }

    @Test
    fun aGoalJustMeasured_withNothingGainedYet_showsNoRing_ratherThanAZero() {
        val weight = Goal("g", GoalType.WEIGHT_LOSS, targetValue = 6.0, baselineValue = 80.0, startEpochDay = today - 7, targetEpochDay = today + 21)
        val up = GoalEngine.progress(weight, listOf(MetricReading(MetricType.WEIGHT, 80.5, LocalDate.ofEpochDay(today))), today)
        showGoalCard(MainUiState(activeGoal = weight, goalProgress = up))

        composeRule.onNodeWithText("lb up since your goal started", substring = true).assertExists()
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(OneShotKey), useUnmergedTree = true).assertCountEquals(0)
        composeRule.onNodeWithText("0%", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    // --- What can be done with a goal ---

    @Test
    fun noGoal_theCardHoldsExactlyOneButton_thatOpensTheWizard() {
        val opened = mutableListOf<GoalPreset?>()
        showGoalCard(MainUiState(), onOpenWizard = { opened += it })

        composeRule.onNodeWithText("Pick one goal").assertExists()
        composeRule.onAllNodes(buttons).assertCountEquals(1)
        composeRule.onNodeWithText("Choose a goal").performClick()
        // A fresh wizard, not pre-selected on any preset.
        assertEquals(listOf<GoalPreset?>(null), opened)
    }

    @Test
    fun aPausedGoal_isResumed_orReplacedByANewOne() {
        val resumed = mutableListOf<String>()
        val opened = mutableListOf<GoalPreset?>()
        val paused = fitness(3.0).copy(id = "paused", status = GoalStatus.PAUSED)
        showGoalCard(MainUiState(pausedGoal = paused), onOpenWizard = { opened += it }, onResume = { resumed += it })

        composeRule.onNodeWithText("Paused. 3 training sessions a\u00a0week").assertExists()
        composeRule.onNodeWithText("Resume").performClick()
        composeRule.onNodeWithText("Set a new goal").performClick()
        assertEquals(listOf("paused"), resumed)
        assertEquals(listOf<GoalPreset?>(null), opened)
    }

    @Test
    fun changeGoal_opensTheWizardOnTheGoalsOwnPreset() {
        val opened = mutableListOf<GoalPreset?>()
        showGoalCard(MainUiState(activeGoal = fitness(3.0)), onOpenWizard = { opened += it })
        composeRule.onNodeWithText("Change goal").performClick()
        assertEquals(listOf<GoalPreset?>(GoalPreset.GET_FITTER), opened)
    }

    @Test
    fun retireGoal_asksFirst_andBackingOutKeepsTheGoal() {
        val retired = mutableListOf<String>()
        showGoalCard(MainUiState(activeGoal = fitness(3.0)), onAbandon = { retired += it })

        composeRule.onNodeWithText("Retire goal").performClick()
        composeRule.onNodeWithText("Retire this goal?").assertExists()
        composeRule.onNodeWithText("Your plan stops leaning toward it. Everything you've done and logged stays.").assertExists()
        composeRule.onNodeWithText("Keep it").performClick()
        composeRule.onNodeWithText("Retire this goal?").assertDoesNotExist()
        assertEquals(emptyList<String>(), retired)

        composeRule.onNodeWithText("Retire goal").performClick()
        composeRule.onNode(hasText("Retire goal") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf("g"), retired)
        composeRule.onNodeWithText("Retire this goal?").assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // glyphs are really measured
    @Config(qualifiers = "w411dp-h900dp-xhdpi")
    fun atNormalText_noStateIsTallerThan160dp() {
        val sleep = Goal("g", GoalType.SLEEP_RECOVERY, targetValue = 10.0, baselineValue = 78.0, startEpochDay = today - 7, targetEpochDay = today + 21)
        val nights = (0..6).map { MetricReading(MetricType.SLEEP_PERFORMANCE, 82.0, LocalDate.ofEpochDay(today - it)) }
        val restingHr = (0..6).map { MetricReading(MetricType.RESTING_HEART_RATE, 60.5, LocalDate.ofEpochDay(today - it)) }
        val states = mapOf(
            "no goal" to MainUiState(),
            "paused" to MainUiState(pausedGoal = fitness(3.0)),
            "habit with context" to MainUiState(activeGoal = fitness(3.0), goalProgress = GoalEngine.progress(fitness(3.0), restingHr, today, trainingSessionsThisWeek = 2)),
            "sleep" to MainUiState(activeGoal = sleep, goalProgress = GoalEngine.progress(sleep, nights, today), signals = SignalEngine.signals(nights)),
            "sleep, no new night" to MainUiState(activeGoal = sleep, goalProgress = GoalEngine.progress(sleep, emptyList(), today)),
        )
        var shown by mutableStateOf(MainUiState())
        composeRule.setContent {
            SpartanTheme { Box(Modifier.width(371.dp).testTag("card")) { GoalCard(shown, LocalDate.now(), onOpenWizard = {}, onAbandon = {}, onResume = {}) } }
        }
        for ((name, state) in states) {
            shown = state
            composeRule.waitForIdle()
            val height = with(composeRule.density) { composeRule.onNodeWithTag("card").fetchSemanticsNode().size.height.toDp() }
            assertTrue("$name is $height tall", height <= 160.dp)
        }
    }
}
