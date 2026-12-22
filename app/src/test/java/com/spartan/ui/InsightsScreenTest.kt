package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.test.core.app.ApplicationProvider
import com.spartan.R
import com.spartan.domain.engine.InsightEngine
import com.spartan.domain.engine.MetricEngine
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.model.ClinicalStatus
import com.spartan.domain.model.Confidence
import com.spartan.domain.model.InsightCard
import com.spartan.domain.model.MetricAssessment
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.TargetStatus
import com.spartan.ui.components.ChartDrawSession
import com.spartan.ui.components.Tone
import com.spartan.ui.components.toneColor
import com.spartan.ui.screens.AddMetricScreen
import com.spartan.ui.screens.GlossaryFacts
import com.spartan.ui.screens.INSIGHTS_USUAL_NOTE_TAG
import com.spartan.ui.screens.InsightsScreen
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.SIGNAL_CHANGE
import com.spartan.ui.screens.SIGNAL_FACTS
import com.spartan.ui.screens.SIGNAL_LINE
import com.spartan.ui.screens.SIGNAL_PILL
import com.spartan.ui.screens.SIGNAL_VALUE
import com.spartan.ui.screens.formatMetricValue
import com.spartan.ui.screens.formatNumber
import com.spartan.ui.screens.glossaryFacts
import com.spartan.ui.screens.signalAccent
import com.spartan.ui.screens.signalCardTag
import com.spartan.ui.screens.signalStatus
import com.spartan.ui.screens.zoneTone
import com.spartan.ui.theme.SpartanTheme
import com.spartan.ui.theme.metricAccent
import com.spartan.ui.theme.zoneColor
import com.spartan.ui.theme.zoneMarkColor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
 * Insights on the JVM, with the real data from spec §1 (never the AI images' numbers). Each
 * signal card speaks its numbers once, through its chart — value, usual and trend in one sentence
 * — and Recovery 64% reads Yellow, never "Good", even above its usual. The usual's numbers are on
 * the card whether or not a chart can be drawn. Blood pressure is hidden (owner decision): a
 * screen holding both halves shows neither and still scrolls end to end (two "Blood pressure"
 * cards once crashed it with a duplicate LazyColumn key, found on a Pixel). WHOOP's resting heart
 * rate is a signal card and never also a "Lab results" card. A usual range whose two ends round to
 * one value reads as that value, never "78–78 ms". A position pill — on Insights, Today and metric
 * detail alike — is neutral: its words give the direction, and no colour grades it. Recovery's
 * day-to-day change has its own line apart from the period's trend, and "How is the trend worked
 * out?" names the two groups of readings that trend compares.
 *
 * The card's value block and each chart are one TalkBack node (clearAndSetSemantics), so their
 * visible parts are read from the unmerged tree by test tag ([signalCardTag]) — where they still
 * are — and every "none of" check runs where a matching text has been shown to appear.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InsightsScreenTest {

    private val composeRule = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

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

    @After
    fun forgetDrawnCharts() = ChartDrawSession.reset()

    // Spec §1: data through Fri Oct 23; the week Sat Oct 17 – Fri Oct 23.
    private val week = (6 downTo 0).map { LocalDate.now().minusDays(it.toLong()) }
    private val recovery = Signal(MetricType.RECOVERY_SCORE, 64.0, listOf(52.0, 55.0, 58.0, 81.0, 60.0, 62.0, 64.0), 49.0, 78.0, SignalPosition.WITHIN, week)
    private val hrv = Signal(MetricType.HRV_RMSSD, 33.0, listOf(29.0, 30.0, 31.0, 30.0, 32.0, 31.0, 33.0), 28.0, 38.0, SignalPosition.WITHIN, week)
    private val sleep = Signal(MetricType.SLEEP_PERFORMANCE, 77.0, listOf(78.0, 76.0, 77.0, 79.0, 76.0, 78.0, 77.0), 73.0, 83.0, SignalPosition.WITHIN, week)
    private val debt = Signal(MetricType.SLEEP_DEBT, 44 / 60.0, listOf(1.6, 1.5, 1.4, 1.0, 0.9, 0.8, 44 / 60.0), 34 / 60.0, 103 / 60.0, SignalPosition.WITHIN, week)
    // The snapshot pair belongs to the planning day it was built for: today, as the view model stamps it.
    private val realData = MainUiState(
        signals = listOf(recovery, hrv, sleep, debt), sleptHours = 7 + 34 / 60.0, sleepNeedHours = 9 + 50 / 60.0,
        contextEpochDay = LocalDate.now().toEpochDay(),
    )

    private fun show(state: MainUiState) {
        composeRule.setContent {
            SpartanTheme { InsightsScreen(state, onOpenMetric = {}, onAddAction = { _, _ -> }, onAddLabResult = {}) }
        }
    }

    private fun string(id: Int): String = context.getString(id)

    /** Every text and spoken description on screen, from the unmerged tree. */
    private fun everythingSaid(): List<String> =
        composeRule.onAllNodes(SemanticsMatcher("any node") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }

    /** The texts of the card part tagged [signalCardTag] ([metric], [part]) — the node itself or inside it — in order. */
    private fun shown(metric: MetricType, part: String): List<String> {
        val tag = signalCardTag(metric, part)
        return composeRule.onAllNodes(hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
    }

    // --- Dated context (Build 1) ---

    @Test
    fun sleepPerformance_neverBorrowsTomorrowDuration() {
        val today = LocalDate.now()
        val performance = MetricType.SLEEP_PERFORMANCE
        val rows = listOf(
            MetricReading(performance, 80.0, today.minusDays(1)),
            MetricReading(MetricType.SLEEP_DURATION, 6.0, today),
        )
        show(MainUiState(readings = rows, signals = SignalEngine.signals(rows)))
        val output = everythingSaid()
        assertTrue(output.any { it.contains("80%") })
        assertTrue(output.filter { it.contains("needed") }.toString(), output.none { it.contains("of about 7h 30m needed") })
    }

    @Test
    fun yesterdaysStrain_neverTakesTodaysTarget() {
        val today = LocalDate.now()
        val rows = listOf(MetricReading(MetricType.DAY_STRAIN, 12.0, today.minusDays(1)))
        show(MainUiState(readings = rows, signals = SignalEngine.signals(rows), strainTarget = StrainZone.HIGH, contextEpochDay = today.toEpochDay()))
        val output = everythingSaid()
        assertTrue(output.any { it.contains("12") })
        assertTrue(output.any { it.contains("Moderate zone") })
        assertTrue(output.filter { it.contains("target") }.toString(), output.none { it.contains("Today's target") })
    }

    /** A2 on screen: Monday's score is compared with Monday's own duration, not Tuesday's (or today's snapshot). */
    @Test
    fun sleepPerformance_comparesWithItsOwnNightsDuration_onScreenAndInTalkBack() {
        val today = LocalDate.now()
        val yesterday = today.minusDays(1)
        val rows = listOf(
            MetricReading(MetricType.SLEEP_PERFORMANCE, 80.0, yesterday),
            MetricReading(MetricType.SLEEP_DURATION, 7.0, yesterday),
            MetricReading(MetricType.SLEEP_DURATION, 6.0, today),
        )
        show(MainUiState(readings = rows, signals = SignalEngine.signals(rows), sleptHours = 6.0, sleepNeedHours = 8.0, contextEpochDay = today.toEpochDay()))
        val output = everythingSaid()
        assertTrue(output.toString(), output.any { it.contains("7h of about 8h 45m needed") })
        assertTrue(output.none { it.contains("6h of about") })
        // The chart speaks it, once — never a second copy on the value block.
        assertEquals(1, composeRule.onAllNodes(hasContentDescription("7h of about 8h 45m needed", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    /** B1 on screen: today's reading with today's plan keeps its target, said once. */
    @Test
    fun todaysStrain_keepsTodaysTarget_saidOnce() {
        val today = LocalDate.now()
        val rows = listOf(MetricReading(MetricType.DAY_STRAIN, 12.0, today))
        show(MainUiState(readings = rows, signals = SignalEngine.signals(rows), strainTarget = StrainZone.HIGH, contextEpochDay = today.toEpochDay()))
        val target = "Today's target: High 14–17"
        val spoken = composeRule.onAllNodes(hasContentDescription(target, substring = true), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
        assertEquals(1, spoken.size)
        assertEquals(1, spoken.single().split(target).size - 1)
        assertTrue(everythingSaid().any { it.contains("Moderate zone") })
    }

    /** B2 on screen: a state built yesterday cannot lend its target to today's reading. */
    @Test
    fun yesterdaysPlan_neverTargetsTodaysStrain() {
        val today = LocalDate.now()
        val rows = listOf(MetricReading(MetricType.DAY_STRAIN, 12.0, today))
        show(MainUiState(readings = rows, signals = SignalEngine.signals(rows), strainTarget = StrainZone.HIGH, contextEpochDay = today.minusDays(1).toEpochDay()))
        val output = everythingSaid()
        assertTrue(output.any { it.contains("Moderate zone") })
        assertTrue(output.none { it.contains("target") })
    }

    /** A4 + B2 across midnight, with a supplied date: the same state stops vouching once the day moves on. */
    @Test
    fun aRollover_dropsYesterdaysContext_withoutRestarting() {
        val mon = LocalDate.of(2026, 12, 14)
        val day = mutableStateOf(mon)
        val sleepSignal = SignalEngine.signal(MetricType.SLEEP_PERFORMANCE, listOf(MetricReading(MetricType.SLEEP_PERFORMANCE, 80.0, mon)))!!
        val strainSignal = SignalEngine.signal(MetricType.DAY_STRAIN, listOf(MetricReading(MetricType.DAY_STRAIN, 12.0, mon)))!!
        val state = MainUiState(sleptHours = 6.0, sleepNeedHours = 8.0, strainTarget = StrainZone.HIGH, contextEpochDay = mon.toEpochDay())
        var sleep: GlossaryFacts? = null
        var strain: GlossaryFacts? = null
        composeRule.setContent {
            SpartanTheme {
                sleep = glossaryFacts(sleepSignal, state, today = day.value)
                strain = glossaryFacts(strainSignal, state, today = day.value)
            }
        }
        composeRule.waitForIdle()
        assertTrue(sleep!!.summary, sleep!!.summary.contains("6h of about 8h needed"))
        assertTrue(strain!!.summary, strain!!.summary.contains("Today's target"))
        day.value = mon.plusDays(1)
        composeRule.waitForIdle()
        assertFalse(sleep!!.summary, sleep!!.summary.contains("needed"))
        assertFalse(strain!!.summary, strain!!.summary.contains("target"))
        // C3: unsupported context leaves nothing behind — no empty line and no dangling separator.
        assertNull(sleep!!.contextLine)
        listOfNotNull(sleep!!.summary, sleep!!.cardSummary, sleep!!.factsLine, sleep!!.usualLine, strain!!.contextLine).forEach {
            assertFalse(it, it.endsWith(", ") || it.endsWith(" · ") || it.contains(",  ") || it.contains(" ·  · "))
        }
        assertEquals("Moderate zone", strain!!.contextLine)
    }

    /** C2: a previous reading keeps its real day; "yesterday" needs today's reading and the day before. */
    @Test
    fun previousReading_namesItsRealDay_forASuppliedDate() {
        val tue = LocalDate.of(2026, 12, 15)
        fun recovery(vararg days: LocalDate) = SignalEngine.signal(MetricType.RECOVERY_SCORE,
            days.mapIndexed { i, d -> MetricReading(MetricType.RECOVERY_SCORE, 60.0 + i, d, id = i.toLong()) })!!
        val day = mutableStateOf(tue)
        val signal = mutableStateOf(recovery(tue.minusDays(1), tue))
        var facts: GlossaryFacts? = null
        composeRule.setContent { SpartanTheme { facts = glossaryFacts(signal.value, MainUiState(), today = day.value) } }
        composeRule.waitForIdle()
        assertTrue(facts!!.summary, facts!!.summary.contains("60% yesterday"))
        // Monday and Sunday, seen on Tuesday: Sunday is not "yesterday", it is Sunday.
        signal.value = recovery(tue.minusDays(2), tue.minusDays(1))
        composeRule.waitForIdle()
        assertTrue(facts!!.summary, facts!!.summary.contains("60% on Sun"))
        assertFalse(facts!!.summary.contains("yesterday"))
        // A gap: Tuesday after Saturday.
        signal.value = recovery(tue.minusDays(3), tue)
        composeRule.waitForIdle()
        assertTrue(facts!!.summary, facts!!.summary.contains("60% on Sat"))
        // The same Monday-after-Sunday pair, with the screen still open on Monday, is "yesterday".
        signal.value = recovery(tue.minusDays(2), tue.minusDays(1))
        day.value = tue.minusDays(1)
        composeRule.waitForIdle()
        assertTrue(facts!!.summary, facts!!.summary.contains("60% yesterday"))
        // Past a week the month and day are named.
        signal.value = recovery(tue.minusDays(20), tue)
        day.value = tue
        composeRule.waitForIdle()
        assertTrue(facts!!.summary, facts!!.summary.contains("60% on Nov 25"))
    }

    /** C2: switching Today / Week / Month and the selected signal keeps a stale reading out of Today. */
    @Test
    fun periodsAndSignals_keepAStaleReadingOutOfToday() {
        val today = LocalDate.now()
        val yesterday = today.minusDays(1)
        val rows = listOf(
            MetricReading(MetricType.RECOVERY_SCORE, 64.0, today),
            MetricReading(MetricType.SLEEP_PERFORMANCE, 80.0, yesterday),
            MetricReading(MetricType.SLEEP_DURATION, 7.0, yesterday),
        )
        show(MainUiState(readings = rows, signals = SignalEngine.signals(rows), sleptHours = 6.0, sleepNeedHours = 8.0, contextEpochDay = today.toEpochDay()))
        val sleepSaid = { everythingSaid().any { it.contains("Sleep performance 80%") } }
        composeRule.onNodeWithText(string(R.string.v2_insights_today)).performClick()
        composeRule.waitForIdle()
        assertTrue(everythingSaid().any { it.contains("Recovery 64%") })
        assertFalse(sleepSaid())
        assertTrue(composeRule.onAllNodes(hasContentDescription(string(R.string.v2_insights_next)), useUnmergedTree = true).fetchSemanticsNodes()
            .none { SemanticsProperties.Disabled !in it.config })
        listOf(R.string.v2_insights_week, R.string.v2_insights_month).forEach { period ->
            composeRule.onNodeWithText(string(period)).performClick()
            composeRule.onNodeWithContentDescription(string(R.string.v2_insights_next)).performScrollTo().performClick()
            composeRule.waitForIdle()
            val output = everythingSaid()
            assertTrue(output.toString(), sleepSaid())
            // Yesterday's score keeps yesterday's duration and its own estimate, never today's snapshot.
            assertTrue(output.any { it.contains("7h of about 8h 45m needed") })
            assertTrue(output.none { it.contains("6h of about 8h") })
            composeRule.onNodeWithContentDescription(string(R.string.v2_insights_previous)).performScrollTo().performClick()
        }
        composeRule.onNodeWithText(string(R.string.v2_insights_today)).performClick()
        composeRule.waitForIdle()
        assertFalse(sleepSaid())
    }

    // --- Signal cards ---

    @Test
    fun everySignalCard_speaksItsValueUsualAndTrend_onceThroughItsChart() {
        show(realData)
        listOf(
            "Recovery 64%, Yellow zone, within your usual of 49 to 78%, rising over 7 days",
            "HRV 33 ms, within your usual of 28 to 38 ms, rising over 7 days",
            "Sleep performance 77%, within your usual of 73 to 83%, steady over 7 days, 7h 34m of about 9h 50m needed",
            "Sleep debt 44m, within your usual of 34m to 1h 43m, falling over 7 days",
        ).forEachIndexed { index, summary ->
            if (index > 0) composeRule.onNodeWithContentDescription("Next signal").performScrollTo().performClick()
            composeRule.onNodeWithTag("insights-carousel").assertExists()
            // One node says it — the chart — never a second copy on the value block.
            val speakers = composeRule.onAllNodes(hasContentDescription(summary, substring = true), useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals(summary, 1, speakers.size)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun recovery64_inItsUsual_readsYellow_withTheYellowLine() {
        show(MainUiState(signals = listOf(recovery)))
        assertEquals(listOf("In your usual range", "Yellow zone"), shown(MetricType.RECOVERY_SCORE, SIGNAL_PILL))
        assertEquals(listOf(string(R.string.insights_meaning_recovery_yellow_within)), shown(MetricType.RECOVERY_SCORE, SIGNAL_LINE))
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun recovery64_aboveItsUsual_isStillYellow_neverAGoodDay() {
        // Usual 40–60%: 64% is above it, and still a Yellow-zone score.
        val above = recovery.copy(normalLow = 40.0, normalHigh = 60.0, position = SignalPosition.ABOVE)
        show(MainUiState(signals = listOf(above)))
        assertEquals(listOf("Above your usual", "Yellow zone"), shown(MetricType.RECOVERY_SCORE, SIGNAL_PILL))
        assertEquals(listOf(string(R.string.insights_meaning_recovery_yellow_above)), shown(MetricType.RECOVERY_SCORE, SIGNAL_LINE))
        val said = everythingSaid()
        assertTrue(said.toString(), said.any { "Recovery 64%, Yellow zone, above your usual of 40 to 60%" in it })
        // The pills, the facts, the line and the chart's summary are all in [said]: none grades the day.
        listOf("good", "better", "quality").forEach { word -> assertTrue(word, said.none { it.contains(word, ignoreCase = true) }) }
    }

    @Test
    fun signalAccent_isRecoverysZoneMark_neverTealOrGrey_andEachOtherMetricsOwn() {
        val recoveryAccent = mutableMapOf<RecoveryZone, Pair<Color, Color>>()
        val pills = mutableMapOf<RecoveryZone, Pair<Color, Color>>()
        var teal = Color.Unspecified
        var grey = Color.Unspecified
        var hrvAccent = Color.Unspecified
        var hrvOwn = Color.Unspecified
        composeRule.setContent {
            SpartanTheme {
                mapOf(RecoveryZone.GREEN to 80.0, RecoveryZone.YELLOW to 64.0, RecoveryZone.RED to 20.0).forEach { (zone, score) ->
                    recoveryAccent[zone] = signalAccent(recovery.copy(latest = score)) to zoneMarkColor(zone)
                    pills[zone] = toneColor(zoneTone(zone)) to zoneColor(zone)
                }
                teal = MaterialTheme.colorScheme.primary
                grey = MaterialTheme.colorScheme.onSurfaceVariant
                hrvAccent = signalAccent(hrv)
                hrvOwn = metricAccent(MetricType.HRV_RMSSD)
            }
        }
        composeRule.waitForIdle()
        recoveryAccent.forEach { (zone, colours) ->
            assertEquals(zone.name, colours.second, colours.first)
            assertNotEquals(zone.name, teal, colours.first)
            assertNotEquals(zone.name, grey, colours.first)
        }
        assertEquals(hrvOwn, hrvAccent)
        // The zone pill is the zone's own text colour, for every zone.
        pills.forEach { (zone, colours) -> assertEquals(zone.name, colours.second, colours.first) }
    }

    @Test
    fun positionStatus_isNeutral_wherePillsAreShown_soColourNeverGradesTheDirection() {
        // signalStatus feeds Today's driver tiles and metric detail's pill as well as these cards.
        val rhr = Signal(MetricType.RESTING_HEART_RATE, 70.0, listOf(60.0, 61.0, 59.0, 60.0, 62.0, 70.0), 60.0, 61.0, SignalPosition.ABOVE, week.drop(1))
        val cases = listOf(
            hrv.copy(position = SignalPosition.ABOVE), hrv.copy(position = SignalPosition.BELOW), hrv,
            rhr, rhr.copy(position = SignalPosition.BELOW), recovery.copy(position = SignalPosition.ABOVE),
        )
        val tones = arrayOfNulls<Pair<String, Tone>>(cases.size)
        composeRule.setContent { SpartanTheme { cases.forEachIndexed { i, signal -> tones[i] = signalStatus(signal) } } }
        composeRule.waitForIdle()
        val said = tones.map { it!! }
        assertEquals(listOf("Above your usual", "Below your usual", "In your usual range", "Above your usual", "Below your usual", "Above your usual"), said.map { it.first })
        said.forEach { (label, tone) -> assertEquals(label, Tone.NEUTRAL, tone) }
    }

    @Test
    fun aCardsValue_isANumber_notASecondHeadline() {
        var numberSize = TextUnit.Unspecified
        composeRule.setContent {
            SpartanTheme {
                numberSize = MaterialTheme.typography.titleMedium.fontSize
                InsightsScreen(MainUiState(signals = listOf(hrv)), onOpenMetric = {}, onAddAction = { _, _ -> }, onAddLabResult = {})
            }
        }
        val node = composeRule.onNodeWithTag(signalCardTag(MetricType.HRV_RMSSD, SIGNAL_VALUE), useUnmergedTree = true).fetchSemanticsNode()
        val layout = mutableListOf<TextLayoutResult>().also { node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(it) }.single()
        assertEquals("33 ms", layout.layoutInput.text.text)
        assertEquals(numberSize, layout.layoutInput.style.fontSize)
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp") // the whole list composed, so a lab card cannot hide off-screen
    fun aWhoopRestingHeartRate_isASignalCard_neverALabResult() {
        // Six nights of WHOOP resting heart rate: assessed and given an insight card like any reading.
        val nights = listOf(58.0, 60.0, 59.0, 61.0, 60.0, 64.0).mapIndexed { i, v -> MetricReading(MetricType.RESTING_HEART_RATE, v, week[i + 1], id = i.toLong()) }
        val assessments = listOf(MetricEngine().assess(nights.last()))
        val insights = InsightEngine().generate(assessments)
        val rhrCard = insights.single()
        assertEquals(MetricType.RESTING_HEART_RATE, rhrCard.metric)
        val signal = SignalEngine.signal(MetricType.RESTING_HEART_RATE, nights)!!
        show(MainUiState(signals = listOf(signal), readings = nights, assessments = assessments, insights = insights))

        // Its one card is the signal card; "Lab results" holds only the empty state.
        assertEquals(1, composeRule.onAllNodesWithText("Resting heart rate", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithText(string(R.string.insights_labs_empty)).assertExists()
        val said = everythingSaid()
        assertTrue(said.toString(), said.any { "Resting heart rate 64 bpm" in it })
        // None of the lab card's population range or care prompt — those live in metric detail.
        (listOf(rhrCard.explanation, rhrCard.whyItMatters) + rhrCard.clinicianTriggers).forEach { text -> assertTrue(text, text !in said) }
        assertTrue(said.none { it.contains("60–100") || it.contains("chest pain", ignoreCase = true) })
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp") // every card on screen at once, so a repeat would be seen
    fun tryActions_neverRepeatAcrossTheCards() {
        val respiratory = Signal(MetricType.RESPIRATORY_RATE, 15.0, listOf(14.8, 15.0, 14.9, 15.1, 15.0, 14.9, 15.0), 14.9, 15.1, SignalPosition.WITHIN, week)
        show(realData.copy(signals = listOf(recovery, hrv, sleep, debt, respiratory)))
        val actionTitles = mutableListOf<String>()
        repeat(5) { page ->
            if (page > 0) composeRule.onNodeWithContentDescription("Next signal").performScrollTo().performClick()
            val texts = everythingSaid()
            actionTitles += listOf("Sleep wind-down routine", "Caffeine cutoff at 2 PM", "5-minute breathing protocol", "10-minute mobility flow", "Front-load your water").filter { it in texts }
        }
        assertEquals(5, actionTitles.size)
        assertEquals(actionTitles.size, actionTitles.toSet().size)
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun learningSignal_saysLearningOnce_withOneDayCount_andHasNoBand() {
        val learning = Signal(MetricType.HRV_RMSSD, 40.0, listOf(38.0, 40.0), null, null, SignalPosition.LEARNING)
        lateinit var facts: GlossaryFacts
        composeRule.setContent {
            SpartanTheme {
                facts = glossaryFacts(learning, MainUiState(), today = LocalDate.now())
                // Recovery alongside: its chart has a band legend, so the no-legend check below can see one.
                InsightsScreen(MainUiState(signals = listOf(recovery, learning)), onOpenMetric = {}, onAddAction = { _, _ -> }, onAddLabResult = {})
            }
        }
        assertNull(facts.usualLabel)
        assertEquals("1 of 5 days so far", facts.factsLine)
        assertEquals("HRV 40 ms, Spartan is still learning your usual, 1 of 5 days", facts.cardSummary)
        composeRule.onNodeWithContentDescription("Next signal").performScrollTo().performClick()
        // On the card: "learning" once (the pill), the day count once (the line under it), and a plain line with neither.
        val card = shown(MetricType.HRV_RMSSD, SIGNAL_PILL) + shown(MetricType.HRV_RMSSD, SIGNAL_FACTS) + shown(MetricType.HRV_RMSSD, SIGNAL_LINE)
        assertEquals(listOf("Learning your usual", "1 of 5 days so far", string(R.string.insights_meaning_learning)), card)
        assertEquals(1, card.count { it.contains("learn", ignoreCase = true) })
        assertEquals(1, card.count { Regex("""\d""").containsMatchIn(it) })
        // TalkBack hears the count once, in the card's one sentence.
        assertEquals(1, composeRule.onAllNodes(hasContentDescription("still learning your usual", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
        // The learning card has no usual-band legend.
        assertTrue(everythingSaid().none { Regex("""^Your usual \d""").containsMatchIn(it) })
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun aLearnedUsualWithoutAChart_isShownAsText_afterATenDayGap() {
        // Ten days of wear (Oct 1–10), then nothing until Oct 20: one reading in the week, so no chart.
        val days = (19 downTo 10).map { LocalDate.now().minusDays(it.toLong()) } + LocalDate.now()
        val values = listOf(40.0, 42.0, 44.0, 46.0, 48.0, 50.0, 52.0, 54.0, 56.0, 58.0, 64.0)
        val readings = values.mapIndexed { i, v -> MetricReading(MetricType.RECOVERY_SCORE, v, days[i], id = i.toLong()) }
        val gap = SignalEngine.signal(MetricType.RECOVERY_SCORE, readings)!!
        assertEquals(SignalPosition.ABOVE, gap.position) // usual 44.5–53.5 from the ten earlier days
        lateinit var facts: GlossaryFacts
        composeRule.setContent {
            SpartanTheme {
                facts = glossaryFacts(gap, MainUiState(), today = LocalDate.now())
                InsightsScreen(MainUiState(signals = listOf(gap)), onOpenMetric = {}, onAddAction = { _, _ -> }, onAddLabResult = {})
            }
        }
        assertEquals("Your usual 45–54%", facts.usualLabel)
        assertTrue(facts.factsLine, facts.factsLine!!.startsWith("Your usual 45–54%"))
        // Visible on the card, beside "Above your usual" and "Yellow zone" — not only to TalkBack.
        assertEquals(listOf("Above your usual", "Yellow zone"), shown(MetricType.RECOVERY_SCORE, SIGNAL_PILL))
        assertEquals(listOf(facts.factsLine), shown(MetricType.RECOVERY_SCORE, SIGNAL_FACTS))
        // No chart, so the value block is the one node that says the numbers.
        val summary = "Recovery 64%, Yellow zone, above your usual of 45 to 54%"
        assertEquals(1, composeRule.onAllNodes(hasContentDescription(summary, substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun sleepDebtsPaybackTip_followsTheLine_onlyAtOrAboveItsUsual() {
        val tip = string(R.string.glossary_debt_payback)
        var shownDebt by mutableStateOf(debt)
        composeRule.setContent {
            SpartanTheme { InsightsScreen(MainUiState(signals = listOf(shownDebt)), onOpenMetric = {}, onAddAction = { _, _ -> }, onAddLabResult = {}) }
        }
        mapOf(
            debt.copy(position = SignalPosition.ABOVE) to true,
            debt to true,
            debt.copy(position = SignalPosition.BELOW) to false,
            debt.copy(position = SignalPosition.LEARNING, normalLow = null, normalHigh = null) to false,
        ).forEach { (signal, withTip) ->
            composeRule.runOnIdle { shownDebt = signal }
            composeRule.waitForIdle()
            val line = shown(MetricType.SLEEP_DEBT, SIGNAL_LINE).single()
            assertEquals("${signal.position}: $line", withTip, line.endsWith(tip))
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun signalPager_followsTheChartBeforeExplanations_andAnnouncesEachSignalByName() {
        show(realData)
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        val page = composeRule.onNodeWithText("1 of 4 · Recovery").assert(polite).getUnclippedBoundsInRoot()
        val firstCard = composeRule.onNodeWithTag(signalCardTag(MetricType.RECOVERY_SCORE, SIGNAL_VALUE), useUnmergedTree = true).getUnclippedBoundsInRoot()
        val explanation = composeRule.onNodeWithText(string(R.string.daybreak_usual_question)).getUnclippedBoundsInRoot()
        assertTrue("$page / $firstCard", firstCard.bottom <= page.top)
        assertTrue("$page / $explanation", page.bottom <= explanation.top)
        // TalkBack hears which signal arrived, not silence.
        composeRule.onNodeWithContentDescription("Next signal").performClick()
        composeRule.onNodeWithText("2 of 4 · HRV").assert(polite)
    }

    // --- Where "your usual" comes from ---

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun usualNote_isOneTapAway_andExplainsTheSelectedSignalsBaseline() {
        show(realData)
        val question = composeRule.onNodeWithText(string(R.string.daybreak_usual_question))
        composeRule.onNodeWithTag(INSIGHTS_USUAL_NOTE_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("6 prior readings").assertExists()
        question.performClick()
        val note = composeRule.onNodeWithTag(INSIGHTS_USUAL_NOTE_TAG)
            .assertTextEquals("Your usual is the middle half of your own recent daily readings (up to 30), so one odd night barely moves it.")
            .getUnclippedBoundsInRoot()
        val firstCard = composeRule.onNodeWithTag(signalCardTag(MetricType.RECOVERY_SCORE, SIGNAL_VALUE), useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("$note / $firstCard", firstCard.bottom <= note.top)
        val minimum = SignalEngine.MIN_BASELINE_DAYS
        composeRule.onNodeWithText(context.resources.getQuantityString(R.plurals.daybreak_baseline, minimum, minimum)).assertExists()
        question.performClick()
        composeRule.onNodeWithTag(INSIGHTS_USUAL_NOTE_TAG).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun readings_includeAGapAndDoNotReuseAnotherSignalsValues() {
        val intermittent = hrv.copy(
            history = hrv.history.filterIndexed { index, _ -> index != 3 },
            dates = week.filterIndexed { index, _ -> index != 3 },
        )
        show(MainUiState(signals = listOf(intermittent, recovery)))
        composeRule.onNode(hasContentDescription("No reading for 1 day in this period.", substring = true)).assertExists()
        composeRule.onNodeWithText(string(R.string.daybreak_readings)).performClick()
        composeRule.onNodeWithText(string(R.string.daybreak_no_reading)).assertExists()
        composeRule.onNodeWithText("29 ms").assertExists()
        composeRule.onNodeWithText("0 ms").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Next signal").performClick()
        composeRule.onNodeWithText(string(R.string.daybreak_no_reading)).assertDoesNotExist()
        composeRule.onNodeWithText("29 ms").assertDoesNotExist()
    }

    // --- The day-to-day change apart from the period's trend ---

    /** 62, 72, 65, 31, no reading, 58, then 82% today: up on the day, falling over the week. */
    private val gapWeek = Signal(
        MetricType.RECOVERY_SCORE, 82.0, listOf(62.0, 72.0, 65.0, 31.0, 58.0, 82.0), 55.0, 72.0, SignalPosition.ABOVE,
        listOf(6L, 5L, 4L, 3L, 1L, 0L).map { LocalDate.now().minusDays(it) },
    )
    private val trendQuestion = "How is the trend worked out?"
    private val trendSplit = "Readings are split by count, not by date, into earlier and later groups. Missing days are left out."
    private val trendMiddle = "With an odd number of readings, the middle one is left out so both groups are the same size."

    private fun showSignals(vararg signals: Signal) = composeRule.setContent {
        SpartanTheme { InsightsScreen(MainUiState(signals = signals.toList()), onOpenMetric = {}, onAddAction = { _, _ -> }, onAddLabResult = {}) }
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun recoveryCard_saysTheDayToDayChange_onItsOwnLine_apartFromThePeriodTrend() {
        showSignals(gapWeek)
        assertEquals(listOf("Falling over 7 days"), shown(MetricType.RECOVERY_SCORE, SIGNAL_FACTS))
        assertEquals(listOf("Up from 58% yesterday"), shown(MetricType.RECOVERY_SCORE, SIGNAL_CHANGE))
        // TalkBack hears both once, through the chart, which keeps the missing day as a gap.
        val chart = composeRule.onAllNodes(
            hasContentDescription("falling over 7 days, Up from 58% yesterday", substring = true), useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertEquals(1, chart.size)
        val summary = chart.single().config[SemanticsProperties.ContentDescription].single()
        assertTrue(summary, summary.endsWith("No reading for 1 day in this period."))
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun trendQuestion_explainsTheComparisonInPlainWords_withBothAverages() {
        var signal by mutableStateOf(gapWeek)
        composeRule.setContent {
            SpartanTheme { InsightsScreen(MainUiState(signals = listOf(signal)), onOpenMetric = {}, onAddAction = { _, _ -> }, onAddLabResult = {}) }
        }
        composeRule.onNodeWithText(trendQuestion).performClick()
        composeRule.onNodeWithText("Up from 58% yesterday. Later readings averaged less than earlier ones.").assertExists()
        composeRule.onNodeWithText("Your 3 earlier readings averaged 66.3%. Your 3 later readings averaged 57%.").assertExists()
        composeRule.onNodeWithText(trendSplit).assertExists()
        composeRule.onNodeWithText(trendMiddle).assertDoesNotExist()
        // Five readings: the odd middle one is left out, so each group holds two.
        composeRule.runOnIdle { signal = gapWeek.copy(history = gapWeek.history.drop(1), dates = gapWeek.dates.drop(1)) }
        composeRule.onNodeWithText("Up from 58% yesterday. Later readings averaged about the same as earlier ones.").assertExists()
        composeRule.onNodeWithText("Your 2 earlier readings averaged 68.5%. Your 2 later readings averaged 70%.").assertExists()
        composeRule.onNodeWithText(trendMiddle).assertExists()
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun today_keepsTheDayToDayChange_withNoTrendToExplain() {
        showSignals(gapWeek)
        composeRule.onNodeWithText(string(R.string.v2_insights_today)).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("Up from 58% yesterday"), shown(MetricType.RECOVERY_SCORE, SIGNAL_CHANGE))
        composeRule.onNodeWithText(trendQuestion).assertDoesNotExist()
        // No chart today: the value block says the change, once.
        val speakers = composeRule.onAllNodes(hasContentDescription("Up from 58% yesterday", substring = true), useUnmergedTree = true)
        assertEquals(1, speakers.fetchSemanticsNodes().size)
    }

    @Test
    fun dayToDayChange_readsAsShown_downOrUnchanged_andNamesAnUndatedReading() {
        fun latest(value: Double) = gapWeek.copy(latest = value, history = gapWeek.history.dropLast(1) + value)
        val signal = mutableStateOf(latest(57.0))
        var facts: GlossaryFacts? = null
        composeRule.setContent { SpartanTheme { facts = glossaryFacts(signal.value, MainUiState(), today = LocalDate.now()) } }
        composeRule.waitForIdle()
        assertEquals("Down from 58% yesterday", facts!!.change)
        // 58.4% shows as 58%, so it is unchanged, never "up from 58%".
        signal.value = latest(58.4)
        composeRule.waitForIdle()
        assertEquals("Unchanged from 58% yesterday", facts!!.change)
        signal.value = gapWeek.copy(dates = emptyList())
        composeRule.waitForIdle()
        assertEquals("Up from the previous reading of 58%", facts!!.change)
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun otherSignals_haveNoDayToDayLine_andExplainTheirTrendAlone() {
        show(realData)
        composeRule.onNodeWithContentDescription("Next signal").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), shown(MetricType.HRV_RMSSD, SIGNAL_CHANGE))
        composeRule.onNodeWithText(trendQuestion).performClick()
        composeRule.onNodeWithText("Later readings averaged more than earlier ones.").assertExists()
        composeRule.onNodeWithText("Your 3 earlier readings averaged 30 ms. Your 3 later readings averaged 32 ms.").assertExists()
        composeRule.onNodeWithText(trendMiddle).assertExists()
    }

    /** Sleep debt's averages keep its own units, hours and minutes. */
    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun trendQuestion_saysSleepDebtsAverages_inHoursAndMinutes() {
        showSignals(
            Signal(
                MetricType.SLEEP_DEBT, 0.5, listOf(2.0, 1.5, 1.0, 0.5), 0.5, 1.5, SignalPosition.WITHIN,
                listOf(3L, 2L, 1L, 0L).map { LocalDate.now().minusDays(it) },
            ),
        )
        composeRule.onNodeWithText(trendQuestion).performClick()
        composeRule.onNodeWithText("Later readings averaged less than earlier ones.").assertExists()
        composeRule.onNodeWithText("Your 2 earlier readings averaged 1h 45m. Your 2 later readings averaged 45m.").assertExists()
    }

    /** Nine readings over 25 days: too few this week for a trend; over the month, two groups of four. */
    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun trendQuestion_overAMonth_groupsTheMonthsReadings_leavingTheOddMiddleOut() {
        showSignals(
            Signal(
                MetricType.RECOVERY_SCORE, 54.0, listOf(70.0, 68.0, 67.0, 65.0, 50.0, 60.0, 58.0, 56.0, 54.0), 55.0, 72.0, SignalPosition.BELOW,
                listOf(24L, 21L, 18L, 15L, 12L, 9L, 6L, 1L, 0L).map { LocalDate.now().minusDays(it) },
            ),
        )
        composeRule.onNodeWithText(trendQuestion).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.v2_insights_month)).performClick()
        composeRule.onNodeWithText(trendQuestion).performClick()
        composeRule.onNodeWithText("Down from 56% yesterday. Later readings averaged less than earlier ones.").assertExists()
        composeRule.onNodeWithText("Your 4 earlier readings averaged 67.5%. Your 4 later readings averaged 57%.").assertExists()
        composeRule.onNodeWithText(trendMiddle).assertExists()
    }

    @Test
    @Config(qualifiers = "w320dp-h3000dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun narrowPhoneAtDoubleText_keepsTheChangeAndTheTrendNoteWhole() {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                SpartanTheme { InsightsScreen(MainUiState(signals = listOf(gapWeek)), onOpenMetric = {}, onAddAction = { _, _ -> }, onAddLabResult = {}) }
            }
        }
        composeRule.onNodeWithText(trendQuestion).performScrollTo().performClick()
        val edge = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.right
        listOf(
            "Falling over 7 days", "Up from 58% yesterday", trendQuestion,
            "Up from 58% yesterday. Later readings averaged less than earlier ones.",
            "Your 3 earlier readings averaged 66.3%. Your 3 later readings averaged 57%.", trendSplit,
        ).forEach { text ->
            val node = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            val layout = mutableListOf<TextLayoutResult>().also { node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(it) }.single()
            // Wrapping text clips only in height or past the screen edge. (Its reported width overflow
            // is relaid at the full width, so it flags any line shorter than the card.)
            assertFalse("$text clipped: ${layout.size}", layout.didOverflowHeight)
            assertTrue("$text past the edge: ${node.boundsInRoot}", node.boundsInRoot.right <= edge)
        }
        // The change wraps on its own line under the trend, and the card still says it once.
        val trend = composeRule.onNodeWithTag(signalCardTag(MetricType.RECOVERY_SCORE, SIGNAL_FACTS), useUnmergedTree = true).getUnclippedBoundsInRoot()
        val change = composeRule.onNodeWithTag(signalCardTag(MetricType.RECOVERY_SCORE, SIGNAL_CHANGE), useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("$trend / $change", trend.bottom <= change.top)
        assertEquals(1, composeRule.onAllNodes(hasContentDescription("Up from 58% yesterday", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    // --- Usual ranges ---

    private fun hrvFacts(low: Double, high: Double): GlossaryFacts {
        val hrv = Signal(MetricType.HRV_RMSSD, 58.0, listOf(78.0, 70.0, 66.0, 75.0, 72.0, 58.0), low, high, SignalPosition.BELOW)
        lateinit var facts: GlossaryFacts
        composeRule.setContent {
            SpartanTheme {
                facts = glossaryFacts(hrv, MainUiState(), today = LocalDate.now())
                InsightsScreen(MainUiState(signals = listOf(hrv)), onOpenMetric = {}, onAddAction = { _, _ -> }, onAddLabResult = {})
            }
        }
        composeRule.waitForIdle()
        return facts
    }

    @Test
    fun collapsedUsual_readsAsOneValue() {
        val facts = hrvFacts(low = 78.0, high = 78.0)

        assertEquals("Your usual 78 ms", facts.usualLabel) // the chart band's legend
        listOfNotNull(facts.usualLine, facts.factsLine, facts.summary, facts.cardSummary).forEach {
            assertFalse(it, "78–78" in it || "78 to 78" in it)
        }
        composeRule.onNode(hasContentDescription("HRV 58 ms, below your usual of 78 ms", substring = true)).assertExists()
    }

    @Test
    fun spreadUsual_keepsTheRange_andTheChartLabelsItsBand() {
        val facts = hrvFacts(low = 62.0, high = 78.0)

        assertEquals("Your usual 62–78 ms", facts.usualLabel)
        composeRule.onNode(hasContentDescription("HRV 58 ms, below your usual of 62 to 78 ms", substring = true)).assertExists()
        // The chart draws the band's legend with its numbers (silent to TalkBack, which hears the summary).
        assertTrue(everythingSaid().contains("Your usual 62–78 ms"))
        // With a chart, the line under the value leaves the usual to the legend.
        assertFalse(facts.factsLine.orEmpty(), facts.factsLine.orEmpty().contains("Your usual"))
    }

    @Test
    fun valuesReadTheSameEverywhere() {
        assertEquals("1h 48m", formatMetricValue(1.8, MetricType.SLEEP_DEBT))
        // The low end of a sleep-debt range uses the same form as the high end.
        assertEquals("12m", formatNumber(0.2, MetricType.SLEEP_DEBT))
        assertEquals("1 session", formatMetricValue(1.0, MetricType.STRENGTH_SESSIONS))
        assertEquals("3 sessions", formatMetricValue(3.0, MetricType.STRENGTH_SESSIONS))
    }

    // --- Blood pressure stays out of the UI ---

    private fun lab(type: MetricType, value: Double) = MetricAssessment(
        MetricReading(type, value, LocalDate.of(2026, 10, 20), id = type.ordinal.toLong()),
        ClinicalStatus.NORMAL,
        TargetStatus.NO_TARGET,
        clinicalMessage = "",
        targetMessage = "",
    )

    @Test
    @Config(qualifiers = "w411dp-h3000dp") // the whole list composed, so a hidden card cannot hide off-screen
    fun bloodPressure_isNotShown_andTheScreenStillScrollsToTheEnd() {
        val bp = InsightCard(
            title = "Blood pressure",
            explanation = "Your current blood pressure entry is in the normal range.",
            whyItMatters = "Blood pressure is best confirmed with repeated seated readings under consistent conditions.",
            safeActions = emptyList(),
            clinicianTriggers = emptyList(),
            confidence = Confidence.MODERATE,
            metric = MetricType.SYSTOLIC_BP,
        )
        val glucose = bp.copy(
            title = "Fasting glucose",
            explanation = "Your fasting glucose is currently within the common reference range.",
            whyItMatters = "",
            metric = MetricType.FASTING_GLUCOSE,
        )
        show(
            MainUiState(
                insights = listOf(bp, bp.copy(metric = MetricType.DIASTOLIC_BP), glucose),
                assessments = listOf(lab(MetricType.SYSTOLIC_BP, 102.0), lab(MetricType.DIASTOLIC_BP, 67.0), lab(MetricType.FASTING_GLUCOSE, 92.0)),
            ),
        )

        // The other labs still show their values and generic healthcare prompt.
        val scroller = composeRule.onNode(hasScrollToNodeAction())
        scroller.performScrollToNode(hasText("92 mg/dL"))
        scroller.performScrollToNode(hasText("For questions about your health, speak with a healthcare professional."))
        val said = everythingSaid()
        listOf("blood pressure", "Systolic", "Diastolic", "mmHg").forEach { word ->
            assertTrue(word, said.none { it.contains(word, ignoreCase = true) })
        }
        // No disclaimer footer on Insights: the full one lives in You → About.
        assertTrue(said.none { it.contains("None of this is a diagnosis", ignoreCase = true) })
    }

    @Test
    fun addAResult_doesNotOfferBloodPressure() {
        composeRule.setContent { SpartanTheme { AddMetricScreen(onSave = { _, _, _ -> true }, onDone = {}) } }
        composeRule.onNodeWithText("Fasting glucose").performClick()
        composeRule.onNodeWithText("ApoB").assertExists() // the picker is open
        assertTrue(composeRule.onAllNodesWithText("Systolic BP").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Diastolic BP").fetchSemanticsNodes().isEmpty())
    }
}
