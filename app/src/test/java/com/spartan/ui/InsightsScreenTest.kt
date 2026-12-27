package com.spartan.ui

import androidx.compose.ui.test.assertIsDisplayed
import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.local.UserProfileEntity
import com.spartan.domain.engine.MetricEngine
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.PendingReason
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.engine.WeekdayEffect
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.TimeOfDay
import com.spartan.ui.screens.WhoopImportInfo
import com.spartan.domain.model.MetricAssessment
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.screens.changeLine
import com.spartan.ui.screens.InsightsScreen
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.formatMetricValue
import com.spartan.ui.screens.formatNumber
import com.spartan.ui.screens.readingFacts
import com.spartan.ui.screens.usualLine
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
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Insights says which readings are outside the person's usual, and which way. Every reading is one
 * button that speaks its value and its usual once; a reading from an earlier day says so and is
 * never called today's; nothing grades, explains or advises. Blood pressure is hidden (owner
 * decision), and a wearable's resting heart rate is a reading, never also a lab result.
 *
 * The facts at the end are shared with Today and the detail page: a usual whose two ends round to
 * one value reads as that value, a previous reading keeps its real day, and no colour grades a
 * direction. "None of" checks run where a matching text has been shown to appear.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h3000dp") // tall enough to compose the whole list
class InsightsScreenTest {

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

    private val today = LocalDate.now()
    private val week = (6 downTo 0).map { today.minusDays(it.toLong()) }
    private val recovery = Signal(MetricType.RECOVERY_SCORE, 64.0, listOf(52.0, 55.0, 58.0, 81.0, 60.0, 62.0, 64.0), 49.0, 78.0, SignalPosition.WITHIN, week)
    private val hrv = Signal(MetricType.HRV_RMSSD, 33.0, listOf(29.0, 30.0, 31.0, 30.0, 32.0, 31.0, 33.0), 28.0, 38.0, SignalPosition.WITHIN, week)
    private val rhr = Signal(MetricType.RESTING_HEART_RATE, 70.0, listOf(60.0, 61.0, 59.0, 60.0, 62.0, 60.0, 70.0), 60.0, 61.0, SignalPosition.ABOVE, week)
    private val sleep = Signal(MetricType.SLEEP_PERFORMANCE, 77.0, listOf(78.0, 76.0, 77.0, 79.0, 76.0, 78.0, 77.0), 73.0, 83.0, SignalPosition.WITHIN, week)
    private val debt = Signal(MetricType.SLEEP_DEBT, 44 / 60.0, listOf(1.6, 1.5, 1.4, 1.0, 0.9, 0.8, 44 / 60.0), 34 / 60.0, 103 / 60.0, SignalPosition.WITHIN, week)

    /** Someone's own readings, with last night's hours and a target that belong to other screens. */
    private val realData = MainUiState(
        profile = UserProfileEntity(), signals = listOf(recovery, hrv, rhr, sleep, debt), whoopIsMock = false,
        sleptHours = 7 + 34 / 60.0, sleepNeedHours = 9 + 50 / 60.0, strainTarget = StrainZone.HIGH, contextEpochDay = today.toEpochDay(),
    )
    private val settled = MainUiState(profile = UserProfileEntity(), verdict = MorningVerdict.Pending(PendingReason.NO_DATA))

    private fun Signal.from(day: LocalDate) = copy(dates = dates.indices.map { day.minusDays((dates.lastIndex - it).toLong()) })
    private fun weekday(day: LocalDate) = day.format(DateTimeFormatter.ofPattern("EEEE"))
    private fun lab(type: MetricType, value: Double?) = MetricEngine().assess(MetricReading(type, value, today.minusDays(3), id = type.ordinal.toLong()))

    private fun show(state: MainUiState, onOpenMetric: (MetricType) -> Unit = {}, onOpenLabs: () -> Unit = {}, onOpenConnections: () -> Unit = {}) {
        composeRule.setContent { SpartanTheme { InsightsScreen(state, onOpenMetric, onOpenLabs, onOpenConnections) } }
    }

    private fun headings(): List<String> = composeRule.onAllNodes(isHeading()).fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].single().text }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun aWideWindow_putsTheAnswerBesideTheReadings() {
        show(realData)
        val answer = composeRule.onNodeWithText("One reading is outside your usual").assertIsDisplayed().getUnclippedBoundsInRoot()
        val rows = composeRule.onNodeWithText("In your usual").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("$rows beside $answer", rows.left >= answer.right)
    }

    // --- The readings ---

    @Test
    fun theAnswerComesFirst_thenWhatIsOutside_thenTheRest() {
        show(realData)
        assertEquals(listOf("One reading is outside your usual", "In your usual"), headings())
        composeRule.onNodeWithText("Resting heart rate is higher.").assertExists()
        // What is outside comes first and says which way in words; the rest keep their order.
        composeRule.onNodeWithText("Above your usual, 60 to 61 bpm", useUnmergedTree = true).assertExists()
        val tops = listOf("Resting heart rate", "Recovery", "HRV", "Sleep performance", "Sleep debt")
            .map { composeRule.onNode(hasText(it) and hasClickAction()).getUnclippedBoundsInRoot().top.value }
        assertEquals(tops.sorted(), tops)
        composeRule.onAllNodesWithText("Open any reading for its history.").assertCountEquals(1)
    }

    @Test
    fun eachReading_isOneButton_thatSpeaksItsValueAndItsUsual_andOpensItsPage() {
        val opened = mutableListOf<MetricType>()
        show(realData, onOpenMetric = { opened += it })
        mapOf(
            "Recovery" to "Recovery 64%, within your usual of 49 to 78%",
            "HRV" to "HRV 33 ms, within your usual of 28 to 38 ms",
            "Resting heart rate" to "Resting heart rate 70 bpm, above your usual of 60 to 61 bpm",
            "Sleep performance" to "Sleep performance 77%, within your usual of 73 to 83%",
            "Sleep debt" to "Sleep debt 44m, within your usual of 34m to 1h 43m",
        ).forEach { (name, spoken) ->
            val row = composeRule.onNodeWithContentDescription(spoken)
            row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            assertEquals("Open $name details", row.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
            row.performClick()
        }
        assertEquals(realData.signals.map { it.metric }, opened)
    }

    // --- What the readings changed ---

    private fun step(title: String, rule: String, metric: MetricType?, status: ActivityStatus = ActivityStatus.PLANNED) = DailyActivity(
        id = title, title = title, category = ActivityCategory.ZONE2, priority = ActivityPriority.RECOMMENDED, whyItMatters = "", relatedMetric = metric,
        estimatedMinutes = 15, intensity = Intensity.EASY, bestTimeOfDay = TimeOfDay.ANYTIME, status = status, ruleId = rule,
    )
    private val easyWalk = step("Take an easy walk", RuleIds.ELEVATED_RHR_TREND, MetricType.RESTING_HEART_RATE)
    private val planned = realData.copy(
        verdict = MorningVerdict.Ready(today.toEpochDay(), 64, RecoveryZone.YELLOW, ReadinessBand.BALANCED, null, strainTarget = null),
        todayActivities = listOf(easyWalk, step("Drink water", RuleIds.DAILY_HABIT, MetricType.RECOVERY_SCORE), step("Wind down", RuleIds.POOR_SLEEP, MetricType.SLEEP_PERFORMANCE)),
    )

    @Test
    fun whatThisChanged_namesOnlyTheStepsAnOutsideReadingPutInTodaysPlan() {
        show(planned)
        assertEquals(listOf("One reading is outside your usual", "What this changed today", "In your usual"), headings())
        composeRule.onNode(hasText("Resting heart rate") and hasText("In your plan: Take an easy walk")).assertExists()
        // Water answers no reading, and sleep is inside its usual.
        assertEquals(1, composeRule.everythingSaid().count { it.startsWith("In your plan") })
    }

    @Test
    fun whatThisChanged_isAbsentWhenNothingDid() {
        var state by mutableStateOf(planned)
        composeRule.setContent { SpartanTheme { InsightsScreen(state, {}, {}, {}) } }
        composeRule.onNodeWithText("What this changed today").assertExists()
        mapOf(
            "skipped" to planned.copy(todayActivities = listOf(easyWalk.copy(status = ActivityStatus.SKIPPED))),
            "no plan" to planned.copy(todayActivities = emptyList()),
            "held back for pain" to planned.copy(todayActivities = planned.todayActivities + step("Rest", RuleIds.PAIN_DELOAD, null)),
            "no score" to planned.copy(verdict = MorningVerdict.Pending(PendingReason.STALE)),
            "yesterday's plan" to planned.copy(contextEpochDay = today.toEpochDay() - 1),
            "yesterday's reading" to planned.copy(signals = listOf(recovery, rhr.from(today.minusDays(1)))),
            "inside the usual" to planned.copy(signals = listOf(recovery, sleep)),
        ).forEach { (why, now) ->
            composeRule.runOnIdle { state = now }
            composeRule.waitForIdle()
            assertTrue(why, composeRule.everythingSaid().none { "changed today" in it || "In your plan" in it })
        }
    }

    @Test
    fun filesInUse_showBothDates_andOpenTheirPage() {
        var opened = 0
        val files = WhoopImportInfo(9, today.toEpochDay() - 9, today.toEpochDay() - 1, null)
        show(realData.copy(whoopSource = WhoopSource.IMPORT, whoopImportInfo = files), onOpenConnections = { opened++ })
        composeRule.onNode(hasText("Last import") and hasText("Newest reading") and hasClickAction()).performClick()
        assertEquals(1, opened)
    }

    @Test
    fun nothingGradesAReading_orBorrowsWhatOtherScreensSay() {
        // 64% is above this usual and still in the Yellow zone: no good day, and no zone on this page.
        show(realData.copy(signals = listOf(recovery.copy(normalLow = 40.0, normalHigh = 60.0, position = SignalPosition.ABOVE), sleep)))
        val said = composeRule.everythingSaid()
        assertTrue(said.toString(), "Recovery 64%, above your usual of 40 to 60%" in said)
        listOf("good", "better", "worse", "quality", "zone", "target", "needed", "normal", "baseline", "over 7 days").forEach { word ->
            assertTrue(word, said.none { it.contains(word, ignoreCase = true) })
        }
    }

    @Test
    fun olderReadings_sayTheirDay_andAreNeverCalledTodays() {
        val day = today.minusDays(3)
        show(realData.copy(signals = listOf(recovery.from(day), rhr.from(day))))
        assertEquals(listOf("Your last readings are from ${weekday(day)}", "In your usual"), headings())
        composeRule.onNodeWithText("Resting heart rate was higher.").assertExists()
        composeRule.onNodeWithContentDescription("Recovery 64%, from ${weekday(day)}, within your usual of 49 to 78%").assertExists()
        assertTrue(composeRule.everythingSaid().none { it.contains("today", ignoreCase = true) })
        // The headline has the day, so the rows do not repeat it where people look.
        composeRule.onAllNodesWithText(weekday(day), substring = true, useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun oneOlderReadingAmongTodays_carriesItsOwnDay() {
        val day = today.minusDays(2)
        show(realData.copy(signals = listOf(recovery, hrv.from(day))))
        assertEquals(listOf("Your readings look like your usual", "In your usual"), headings())
        composeRule.onNodeWithText("HRV from ${weekday(day)}", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Recovery", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithContentDescription("HRV 33 ms, from ${weekday(day)}, within your usual of 28 to 38 ms").assertExists()
    }

    @Test
    fun aReadingWithNoDay_claimsNone() {
        show(realData.copy(signals = listOf(recovery, rhr.copy(dates = emptyList()))))
        composeRule.onNodeWithContentDescription("Resting heart rate 70 bpm, above your usual of 60 to 61 bpm").assertExists()
        composeRule.onNodeWithText("One reading is outside your usual").assertExists()
    }

    @Test
    fun aReadingOlderThanAMonth_isLeftOut() {
        show(realData.copy(signals = listOf(recovery, hrv.from(today.minusDays(29)), sleep.from(today.minusDays(30)))))
        composeRule.onNodeWithText("33 ms", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("77%", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aReadingStillBeingLearned_saysHowManyDaysThereAre() {
        val learning = Signal(MetricType.HRV_RMSSD, 40.0, listOf(38.0, 40.0), null, null, SignalPosition.LEARNING, week.takeLast(2))
        show(realData.copy(signals = listOf(recovery, learning)))
        composeRule.onNodeWithText("Every reading that can be compared is inside your usual.").assertExists()
        composeRule.onNodeWithContentDescription("HRV 40 ms, Spartan is still learning your usual, 1 of 5 days").assertExists()
        composeRule.onAllNodesWithText("Learning your usual", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun whileNothingCanBeCompared_learningIsSaidOnce_andEveryValueStillOpensItsPage() {
        val opened = mutableListOf<MetricType>()
        val fewDays = listOf(recovery, hrv, sleep).map {
            it.copy(history = it.history.takeLast(3), dates = it.dates.takeLast(3), normalLow = null, normalHigh = null, position = SignalPosition.LEARNING)
        }
        show(realData.copy(signals = fewDays), onOpenMetric = { opened += it })
        assertEquals(listOf("Learning your usual"), headings())
        composeRule.onNodeWithText("Spartan needs 5 earlier days to compare. You have 2.").assertExists()
        composeRule.onAllNodesWithText("Learning your usual", useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithText("77%", useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("HRV") and hasClickAction()).performClick()
        assertEquals(listOf(MetricType.HRV_RMSSD), opened)
    }

    // --- Before there are readings ---

    @Test
    fun whileTheFirstSyncRuns_noAnswerIsGuessed_andNothingWaitsToJump() {
        // Someone who has just finished the first screens has a profile before they have readings.
        show(MainUiState(profile = UserProfileEntity(), assessments = listOf(lab(MetricType.FASTING_GLUCOSE, 91.0))))
        assertEquals(listOf("Getting your readings"), headings())
        composeRule.onNodeWithText("Lab results and body").assertDoesNotExist()
        composeRule.onNodeWithText("Import", substring = true).assertDoesNotExist()
        composeRule.onAllNodes(hasScrollToNodeAction()).assertCountEquals(1)
    }

    @Test
    fun noReadings_sayWhy_andOfferOneWayOn() {
        val old = recovery.from(today.minusDays(40))
        var state by mutableStateOf(settled)
        var opened = 0
        composeRule.setContent { SpartanTheme { InsightsScreen(state, {}, {}, { opened++ }) } }
        listOf(
            settled to ("No readings yet" to "Import your WHOOP export to see each day against your usual."),
            settled.copy(whoopSignInAvailable = true) to ("No readings yet" to "Sign in for automatic sync or import a WHOOP export."),
            settled.copy(whoopSignInAvailable = true, whoopSignedIn = true) to ("No readings yet" to "They show up here once WHOOP shares them."),
            settled.copy(signals = listOf(old)) to ("No readings in the last 30 days" to "Import a newer WHOOP export to bring this page up to date."),
            settled.copy(signals = listOf(old), whoopSignInAvailable = true, whoopSignedIn = true) to ("No readings in the last 30 days" to "They show up here once WHOOP shares them."),
        ).forEachIndexed { index, (shown, words) ->
            composeRule.runOnIdle { state = shown }
            composeRule.waitForIdle()
            assertEquals(listOf(words.first), headings())
            composeRule.onNodeWithText(words.second).assertExists()
            composeRule.onNodeWithText("Open WHOOP data").performClick()
            assertEquals(index + 1, opened)
            // Nothing here is a sample, and an old number is not brought back.
            composeRule.onNodeWithText("Sample data").assertDoesNotExist()
            composeRule.onNodeWithText("64%", substring = true, useUnmergedTree = true).assertDoesNotExist()
        }
    }

    /** The bars around a tab leave 536dp of the smallest phone: 24 are the status bar's and 80 the tabs'. */
    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun withNoReadings_theWayOnIsOnTheFirstScreen_evenAtTheLargestText() {
        val old = settled.copy(signals = listOf(hrv.from(today.minusDays(40))))
        var state by mutableStateOf(settled)
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                SpartanTheme { InsightsScreen(state, {}, {}, {}) }
            }
        }
        listOf(settled, settled.copy(whoopSignInAvailable = true), settled.copy(whoopSignedIn = true), old).forEach {
            composeRule.runOnIdle { state = it }
            val bottom = composeRule.onNodeWithText("Open WHOOP data").getUnclippedBoundsInRoot().bottom
            assertTrue("$bottom", bottom <= 536.dp)
        }
    }

    @Test
    fun aFailedSync_saysSo_withReadingsFromBeforeStillThere() {
        // Read out by itself, because it can appear while the page is open.
        val banner = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite) and
            hasAnyDescendant(hasText("Couldn’t refresh WHOOP just now. Pull down on Today to try again."))
        var state by mutableStateOf(realData.copy(syncFailed = true))
        composeRule.setContent { SpartanTheme { InsightsScreen(state, {}, {}, {}) } }
        composeRule.onNode(banner).assertExists()
        composeRule.onNodeWithText("33 ms", useUnmergedTree = true).assertExists()
        composeRule.runOnIdle { state = settled.copy(syncFailed = true, assessments = listOf(lab(MetricType.FASTING_GLUCOSE, 91.0))) }
        composeRule.waitForIdle()
        assertEquals(listOf("No readings yet"), headings())
        composeRule.onNode(banner).assertExists()
        composeRule.onNodeWithText("1 result").assertExists()
        composeRule.runOnIdle { state = realData }
        composeRule.onNode(banner).assertDoesNotExist()
    }

    @Test
    fun sampleReadings_areLabelled_andTheLabelOpensTheirData() {
        var opened = 0
        var state by mutableStateOf(realData.copy(whoopIsMock = true))
        composeRule.setContent { SpartanTheme { InsightsScreen(state, {}, {}, { opened++ }) } }
        composeRule.onNodeWithText("Sample data").performClick()
        assertEquals(1, opened)
        composeRule.runOnIdle { state = realData }
        composeRule.onNodeWithText("Sample data").assertDoesNotExist()
    }

    // --- Patterns, and the way to lab results ---

    @Test
    fun aPattern_saysWhatWasSeen_withNoReasonAndNoPromise() {
        val afterMondays = WeekdayEffect(DayOfWeek.MONDAY, -17.4, 5, "Mornings after Mondays run low. An easier Monday could pay off the next day.")
        var state by mutableStateOf(realData.copy(weekdayEffects = listOf(afterMondays)))
        composeRule.setContent { SpartanTheme { InsightsScreen(state, {}, {}, {}) } }
        assertTrue("Patterns" in headings())
        // The low mornings are the day after the one the engine names.
        composeRule.onNode(hasText("Tuesday mornings run lower") and hasText("Recovery is about 17 points below your average, over 5 mornings"))
            .assertHasNoClickAction()
        assertTrue(composeRule.everythingSaid().none { it.contains("pay off") || it.contains("Monday") })
        composeRule.runOnIdle { state = realData }
        composeRule.onNodeWithText("Patterns").assertDoesNotExist()
    }

    @Test
    fun theLabsRow_countsResultsAndWaiting_andOpensTheirPage() {
        var opened = 0
        val glucose = lab(MetricType.FASTING_GLUCOSE, 91.0)
        val apoB = lab(MetricType.APOB, null)
        var state by mutableStateOf(realData)
        composeRule.setContent { SpartanTheme { InsightsScreen(state, {}, { opened++ }, {}) } }
        listOf(
            emptyList<MetricAssessment>() to "Add a blood test or a weigh-in",
            listOf(glucose) to "1 result",
            listOf(glucose, lab(MetricType.WEIGHT, 77.6), apoB) to "2 results, 1 waiting",
            listOf(apoB) to "1 waiting",
        ).forEach { (labs, line) ->
            composeRule.runOnIdle { state = realData.copy(assessments = labs) }
            composeRule.onNode(hasText("Lab results and body") and hasText(line) and hasClickAction()).assertExists()
        }
        val row = composeRule.onNode(hasText("Lab results and body") and hasClickAction())
        assertEquals("Open lab results and body", row.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        row.performClick()
        assertEquals(1, opened)
        composeRule.onNodeWithText("For questions about your health, speak with a healthcare professional.").assertExists()
    }

    @Test
    fun aWearablesRestingHeartRate_isAReading_neverALabResult() {
        val nights = listOf(58.0, 60.0, 59.0, 61.0, 60.0, 64.0).mapIndexed { i, v -> MetricReading(MetricType.RESTING_HEART_RATE, v, week[i + 1], id = i.toLong()) }
        show(realData.copy(signals = SignalEngine.signals(nights), readings = nights, assessments = listOf(MetricEngine().assess(nights.last()))))
        composeRule.onAllNodesWithText("Resting heart rate", useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithText("Add a blood test or a weigh-in").assertExists()
    }

    @Test
    fun bloodPressure_isNeitherCountedNorNamed_andThePageScrollsToItsEnd() {
        show(realData.copy(assessments = listOf(lab(MetricType.SYSTOLIC_BP, 102.0), lab(MetricType.DIASTOLIC_BP, 67.0), lab(MetricType.FASTING_GLUCOSE, 92.0))))
        val scroller = composeRule.onNode(hasScrollToNodeAction())
        scroller.performScrollToNode(hasText("1 result"))
        scroller.performScrollToNode(hasText("For questions about your health, speak with a healthcare professional."))
        val said = composeRule.everythingSaid()
        listOf("blood pressure", "Systolic", "Diastolic", "mmHg").forEach { word -> assertTrue(word, said.none { it.contains(word, ignoreCase = true) }) }
        // The full disclaimer lives in You, under About.
        assertTrue(said.none { it.contains("None of this is a diagnosis", ignoreCase = true) })
    }

    @Test
    @Config(qualifiers = "w320dp-h6000dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun atTheLargestTextOnANarrowPhone_everyWordIsWhole() {
        val all = SignalEngine.DAILY.map { metric -> rhr.copy(metric = metric) }.mapIndexed { i, s -> if (i == 2) s.from(today.minusDays(9)) else s }
        var state by mutableStateOf(realData.copy(signals = all, whoopIsMock = true, syncFailed = true, weekdayEffects = listOf(WeekdayEffect(DayOfWeek.TUESDAY, -17.4, 5, ""))))
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                SpartanTheme { InsightsScreen(state, {}, {}, {}) }
            }
        }
        composeRule.assertEveryTextIsWhole()
        listOf(settled, settled.copy(whoopSignedIn = true), MainUiState()).forEach {
            composeRule.runOnIdle { state = it }
            composeRule.waitForIdle()
            composeRule.assertEveryTextIsWhole()
        }
    }

    // --- Facts shared with Today and the detail page ---

    /** [usualLine] of each of [signals]. */
    private fun usualLines(vararg signals: Signal): List<String> {
        val all = mutableListOf<String>()
        composeRule.setContent { SpartanTheme { all.clear(); signals.forEach { all += usualLine(it) } } }
        composeRule.waitForIdle()
        return all
    }

    @Test
    fun theUsual_isSaidInNumbers_withTheWeeksDirection() {
        val low = Signal(MetricType.HRV_RMSSD, 58.0, listOf(78.0, 70.0, 66.0, 75.0, 72.0, 58.0), 78.0, 78.0, SignalPosition.BELOW, week.drop(1))
        val learning = Signal(MetricType.HRV_RMSSD, 40.0, listOf(38.0, 40.0), null, null, SignalPosition.LEARNING)
        val said = usualLines(recovery, sleep, debt, low, learning)
        assertTrue(said[0], said[0].startsWith("Your usual 49 to 78%") && said[0].endsWith("rising over 7 days"))
        assertTrue(said[1], said[1].startsWith("Your usual 73 to 83%") && said[1].endsWith("steady over 7 days"))
        assertTrue(said[2], said[2].startsWith("Your usual 34m to 1h 43m") && said[2].endsWith("falling over 7 days"))
        // A usual whose ends round alike is one number.
        assertTrue(said[3], said[3].startsWith("Your usual 78 ms"))
        assertTrue(said[4], "1 of 5" in said[4] && "Your usual" !in said[4])
    }

    /** Across midnight the same state stops vouching for hours and a target that belong to the day before. */
    @Test
    fun aRollover_dropsYesterdaysContext_withoutRestarting() {
        val mon = LocalDate.of(2026, 12, 14)
        val day = mutableStateOf(mon)
        val sleepSignal = SignalEngine.signal(MetricType.SLEEP_PERFORMANCE, listOf(MetricReading(MetricType.SLEEP_PERFORMANCE, 80.0, mon)))!!
        val strainSignal = SignalEngine.signal(MetricType.DAY_STRAIN, listOf(MetricReading(MetricType.DAY_STRAIN, 12.0, mon)))!!
        val state = MainUiState(sleptHours = 6.0, sleepNeedHours = 8.0, strainTarget = StrainZone.HIGH, contextEpochDay = mon.toEpochDay())
        var sleep = emptyList<String>()
        var strain = emptyList<String>()
        composeRule.setContent {
            SpartanTheme {
                sleep = readingFacts(sleepSignal, state, day.value)
                strain = readingFacts(strainSignal, state, day.value)
            }
        }
        composeRule.waitForIdle()
        assertEquals(listOf("6h of about 8h needed"), sleep)
        assertEquals(listOf("Moderate zone", "Today's target: 14 to 17, High"), strain)
        day.value = mon.plusDays(1)
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), sleep)
        assertEquals(listOf("Moderate zone"), strain)
    }

    /** A previous reading keeps its real day; "yesterday" needs today's reading and the day before. */
    @Test
    fun previousReading_namesItsRealDay_forASuppliedDate() {
        val tue = LocalDate.of(2026, 12, 15)
        fun recovery(vararg days: LocalDate) = SignalEngine.signal(MetricType.RECOVERY_SCORE,
            days.mapIndexed { i, d -> MetricReading(MetricType.RECOVERY_SCORE, 60.0 + i, d, id = i.toLong()) })!!
        val day = mutableStateOf(tue)
        val signal = mutableStateOf(recovery(tue.minusDays(1), tue))
        var change: String? = null
        composeRule.setContent { SpartanTheme { change = changeLine(signal.value, day.value) } }
        composeRule.waitForIdle()
        assertTrue(change!!, change!!.contains("60% yesterday"))
        // Monday and Sunday, seen on Tuesday: Sunday is not "yesterday", it is Sunday.
        signal.value = recovery(tue.minusDays(2), tue.minusDays(1))
        composeRule.waitForIdle()
        assertTrue(change!!, change!!.contains("60% on Sun"))
        assertFalse(change!!.contains("yesterday"))
        // A gap: Tuesday after Saturday.
        signal.value = recovery(tue.minusDays(3), tue)
        composeRule.waitForIdle()
        assertTrue(change!!, change!!.contains("60% on Sat"))
        // The same Monday-after-Sunday pair, with the screen still open on Monday, is "yesterday".
        signal.value = recovery(tue.minusDays(2), tue.minusDays(1))
        day.value = tue.minusDays(1)
        composeRule.waitForIdle()
        assertTrue(change!!, change!!.contains("60% yesterday"))
        // Past a week the month and day are named.
        signal.value = recovery(tue.minusDays(20), tue)
        day.value = tue
        composeRule.waitForIdle()
        assertTrue(change!!, change!!.contains("60% on Nov 25"))
    }

    @Test
    fun dayToDayChange_readsAsShown_downOrUnchanged_andNamesAnUndatedReading() {
        // 62, 72, 65, 31, no reading, 58, then 82 today.
        val upFrom58 = Signal(
            MetricType.RECOVERY_SCORE, 82.0, listOf(62.0, 72.0, 65.0, 31.0, 58.0, 82.0), 55.0, 72.0, SignalPosition.ABOVE,
            listOf(6L, 5L, 4L, 3L, 1L, 0L).map { today.minusDays(it) },
        )
        fun latest(value: Double) = upFrom58.copy(latest = value, history = upFrom58.history.dropLast(1) + value)
        val signal = mutableStateOf(latest(57.0))
        var change: String? = null
        composeRule.setContent { SpartanTheme { change = changeLine(signal.value, LocalDate.now()) } }
        composeRule.waitForIdle()
        assertEquals("Down from 58% yesterday", change)
        // 58.4% shows as 58%, so it is unchanged, never "up from 58%".
        signal.value = latest(58.4)
        composeRule.waitForIdle()
        assertEquals("Unchanged from 58% yesterday", change)
        signal.value = upFrom58.copy(dates = emptyList())
        composeRule.waitForIdle()
        assertEquals("Up from the previous reading of 58%", change)
    }

    @Test
    fun aRowsUsual_readsAsOneValue_whenItsEndsRoundAlike() {
        show(realData.copy(signals = listOf(hrv.copy(latest = 58.0, normalLow = 77.8, normalHigh = 78.2, position = SignalPosition.BELOW))))
        composeRule.onNodeWithContentDescription("HRV 58 ms, below your usual of 78 ms").assertExists()
    }

    @Test
    fun valuesReadTheSameEverywhere() {
        assertEquals("1h 48m", formatMetricValue(1.8, MetricType.SLEEP_DEBT))
        // The low end of a sleep-debt range uses the same form as the high end.
        assertEquals("12m", formatNumber(0.2, MetricType.SLEEP_DEBT))
        assertEquals("1 session", formatMetricValue(1.0, MetricType.STRENGTH_SESSIONS))
        assertEquals("3 sessions", formatMetricValue(3.0, MetricType.STRENGTH_SESSIONS))
    }
}
