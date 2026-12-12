package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.local.UserProfileEntity
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.CoachingOptions
import com.spartan.domain.engine.MetricEngine
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.ui.screens.InsightsScreen
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.MetricDetailScreen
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h3000dp")
class AirbnbV2InsightsTest {
    private val compose = createComposeRule()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Context>()
            Shadows.shadowOf(app.packageManager).addOrUpdateActivity(ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = app.packageName
            })
        }
    }).around(compose)

    private val today = LocalDate.now()
    private fun signal(metric: MetricType, value: Double, newest: LocalDate = today) = Signal(
        metric, value, listOf(value - 1, value), null, null, SignalPosition.LEARNING,
        listOf(newest.minusDays(1), newest),
    )

    private fun show(state: MainUiState, onOpenConnections: () -> Unit = {}) = compose.setContent {
        SpartanTheme { InsightsScreen(state, {}, { _, _ -> }, {}, onOpenConnections) }
    }

    private fun said(): List<String> = compose.onAllNodes(SemanticsMatcher("all") { true }, useUnmergedTree = true)
        .fetchSemanticsNodes().flatMap {
            it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } +
                it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }

    @Test fun noSignals_offersTheLocalWhoopImportRoute_andNoSampleOrSelectionClaim() {
        var opened = 0
        show(MainUiState(profile = UserProfileEntity())) { opened++ }
        compose.onNodeWithText("Import the CSV files from your WHOOP export to see your signals here.").assertExists()
        compose.onNode(hasClickAction() and hasText("Open Connections")).performClick()
        assertEquals(1, opened)
        compose.onNodeWithText("No readings for this selection yet.").assertDoesNotExist()
        compose.onNodeWithText("SAMPLE DATA").assertDoesNotExist()
    }

    @Test fun emptyCategory_pointsBackToAvailableData_insteadOfSuggestingAnImport() {
        show(MainUiState(profile = UserProfileEntity(), signals = listOf(signal(MetricType.HRV_RMSSD, 47.0))))
        compose.onNodeWithText("Sleep", useUnmergedTree = true).performClick()
        compose.onNodeWithText("No readings for this selection yet.").assertExists()
        compose.onNodeWithText("Try another period or choose All.").assertExists()
        compose.onNodeWithText("Open Connections").assertDoesNotExist()
        compose.onNodeWithText("SAMPLE DATA").assertDoesNotExist()
        compose.onNodeWithText("All", useUnmergedTree = true).performClick()
        compose.onNodeWithText("47 ms", useUnmergedTree = true).assertExists()
    }

    @Test fun aGreenScoreCannotOverrideAGentlePlanOnInsights() {
        val type = MetricType.RECOVERY_SCORE
        val history = (0..6).map { MetricReading(type, if (it == 0) 82.0 else 60.0, today.minusDays(it.toLong())) }
        val plan = CoachingEngine().buildPlan(ReadinessSnapshot(today.toEpochDay(), recoveryScore = 82), CoachingOptions(painFlag = true))
        show(MainUiState(profile = UserProfileEntity(), signals = SignalEngine.signals(history), todayActivities = plan.activities))

        val texts = said()
        assertTrue(texts.toString(), texts.any { "82%" in it })
        assertTrue(texts.toString(), texts.any { "Today’s plan stays gentle" in it })
        assertFalse(texts.any { "quality session" in it || "10-minute mobility flow" in it })
    }

    @Test fun chart_compactMetricAndDateCaptions_areSilentUnderOneCompleteSummary() {
        val hrv = signal(MetricType.HRV_RMSSD, 47.0)
        show(MainUiState(profile = UserProfileEntity(), signals = listOf(hrv)))
        compose.onNodeWithText("HRV · 46–47 ms", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("HRV · 46–47 ms").assertDoesNotExist()
        val descriptions = compose.onAllNodes(hasContentDescription("HRV 47 ms", substring = true), useUnmergedTree = true)
            .fetchSemanticsNodes().flatMap { it.config[SemanticsProperties.ContentDescription] }
        assertEquals(1, descriptions.size)
        val summary = descriptions.single()
        val format = java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", java.util.Locale.getDefault())
        assertTrue(summary, "2 readings from ${hrv.dates.first().format(format)} to ${hrv.dates.last().format(format)}" in summary)
        assertTrue(summary, "lowest 46 ms, highest 47 ms" in summary)
    }

    @Test
    @Config(qualifiers = "w320dp-h3400dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun at200Percent_thePagerCaptionsAndPlannedActionKeepRoomForTheirLabels() {
        val metric = MetricType.RESTING_HEART_RATE
        val action = ActionPlaybook.forMetric(metric).first()
        val state = MainUiState(
            signals = listOf(signal(metric, 61.0), signal(MetricType.HRV_RMSSD, 47.0)),
            todayActivities = listOf(ActionPlaybook.toActivity(action, metric, today.toEpochDay())),
        )
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                SpartanTheme { InsightsScreen(state, {}, { _, _ -> }, {}) }
            }
        }
        compose.onNodeWithContentDescription("Next signal").assertWidthIsAtLeast(48.dp)
        compose.onNodeWithText("Resting heart rate · 60–61 bpm", useUnmergedTree = true).assertExists()
        val title = compose.onNodeWithText(action.title, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val status = compose.onNodeWithText("In today's plan", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("Action must have room to wrap before the status: $title / $status", title.width > 0 && title.bottom <= status.top)
    }

    @Test fun aSingleReading_onlyOffersAComparisonThatTheWiderWindowCanShow() {
        show(MainUiState(signals = listOf(signal(MetricType.HRV_RMSSD, 47.0))))
        compose.onNodeWithText("Today").performClick()
        compose.onNodeWithText("Choose Month to compare recent readings.", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Month").performClick()
        compose.onNodeWithText("HRV · 46–47 ms", useUnmergedTree = true).assertExists()
    }

    @Test fun aFutureLabCannotReplaceARecordedResultOrInfluenceItsTrend() {
        val entries = listOf(92.0, 98.0, 94.0).mapIndexed { index, value ->
            MetricReading(MetricType.FASTING_GLUCOSE, value, today.minusDays(1).plusDays(index.toLong()), id = index.toLong())
        }
        show(MainUiState(profile = UserProfileEntity(), readings = entries, assessments = listOf(MetricEngine().assess(entries.last()))))
        compose.onNodeWithText("98 mg/dL").assertExists()
        compose.onNodeWithText("Up from your previous entry of 92 mg/dL.").assertExists()
        compose.onNodeWithText("94 mg/dL").assertDoesNotExist()
    }

    @Test fun choosingSleep_showsSleepAndLeavesRecoveryOutOfTheCarousel() {
        show(MainUiState(profile = UserProfileEntity(), signals = listOf(
            signal(MetricType.RECOVERY_SCORE, 62.0), signal(MetricType.SLEEP_PERFORMANCE, 79.0),
        )))
        compose.onNodeWithText("Sleep", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Sleep performance", useUnmergedTree = true).assertExists()
        assertTrue(said().none { "Recovery 62%" in it })
    }

    @Test fun choosingToday_doesNotPresentAStaleReadingAsTodays() {
        show(MainUiState(profile = UserProfileEntity(), signals = listOf(signal(MetricType.HRV_RMSSD, 47.0, today.minusDays(10)))))
        compose.onNodeWithText("Month", useUnmergedTree = true).performClick()
        compose.onNodeWithText("47 ms", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Today", useUnmergedTree = true).performClick()
        compose.onNodeWithText("No readings for this selection yet.").assertExists()
        assertTrue(said().none { "HRV 47 ms" in it })
    }

    @Test fun labList_showsOwnValueWithoutClinicalClassification() {
        val reading = MetricReading(MetricType.FASTING_GLUCOSE, 112.0, today, id = 1)
        val assessment = MetricEngine().assess(reading)
        show(MainUiState(profile = UserProfileEntity(), readings = listOf(reading), assessments = listOf(assessment)))
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("112 mg/dL"))
        compose.onNodeWithText("112 mg/dL").assertExists()
        val all = said()
        assertTrue(all.toString(), all.none { it == "Above range" || it == "Normal" || it == assessment.clinicalMessage })
        assertTrue(all.toString(), all.any { it.contains("healthcare professional") })
    }

    @Test fun metricDetail_ignoresStoredClinicalAndTargetInterpretations() {
        val reading = MetricReading(MetricType.FASTING_GLUCOSE, 112.0, today, id = 1)
        val assessment = MetricEngine().assess(reading)
        compose.setContent {
            SpartanTheme {
                MetricDetailScreen(MainUiState(readings = listOf(reading), assessments = listOf(assessment)),
                    MetricType.FASTING_GLUCOSE, {}, {}, {}, { _, _ -> })
            }
        }
        val all = said()
        assertTrue(all.toString(), all.none { it == "Above range" || it == "Normal" || it == assessment.clinicalMessage })
        assertTrue(all.toString(), all.any { it.contains("healthcare professional") })
    }

    @Test fun openingHrvDetails_keepsTheCardsLatestAndBaseline_whenImportContainsFutureReadings() {
        openHrvDetailsWithExcludedReading(90.0, today.plusDays(1))
    }

    @Test fun openingHrvDetails_keepsTheCardsLatestAndBaseline_whenImportContainsNonfiniteReadings() {
        openHrvDetailsWithExcludedReading(Double.NaN, today.minusDays(6))
    }

    private fun openHrvDetailsWithExcludedReading(excludedValue: Double, excludedDate: LocalDate) {
        // The five prior valid days have a hand-calculated middle half of 30–34 ms.
        val readings = listOf(28.0, 30.0, 32.0, 34.0, 36.0, 33.0).mapIndexed { index, value ->
            MetricReading(MetricType.HRV_RMSSD, value, today.minusDays(5L - index), id = index.toLong())
        } + MetricReading(MetricType.HRV_RMSSD, excludedValue, excludedDate, id = 99)
        val state = MainUiState(profile = UserProfileEntity(), readings = readings,
            signals = SignalEngine.signals(readings))
        var opened by mutableStateOf<MetricType?>(null)
        compose.setContent {
            SpartanTheme {
                val metric = opened
                if (metric == null) InsightsScreen(state, { opened = it }, { _, _ -> }, {})
                else MetricDetailScreen(state, metric, {}, {}, {}, { _, _ -> })
            }
        }
        compose.onNodeWithText("Your usual 30–34 ms", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("33 ms", useUnmergedTree = true).assertExists()
        compose.onNode(hasClickAction() and hasText("HRV")).performClick()
        compose.onNode(hasContentDescription(
            "HRV, last 6 readings: lowest 28 ms, highest 36 ms, latest 33 ms, your usual 30 to 34 ms",
            substring = true,
        )).assertExists()
    }
}
