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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.R
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.CoachingOptions
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.engine.SuggestedAction
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.ui.components.ChartDrawSession
import com.spartan.ui.screens.DETAIL_MEANING_TAG
import com.spartan.ui.screens.HIDDEN_METRICS
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.MetricDetailScreen
import com.spartan.ui.theme.SpartanTheme
import org.junit.After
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
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One reading in detail: how far it is from the person's usual, and what fits today. The number leads
 * and is one spoken stop, an old reading says its day first and is never called today's, the chart is
 * one sentence, a suggestion can be added in one place only, and everything else waits in closed rows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h3000dp")
class MetricDetailScreenTest {

    private val composeRule = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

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

    @After
    fun forgetDrawnCharts() = ChartDrawSession.reset()

    private val now = LocalDate.now()

    private fun LocalDate.asWords(pattern: String) = format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))

    /** "Dec 12", with the year only when it is not this one. */
    private fun LocalDate.inShort() = asWords(if (year == now.year) "MMM d" else "MMM d, yyyy")

    /** One WHOOP reading a day, the last one [daysAgo] days before today. */
    private fun readings(type: MetricType, vararg values: Double, daysAgo: Long = 0, note: String = "WHOOP") =
        values.mapIndexed { i, v -> MetricReading(type, v, now.minusDays(daysAgo + values.size - 1 - i), note, id = i + 1L) }

    private val hrvAbove = readings(MetricType.HRV_RMSSD, 60.0, 62.0, 64.0, 66.0, 68.0, 80.0)
    private val hrvBelow = readings(MetricType.HRV_RMSSD, 60.0, 62.0, 64.0, 66.0, 68.0, 50.0)

    /** What the five days before the last one make usual, in both. */
    private val usual = "61 to 67 ms"

    // What the page's buttons were asked to do, in order.
    private val added = mutableListOf<Pair<SuggestedAction, MetricType>>()
    private val edited = mutableListOf<MetricReading>()
    private var addTaps = 0
    private var dataTaps = 0

    private fun show(type: MetricType, readings: List<MetricReading>, fontScale: Float? = null) =
        show(type, MainUiState(readings = readings), fontScale)

    private fun show(type: MetricType, state: MainUiState, fontScale: Float? = null) {
        composeRule.setContent { Page(type, state, fontScale) }
        composeRule.waitForIdle()
    }

    @Composable
    private fun Page(type: MetricType, state: MainUiState, fontScale: Float? = null) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale ?: density.fontScale)) {
            SpartanTheme {
                MetricDetailScreen(
                    state, type, onBack = {}, onAdd = { addTaps++ }, onEdit = { edited += it },
                    onAddAction = { action, metric -> added += action to metric }, onOpenConnections = { dataTaps++ },
                )
            }
        }
    }

    /** Every text and spoken description on screen, from the unmerged tree. */
    private fun everythingSaid(): List<String> =
        composeRule.onAllNodes(SemanticsMatcher("any node") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }

    /** How many TalkBack descriptions say [text]: the number block speaks its facts as one. */
    private fun spoken(text: String) =
        composeRule.onAllNodes(hasContentDescription(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().size

    /** How many visible texts show [text]. */
    private fun shown(text: String) = composeRule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun count(text: String) = composeRule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun place(text: String): Rect = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun open(row: String) = composeRule.onNode(hasText(row) and hasClickAction()).performClick()

    // --- The number ---

    @Test
    fun theNumberComesFirst_thenWhereItSits_asOneSpokenStop() {
        show(MetricType.HRV_RMSSD, hrvAbove)
        val quiet = "Your usual is $usual. Up from 68 ms yesterday."
        val inOrder = listOf("HRV", "80 ms", "Above your usual", quiet, "What fits today", "About HRV").map { place(it).top }
        assertEquals(inOrder.sorted(), inOrder)
        // The four lines are one stop, so nothing in them is heard twice.
        composeRule.onNodeWithContentDescription("HRV 80 ms. Above your usual. $quiet").assertExists()
        composeRule.onNodeWithText("80 ms").assertDoesNotExist()
        composeRule.onNodeWithText("Above your usual").assertDoesNotExist()
    }

    @Test
    fun recovery_namesItsZoneBesideItsPosition() {
        // Usual 41 to 47% from the first five days; 64% is above it and still Yellow.
        show(MetricType.RECOVERY_SCORE, readings(MetricType.RECOVERY_SCORE, 40.0, 42.0, 44.0, 46.0, 48.0, 64.0))
        assertEquals(1, count("Above your usual, Yellow zone"))
    }

    @Test
    fun recoverysDayToDayChange_saysItsDirectionAndRealDay_once() {
        // 48% three days ago, then 64% two days ago: up on the day, which is named because it was not yesterday.
        show(MetricType.RECOVERY_SCORE, readings(MetricType.RECOVERY_SCORE, 40.0, 42.0, 44.0, 46.0, 48.0, 64.0, daysAgo = 2))
        val change = "Up from 48% on ${now.minusDays(3).asWords("EEE")}."
        assertEquals(1, shown(change))
        assertEquals(1, spoken(change))
    }

    @Test
    fun anOldReading_saysItsDayBeforeItsNumber_andIsNeverCalledTodays() {
        show(MetricType.RECOVERY_SCORE, readings(MetricType.RECOVERY_SCORE, 40.0, 42.0, 44.0, 46.0, 48.0, 36.0, daysAgo = 2))
        val day = "From ${now.minusDays(2).asWords("EEEE, MMM d")}"
        assertTrue(place("Recovery").bottom <= place(day).top && place(day).bottom <= place("36%").top)
        assertEquals(1, spoken("$day. Recovery 36%"))
        // Its line stays true two days later, and the chart names the day instead of "Today".
        composeRule.onNodeWithTag(DETAIL_MEANING_TAG).assertTextEquals("This is your newest reading, so today may be different.")
        assertEquals(0, count("Today"))
        assertTrue(everythingSaid().none { it.contains("fits today better") })
    }

    @Test
    fun yesterdaysReading_saysYesterday() {
        show(MetricType.HRV_RMSSD, readings(MetricType.HRV_RMSSD, 60.0, 62.0, 64.0, 66.0, 68.0, 80.0, daysAgo = 1))
        assertEquals(1, count("From yesterday"))
        // "Yesterday" is taken, so the reading before it goes by its weekday.
        assertEquals(1, shown("Up from 68 ms on ${now.minusDays(2).asWords("EEE")}."))
    }

    @Test
    fun whileLearning_theDaysSoFarShow_andNothingIsCompared() {
        show(MetricType.HRV_RMSSD, readings(MetricType.HRV_RMSSD, 60.0, 62.0, 64.0, 80.0))
        assertEquals(1, count("Learning your usual, 3 of 5 days"))
        assertEquals(1, spoken("HRV 80 ms. Learning your usual, 3 of 5 days."))
        composeRule.onNodeWithTag(DETAIL_MEANING_TAG).assertTextEquals("Keep wearing WHOOP, and your usual range will show up here.")
        assertEquals(0, count("Your usual")) // no band, so no legend
        assertEquals(0, shown("Your usual is") + shown("Up from") + shown("Above"))
    }

    @Test
    fun energyAndSleepDuration_haveTheSameShape() {
        show(MetricType.SLEEP_DURATION, readings(MetricType.SLEEP_DURATION, 7.0, 7.2, 7.4, 7.6, 7.8, 6.5))
        assertEquals(1, count("6.5 hours"))
        assertEquals(1, count("Below your usual"))
        assertEquals(1, count("Your usual is 7.1 to 7.7 hours. Down from 7.8 hours yesterday."))
        composeRule.onNodeWithTag(DETAIL_MEANING_TAG).assertTextEquals("Compare this with your recent trend rather than any single reading.")
        assertEquals(1, count("About sleep duration"))
    }

    // --- Context that belongs to the reading's own day ---

    @Test
    fun sleepPerformanceDetail_neverBorrowsTomorrowDuration() {
        show(MetricType.SLEEP_PERFORMANCE, MainUiState(readings = listOf(
            MetricReading(MetricType.SLEEP_PERFORMANCE, 80.0, now.minusDays(1)),
            MetricReading(MetricType.SLEEP_DURATION, 6.0, now),
        )))
        val output = everythingSaid()
        assertTrue(output.toString(), output.any { it.contains("Sleep performance 80%") })
        assertTrue(output.filter { it.contains("of about") }.toString(), output.none { it.contains("of about") })
    }

    @Test
    fun sleepPerformanceDetail_comparesWithItsOwnNight_once() {
        show(MetricType.SLEEP_PERFORMANCE, MainUiState(
            readings = listOf(
                MetricReading(MetricType.SLEEP_PERFORMANCE, 80.0, now.minusDays(1)),
                MetricReading(MetricType.SLEEP_DURATION, 7.0, now.minusDays(1)),
                MetricReading(MetricType.SLEEP_DURATION, 6.0, now),
            ),
            sleptHours = 6.0, sleepNeedHours = 8.0, contextEpochDay = now.toEpochDay(),
        ))
        assertEquals(1, spoken("7h of about 8h 45m needed"))
        assertEquals(1, shown("7h of about 8h 45m needed"))
        assertEquals(0, spoken("6h of about") + shown("6h of about"))
        // The single reading has no chart, so the value is spoken once.
        assertEquals(1, spoken("Sleep performance 80%"))
    }

    /** Today's strain is still adding up, so the page leads with yesterday's whole day. Today's value stays in the list. */
    @Test
    fun strainDetail_showsTheLastWholeDay_withTodaysTarget() {
        show(MetricType.DAY_STRAIN, MainUiState(
            readings = listOf(MetricReading(MetricType.DAY_STRAIN, 4.1, now), MetricReading(MetricType.DAY_STRAIN, 12.0, now.minusDays(1))),
            strainTarget = StrainZone.HIGH, contextEpochDay = now.toEpochDay(),
        ))
        assertEquals(1, spoken("From yesterday"))
        assertEquals(1, spoken("Moderate zone"))
        assertEquals(1, spoken("Today's target: 14 to 17, High"))
        assertEquals(0, spoken("4.1"))
    }

    @Test
    fun strainDetail_withOnlyToday_hasNothingToCompareYet() {
        show(MetricType.DAY_STRAIN, MainUiState(readings = listOf(MetricReading(MetricType.DAY_STRAIN, 4.1, now))))
        assertEquals(0, spoken("4.1"))
        composeRule.onNodeWithText("Open WHOOP data").assertExists()
    }

    @Test
    fun strainDetail_dropsTheTarget_forYesterdaysState() {
        show(MetricType.DAY_STRAIN, MainUiState(
            readings = listOf(MetricReading(MetricType.DAY_STRAIN, 12.0, now.minusDays(1))),
            strainTarget = StrainZone.HIGH, contextEpochDay = now.minusDays(1).toEpochDay(),
        ))
        assertEquals(1, spoken("Moderate zone"))
        assertEquals(0, spoken("target") + shown("target"))
    }

    // --- What it means ---

    private val medical = listOf("nervous system", "well rested", "a sign of", "should follow", "run down", "aerobic fitness", "recovered than usual")

    /** The lines the deleted SignalEngine.meaning gave these readings. */
    private val oldLines = listOf(
        "Higher than usual — your nervous system is well rested.",
        "Lower than usual — a sign of good recovery and aerobic fitness.",
        "Better sleep than usual — recovery should follow.",
        "You're better recovered than usual — a good window for a quality session.",
    )

    /** [line] is what the page adds to its own "Above your usual": the shared line without its first sentence. */
    private fun assertWellnessMeaning(shared: Int, line: String) {
        assertEquals(line, context.getString(shared).substringAfter(". "))
        composeRule.onNodeWithTag(DETAIL_MEANING_TAG).assertTextEquals(line)
        medical.forEach { phrase -> assertTrue("\"$phrase\" in: $line", !line.contains(phrase, ignoreCase = true)) }
        val said = everythingSaid()
        assertTrue(said.contains(line)) // the check below sees the screen's texts
        oldLines.forEach { old -> assertTrue(old, old !in said) }
    }

    @Test
    fun hrvAboveItsUsual_meansWhatInsightsSays_withNoNervousSystemClaim() {
        show(MetricType.HRV_RMSSD, hrvAbove)
        assertWellnessMeaning(R.string.insights_meaning_hrv_above, "Keep your sleep and training rhythm steady.")
    }

    @Test
    fun restingHeartRateBelowItsUsual_isNotCalledASignOfFitness() {
        show(MetricType.RESTING_HEART_RATE, readings(MetricType.RESTING_HEART_RATE, 60.0, 62.0, 64.0, 66.0, 68.0, 50.0))
        assertWellnessMeaning(R.string.insights_meaning_rhr_below, "A steady routine helps keep it there.")
    }

    @Test
    fun sleepAboveItsUsual_promisesNoRecovery() {
        show(MetricType.SLEEP_PERFORMANCE, readings(MetricType.SLEEP_PERFORMANCE, 70.0, 72.0, 74.0, 76.0, 78.0, 95.0))
        assertWellnessMeaning(R.string.insights_meaning_sleep_above, "Keep the same rhythm tonight.")
    }

    @Test
    fun recoveryMeaning_followsItsZone() {
        show(MetricType.RECOVERY_SCORE, readings(MetricType.RECOVERY_SCORE, 40.0, 42.0, 44.0, 46.0, 48.0, 64.0))
        assertWellnessMeaning(R.string.insights_meaning_recovery_yellow_above, "See Today for your next step.")
    }

    @Test
    fun sleepDebt_isPaidBackOverAFewNights() {
        show(MetricType.SLEEP_DEBT, readings(MetricType.SLEEP_DEBT, 0.5, 0.6, 0.7, 0.8, 0.9, 1.8))
        composeRule.onNodeWithTag(DETAIL_MEANING_TAG)
            .assertTextEquals("An earlier lights-out tonight is a start. Pay it back over a few nights, not one.")
    }

    @Test
    fun aLineThatOnlyNamesItsPlace_isShownWhole() {
        show(MetricType.DAY_STRAIN, readings(MetricType.DAY_STRAIN, 10.0, 11.0, 12.0, 13.0, 14.0, 4.0, daysAgo = 1))
        composeRule.onNodeWithTag(DETAIL_MEANING_TAG).assertTextEquals("A lighter day than usual.")
    }

    // --- A gentle plan ---

    private fun gentlePlan(type: MetricType, readings: List<MetricReading>): MainUiState {
        val plan = CoachingEngine().buildPlan(ReadinessSnapshot(now.toEpochDay(), recoveryScore = 82), CoachingOptions(painFlag = true))
        assertTrue(ActionPlaybook.forMetric(type).isNotEmpty())
        return MainUiState(readings = readings, todayActivities = plan.activities)
    }

    @Test
    fun aGreenScoreCannotOverrideAGentlePlanInMetricDetail() {
        val type = MetricType.RECOVERY_SCORE
        show(type, gentlePlan(type, readings(type, 60.0, 59.0, 62.0, 58.0, 61.0, 82.0)))
        composeRule.onNodeWithTag(DETAIL_MEANING_TAG)
            .assertTextEquals("Today’s plan stays gentle. Stop any activity that hurts.")
        assertTrue(everythingSaid().none { "quality session" in it || "Loosen hips and shoulders" in it })
        // Nothing to add, nothing to watch, and the gentle line once.
        assertEquals(0, count("What fits today") + count("Add to today") + count("Videos"))
        assertEquals(1, shown("Today’s plan stays gentle."))
    }

    @Test
    fun aLabOnAGentlePlan_saysTheGentleLineWhereSuggestionsWouldBe() {
        val type = MetricType.FASTING_GLUCOSE
        show(type, gentlePlan(type, readings(type, 94.0, note = "")))
        assertTrue(place("What fits today").bottom <= place("Today’s plan stays gentle. Stop any activity that hurts.").top)
        assertEquals(0, count("Walk after a meal") + count("Add to today") + count("Videos"))
    }

    // --- The chart ---

    @Test
    fun theChart_isOneTalkBackSentence_withItsRangeLatestAndUsual() {
        show(MetricType.HRV_RMSSD, hrvAbove)
        val summary = "HRV, last 6 readings: lowest 60 ms, highest 80 ms, latest 80 ms, your usual $usual"
        // TalkBack (the merged tree) finds the chart by its summary, said once.
        composeRule.onNode(hasContentDescription(summary, substring = true)).assertExists()
        assertEquals(1, spoken(summary))
        // The band has a name, and the page says "your usual" for one idea throughout.
        val said = everythingSaid()
        assertEquals(1, count("Your usual"))
        listOf("your normal", "baseline").forEach { word ->
            assertTrue(word, said.none { it.contains(word, ignoreCase = true) })
        }
    }

    @Test
    fun theChart_speaksItsRealDatesOnce_andShowsNoCaptionThatRepeatsThem() {
        show(MetricType.HRV_RMSSD, hrvAbove)
        val chart = composeRule.onNode(hasContentDescription("HRV, last 6 readings", substring = true))
            .fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertTrue(chart, "from ${now.minusDays(5).asWords("MMM d, yyyy")} to ${now.asWords("MMM d, yyyy")}" in chart)
        assertEquals(chart, 1, Regex("60 ms").findAll(chart).count())
        assertFalse(chart, "observed values" in chart)
        assertEquals(0, shown("Dates") + shown("Date ·") + shown("HRV ·"))
        assertEquals(1, count("Today")) // under the last point
    }

    @Test
    fun recoverysChart_saysTheLatestZone_andTheReadingsCountOnce() {
        show(MetricType.RECOVERY_SCORE, readings(MetricType.RECOVERY_SCORE, 40.0, 42.0, 44.0, 46.0, 48.0, 64.0))
        val summary = "Recovery, last 6 readings: lowest 40%, highest 64%, latest 64%, Yellow zone, your usual 41 to 47%"
        composeRule.onNode(hasContentDescription(summary, substring = true)).assertExists()
        val said = everythingSaid()
        assertEquals(said.toString(), 1, said.count { it.contains("6 readings", ignoreCase = true) })
    }

    @Test
    fun theLineUnderTheChart_averagesTheDaysItShows() {
        show(MetricType.HRV_RMSSD, hrvAbove)
        assertEquals(1, count("Average over these 6 days: 67 ms"))
    }

    @Test
    fun missingDays_areCountedInTheAverage() {
        // Seven days with the third and fifth missing.
        val week = readings(MetricType.HRV_RMSSD, 60.0, 62.0, 64.0, 66.0, 68.0, 70.0, 72.0)
        show(MetricType.HRV_RMSSD, week.filterIndexed { i, _ -> i != 2 && i != 4 })
        assertEquals(1, count("Average over these 7 days: 66 ms, from 5 readings"))
    }

    @Test
    fun aWeekOrLess_offersNoChoiceOfSpan() {
        show(MetricType.HRV_RMSSD, readings(MetricType.HRV_RMSSD, 60.0, 62.0, 64.0, 66.0, 68.0, 70.0, 80.0))
        assertEquals(0, count("Week") + count("Month"))
    }

    private val twentyDays = readings(MetricType.HRV_RMSSD, *DoubleArray(20) { 50.0 + it })

    private val weekChart get() = composeRule.onNode(hasContentDescription("HRV, last 7 readings", substring = true))
    private val monthChart get() = composeRule.onNode(hasContentDescription("HRV, last 20 readings", substring = true))

    @Test
    fun moreThanAWeek_opensOnTheWeek_andOffersTheMonth() {
        show(MetricType.HRV_RMSSD, twentyDays)
        weekChart.assertExists()
        assertEquals(1, count("Average over these 7 days: 66 ms"))
        val choice = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        composeRule.onNode(hasText("Week") and choice).assertIsSelected().assertHeightIsAtLeast(48.dp)
        composeRule.onNode(hasText("Month") and choice).assertIsNotSelected().performClick().assertIsSelected()
        monthChart.assertExists()
        weekChart.assertDoesNotExist()
        assertEquals(1, count("Average over these 20 days: 60 ms"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // the real widths of words
    fun choosingASpan_slidesNothing() {
        show(MetricType.HRV_RMSSD, twentyDays)
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("Month").performClick()
        repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
        val atOnce = place("Month")
        composeRule.mainClock.advanceTimeBy(1_000)
        assertEquals(place("Month"), atOnce)
    }

    @Test
    fun rotating_keepsTheMonth_andTheRowsLeftOpen() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { Page(MetricType.HRV_RMSSD, MainUiState(readings = twentyDays)) }
        composeRule.onNodeWithText("Month").performClick()
        open("About HRV")
        restoration.emulateSavedInstanceStateRestore()
        monthChart.assertExists()
        composeRule.onNodeWithText("What moves it").assertExists()
    }

    // --- What fits today ---

    private val hrvActions = ActionPlaybook.forMetric(MetricType.HRV_RMSSD)

    private fun hasAdd(action: SuggestedAction) = hasContentDescription(context.getString(R.string.insights_add_a11y, action.title))

    @Test
    fun theFirstSuggestion_isAddedFromTheBar_andTheSecondFromItsRow() {
        show(MetricType.HRV_RMSSD, hrvAbove)
        val (first, second) = hrvActions
        composeRule.onNode(isHeading() and hasText("What fits today")).assertExists()
        // One way to add each: the bar's action has no button in its row as well.
        assertEquals(1, count("Add to today"))
        composeRule.onNode(hasAdd(first), useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Add to today").performClick()
        composeRule.onNode(hasAdd(second)).performClick()
        assertEquals(listOf(first to MetricType.HRV_RMSSD, second to MetricType.HRV_RMSSD), added)
        // At most two, and the third stays out.
        assertEquals(0, count(hrvActions[2].title))
    }

    @Test
    fun aSuggestion_isOneStop_withItsMinutesAndReasonOnce() {
        show(MetricType.HRV_RMSSD, hrvAbove)
        val (_, second) = hrvActions
        // Steady cardio's own reason is about resting heart rate, so here it says what to do instead.
        composeRule.onNode(hasText(second.title) and hasText("25 min. Walk briskly, cycle or row.")).assertExists()
        assertEquals(0, shown("resting heart rate"))
    }

    @Test
    fun onALowDay_theWalkTakesCardiosPlace() {
        show(MetricType.HRV_RMSSD, hrvBelow)
        assertEquals(0, count("Steady cardio"))
        composeRule.onNode(hasText("Take an easy walk") and hasText("15 min. An easy walk keeps you moving without adding strain.")).assertExists()
    }

    @Test
    fun aPlannedSuggestion_showsACheck_andLeavesNoBar() {
        val (first, second) = hrvActions
        val state = MainUiState(readings = hrvAbove, todayActivities = listOf(ActionPlaybook.toActivity(first, MetricType.HRV_RMSSD, now.toEpochDay())))
        show(MetricType.HRV_RMSSD, state)
        // The check belongs to the row, so it is heard with the action's name, and leaves the reason its whole width.
        composeRule.onNode(hasText(first.title) and hasText("In today's plan")).assertExists()
        assertTrue(place("In today's plan").top >= place("5 min. Slow breathing is an easy way to settle before bed.").bottom)
        assertEquals(0, count("Add to today"))
        composeRule.onNode(hasAdd(second)).assertExists()
    }

    @Test
    fun addingFromTheBar_putsTheBarAway() {
        var state by mutableStateOf(MainUiState(readings = hrvAbove))
        composeRule.setContent {
            SpartanTheme {
                MetricDetailScreen(state, MetricType.HRV_RMSSD, onBack = {}, onAdd = {}, onEdit = {}, onAddAction = { action, metric ->
                    state = state.copy(todayActivities = listOf(ActionPlaybook.toActivity(action, metric, now.toEpochDay())))
                })
            }
        }
        composeRule.onNodeWithText("Add to today").performClick()
        composeRule.onNodeWithText("Add to today").assertDoesNotExist()
        assertEquals(1, count("In today's plan"))
    }

    @Test
    fun aMetricWithOneAction_listsItOnce() {
        val only = ActionPlaybook.forMetric(MetricType.VITAMIN_D_25OH).single()
        show(MetricType.VITAMIN_D_25OH, readings(MetricType.VITAMIN_D_25OH, 32.0, note = ""))
        composeRule.onNode(hasAdd(only), useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Add to today").performClick()
        assertEquals(listOf(only to MetricType.VITAMIN_D_25OH), added)
    }

    @Test
    fun clinicianFirstLabs_haveOneLine_andNothingToAdd() {
        show(MetricType.APOB, readings(MetricType.APOB, 88.0, note = ""))
        assertEquals(1, count("For questions about your readings, speak with a healthcare professional."))
        assertEquals(1, shown("healthcare professional"))
        assertEquals(0, count("What fits today") + count("Add to today") + count("Videos"))
    }

    @Test
    @Config(qualifiers = "w360dp-h1200dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun stickyActionAt200Percent_keepsTheWholeTitleAndAddButtonVisible() {
        show(MetricType.HRV_RMSSD, readings(MetricType.HRV_RMSSD, 33.0), fontScale = 2f)
        // The bar's name for it: the row above says the same words further up the page.
        val node = composeRule.onAllNodesWithText(hrvActions.first().title, useUnmergedTree = true).fetchSemanticsNodes()
            .maxBy { it.boundsInRoot.top }
        val layout = mutableListOf<TextLayoutResult>().also { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.single()
        assertTrue("action title must be visible", node.boundsInRoot.width > 0f && node.boundsInRoot.height > 0f)
        assertFalse("the only action title must not be truncated", layout.didOverflowHeight || layout.multiParagraph.didExceedMaxLines)
        val widest = (0 until layout.lineCount).maxOf { layout.getLineRight(it) }
        assertTrue("action title must fit its available width", widest <= layout.size.width + 1)
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("action title stays inside the screen", node.boundsInRoot.left >= root.left && node.boundsInRoot.right <= root.right)
        composeRule.onNodeWithText(context.getString(R.string.detail_add_to_today)).assertHeightIsAtLeast(48.dp)
    }

    // --- The closed rows ---

    @Test
    fun theRestWaitsInClosedRows() {
        show(MetricType.HRV_RMSSD, hrvAbove)
        val rows = listOf("About HRV", "How your usual is worked out", "All readings", "Videos")
        val inOrder = rows.map { place(it).top }
        assertEquals(inOrder.sorted(), inOrder)
        rows.forEach { row ->
            composeRule.onNode(hasText(row) and hasClickAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        }
        assertEquals(0, count("What moves it") + shown("YouTube") + count("Add entry") + shown("middle half"))
        // Headings of the old article: none of them is on the page.
        assertEquals(0, count("Entries") + shown("What this means") + count("How to improve it") + count("TRY"))
    }

    @Test
    fun aboutTheMetric_definesItOnce_andSaysWhatMovesIt() {
        show(MetricType.RESPIRATORY_RATE, readings(MetricType.RESPIRATORY_RATE, 14.0, 14.2, 14.4, 14.6, 14.8, 16.0))
        open("About respiratory rate")
        assertEquals(1, shown("how many breaths you take per minute"))
        composeRule.onNode(isHeading() and hasText("What moves it")).assertExists()
        assertEquals(1, shown("Feeling unwell, or a run of short or disrupted nights."))
        assertEquals(1, shown("Spartan does not diagnose."))
    }

    @Test
    fun howTheUsualIsWorkedOut_usesTheirOwnNumbers() {
        show(MetricType.HRV_RMSSD, hrvAbove)
        open("How your usual is worked out")
        assertEquals(1, shown("about 8 in 10 of your own recent days"))
        assertEquals(1, count("Yours is $usual, from 5 earlier readings."))
        assertEquals(1, shown("The latest reading and missing days are left out."))
    }

    @Test
    fun whileLearning_howTheUsualIsWorkedOut_countsTheDaysSoFar() {
        show(MetricType.HRV_RMSSD, readings(MetricType.HRV_RMSSD, 60.0, 62.0, 64.0, 80.0))
        open("How your usual is worked out")
        assertEquals(1, count("You have 3 earlier readings so far."))
        assertEquals(0, shown("Yours is"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // the real widths of words
    fun allReadings_listTheNewestTen_andSayTheirSourceOnce() {
        show(MetricType.HRV_RMSSD, twentyDays)
        composeRule.onNode(hasText("All readings") and hasText("Newest 10 of 20")).assertExists()
        open("All readings")
        assertEquals(1, count("From WHOOP"))
        assertEquals(1, count("69 ms", "All readings"))
        assertEquals(1, count("60 ms", "All readings"))
        assertEquals(0, count("59 ms"))
        composeRule.onNodeWithContentDescription("Edit entry").assertDoesNotExist()
        // Each is one line, its day at the left and its value at the right, and one stop.
        val day = now.minusDays(9).inShort()
        assertEquals(place(day).center.y, place("60 ms").center.y, 2f)
        assertTrue(place(day).right < place("60 ms").left)
        composeRule.onNode(hasText(day) and hasText("60 ms")).assertExists()
        assertEquals("starts where the list does", place("From WHOOP").left, place("Add entry").left, 1f)
        composeRule.onNodeWithText("Add entry").performClick()
        assertEquals(1, addTaps)
    }

    /** How many texts equal [text] below the row called [row]: the number block above may hold the same value. */
    private fun count(text: String, row: String): Int {
        val top = place(row).top
        return composeRule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().count { it.boundsInRoot.top > top }
    }

    @Test
    fun aReadingTheyTypedIn_canBeCorrected_andWhoopsCannot() {
        val mine = MetricReading(MetricType.HRV_RMSSD, 41.0, now.minusDays(9), "felt off", id = 50)
        show(MetricType.HRV_RMSSD, hrvAbove + mine)
        open("All readings")
        // WHOOP's say so one by one, because not every row is, and the values stay in one column.
        assertEquals(6, shown(", WHOOP"))
        assertEquals(place("62 ms").right, place("41 ms").right, 1f)
        composeRule.onNodeWithContentDescription("Edit entry").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(mine), edited)
    }

    @Test
    fun videos_sayYouTubeOnce_andOpenByName() {
        show(MetricType.HRV_RMSSD, hrvAbove)
        composeRule.onNode(hasText("Videos") and hasText("Breathing and yoga")).assertExists()
        open("Videos")
        assertEquals(1, shown("YouTube"))
        assertEquals(1, count(context.getString(R.string.metrics_train_disclaimer)))
        // The title gives the length, so the line under it is the maker's name.
        composeRule.onNode(hasText("5-minute calming breathwork") and hasText("Yoga With Adriene") and hasClickAction())
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher("says what opens") {
                it.config[SemanticsActions.OnClick].label == "Open 5-minute calming breathwork on YouTube"
            })
    }

    // --- Labs and body measures ---

    private val glucose = MetricType.FASTING_GLUCOSE

    @Test
    fun aLab_showsItsNumberItsDateAndTheOneBefore() {
        show(glucose, listOf(
            MetricReading(glucose, 96.0, LocalDate.of(2024, 6, 7), id = 1),
            MetricReading(glucose, 91.0, LocalDate.of(2025, 2, 12), id = 2),
        ))
        val inOrder = listOf("91 mg/dL", "Feb 12, 2025", "96 mg/dL before (Jun 7, 2024)").map { place(it).top }
        assertEquals(inOrder.sorted(), inOrder)
        composeRule.onNodeWithContentDescription("Fasting glucose 91 mg/dL. Feb 12, 2025. 96 mg/dL before (Jun 7, 2024).").assertExists()
        composeRule.onNodeWithTag(DETAIL_MEANING_TAG).assertTextEquals("For questions about your health, speak with a healthcare professional.")
        // Never placed against a usual, a range or an average of days.
        assertEquals(0, shown("usual") + shown("Average"))
    }

    @Test
    fun labChart_excludesFutureReadings_andOrdersSameDayEntriesById() {
        show(glucose, listOf(
            MetricReading(glucose, 94.0, now, id = 1),
            MetricReading(glucose, 97.0, now, id = 2),
            MetricReading(glucose, 99.0, now.plusDays(1), id = 3),
        ))
        composeRule.onNode(hasContentDescription("Fasting glucose, last 2 readings: lowest 94 mg/dL, highest 97 mg/dL, latest 97 mg/dL", substring = true)).assertExists()
        val day = now.asWords("MMM d") // no year, because it is this one
        assertEquals(1, spoken("Fasting glucose 97 mg/dL. $day. 94 mg/dL before ($day)."))
        // The raw future entry remains available for correction.
        open("All readings")
        composeRule.onNodeWithText("99 mg/dL", useUnmergedTree = true).assertExists()
        assertEquals(3, composeRule.onAllNodes(hasContentDescription("Edit entry")).fetchSemanticsNodes().size)
    }

    @Test
    fun aLabsChart_saysItsRangeAndLatest_withNoUsualBand() {
        val results = listOf(92.0, 101.0, 96.0).mapIndexed { i, v -> MetricReading(glucose, v, now.minusDays(60L - 30 * i), id = i.toLong()) }
        show(glucose, results)
        composeRule.onNode(hasContentDescription("Fasting glucose, last 3 readings: lowest 92 mg/dL, highest 101 mg/dL, latest 96 mg/dL", substring = true)).assertExists()
        assertEquals(0, count("Your usual"))
    }

    @Test
    fun oneResult_hasNoChart_andOneWayToAddAnother() {
        show(glucose, readings(glucose, 94.0, note = ""))
        assertEquals(0, spoken("last 1 reading"))
        open("All readings")
        assertEquals(0, count("Add entry"))
        composeRule.onNodeWithText("Add a result").performClick()
        assertEquals(1, addTaps)
    }

    @Test
    fun aResultNotBackYet_hasNoNumber_andKeepsTheOneBefore() {
        show(glucose, listOf(MetricReading(glucose, 96.0, now.minusDays(200), id = 1), MetricReading(glucose, null, now.minusDays(2), id = 2)))
        assertTrue(place("Not back yet").top < place("96 mg/dL before (${now.minusDays(200).inShort()})").top)
        composeRule.onNodeWithText("Add a result").assertExists()
    }

    // --- Nothing recorded, and made-up numbers ---

    @Test
    fun withNoReadings_thereIsNoNumber_andOneWayToAddSome() {
        show(MetricType.HRV_RMSSD, MainUiState())
        assertEquals(1, count("No readings yet"))
        assertEquals(1, count("How much the gaps between your heartbeats vary. Staying close to your usual is the goal."))
        assertTrue(everythingSaid().none { Regex("""\d ?ms""").containsMatchIn(it) })
        composeRule.onNodeWithTag(DETAIL_MEANING_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("Open WHOOP data").performClick()
        assertEquals(1, dataTaps)
        // Suggestions stay in reach from their rows, without a bar pressing for them.
        assertEquals(0, count("Add to today"))
        composeRule.onNode(hasAdd(hrvActions.first())).assertExists()
    }

    @Test
    fun aLabWithNothingRecorded_hasNoEmptyListToOpen() {
        show(glucose, MainUiState())
        assertEquals(1, count("No readings yet"))
        assertEquals(0, count("All readings"))
        composeRule.onNodeWithText("Add a result").performClick()
        assertEquals(1, addTaps)
    }

    @Test
    fun sampleNumbers_carryTheirLabel_whichOpensTheDataPage() {
        show(MetricType.HRV_RMSSD, readings(MetricType.HRV_RMSSD, 60.0, 62.0, note = "WHOOP (sample)"))
        composeRule.onNodeWithText("Sample data").performClick()
        assertEquals(1, dataTaps)
        open("All readings")
        assertEquals(1, count("Sample data", "All readings"))
    }

    @Test
    fun sampleLabs_carryTheLabelToo() {
        show(MetricType.VITAMIN_D_25OH, readings(MetricType.VITAMIN_D_25OH, 23.0, note = "Seed demo data"))
        assertEquals(1, count("Sample data"))
    }

    @Test
    fun realAndMissingNumbers_carryNoSampleLabel() {
        show(MetricType.APOB, listOf(MetricReading(MetricType.APOB, null, now, "Seed demo data", id = 1)))
        assertEquals(1, count("Not back yet"))
        assertEquals(0, count("Sample data"))
    }

    // --- How the words break ---

    /** Every metric's page in turn, with [look] at how each of its texts was laid out. */
    private fun onEveryPage(fontScale: Float, look: (TextLayoutResult) -> String?): List<String> {
        val types = MetricType.entries - HIDDEN_METRICS
        val state = MainUiState(readings = types.flatMap { readings(it, 101.4, if (it == MetricType.ENERGY_KCAL) 2510.0 else 108.4) })
        var type by mutableStateOf(types.first())
        composeRule.setContent { Page(type, state, fontScale) }
        return types.flatMap {
            type = it
            composeRule.waitForIdle()
            composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
                .flatMap { node -> mutableListOf<TextLayoutResult>().also { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) } }
                .mapNotNull(look)
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h4000dp-360dpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun onASmallPhoneAtTheLargestText_noWordIsBroken() {
        val broken = onEveryPage(fontScale = 2f) { layout ->
            val text = layout.layoutInput.text.text
            val breaks = (0 until layout.lineCount).map(layout::getLineEnd).filter { it < text.length && text[it - 1].isLetterOrDigit() && text[it].isLetterOrDigit() }
            text.takeIf { breaks.isNotEmpty() }
        }
        assertEquals(emptyList<String>(), broken)
    }

    @Test
    @Config(qualifiers = "w411dp-h4000dp-420dpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun noSentence_leavesAWordAloneOnItsLastLine() {
        val alone = onEveryPage(fontScale = 1f) { layout ->
            val lastLine = layout.layoutInput.text.text.substring(layout.getLineStart(layout.lineCount - 1))
            layout.layoutInput.text.text.takeIf { layout.lineCount > 1 && ' ' !in lastLine }
        }
        assertEquals(emptyList<String>(), alone)
    }
}
