package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.local.UserProfileEntity
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.CoachingOptions
import com.spartan.domain.engine.MetricEngine
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.ui.screens.InsightsScreen
import com.spartan.ui.screens.LabResultsScreen
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.MetricDetailScreen
import com.spartan.ui.theme.SpartanTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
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

    private fun showLabs(vararg entries: MetricReading) = compose.setContent {
        val state = MainUiState(profile = UserProfileEntity(), readings = entries.toList(), assessments = listOf(MetricEngine().assess(entries.last())))
        SpartanTheme { LabResultsScreen(state, onOpenMetric = {}, onAddLabResult = {}, onOpenConnections = {}, onBack = {}) }
    }

    /** The strongest score there is, on a day that has to stay gentle: Insights shows it and suggests nothing. */
    @Test fun aGreenScoreCannotOverrideAGentlePlanOnInsights() {
        val type = MetricType.RECOVERY_SCORE
        val history = (0..6).map { MetricReading(type, if (it == 0) 82.0 else 60.0, today.minusDays(it.toLong())) }
        val plan = CoachingEngine().buildPlan(ReadinessSnapshot(today.toEpochDay(), recoveryScore = 82), CoachingOptions(painFlag = true))
        compose.setContent {
            SpartanTheme {
                InsightsScreen(
                    MainUiState(profile = UserProfileEntity(), signals = SignalEngine.signals(history), todayActivities = plan.activities),
                    onOpenMetric = {}, onOpenLabs = {}, onOpenConnections = {},
                )
            }
        }
        val said = compose.everythingSaid()
        assertTrue(said.toString(), said.any { "82%" in it })
        val suggestions = plan.activities.map { it.title } + listOf("quality session", "Loosen hips and shoulders", "Add to today", "push", "harder", "good day")
        suggestions.forEach { word -> assertTrue(word, said.none { it.contains(word, ignoreCase = true) }) }
    }

    @Test fun aFutureLabCannotReplaceARecordedResultOrInfluenceItsTrend() {
        showLabs(*listOf(92.0, 98.0, 94.0).mapIndexed { index, value ->
            MetricReading(MetricType.FASTING_GLUCOSE, value, today.minusDays(1).plusDays(index.toLong()), id = index.toLong())
        }.toTypedArray())
        compose.onNodeWithText("98 mg/dL", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("92 mg/dL before", useUnmergedTree = true).assertExists()
        assertTrue(compose.everythingSaid().none { "94" in it })
    }

    @Test fun labList_showsOwnValueWithoutClinicalClassification() {
        val reading = MetricReading(MetricType.FASTING_GLUCOSE, 112.0, today, id = 1)
        showLabs(reading)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("112 mg/dL"))
        val said = compose.everythingSaid()
        assertTrue(said.toString(), "112 mg/dL" in said)
        assertTrue(said.toString(), said.none { it == "Above range" || it == "Normal" || it == MetricEngine().assess(reading).clinicalMessage })
        assertTrue(said.toString(), said.any { it.contains("healthcare professional") })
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
        val all = compose.everythingSaid()
        assertTrue(all.toString(), all.none { it == "Above range" || it == "Normal" || it == assessment.clinicalMessage })
        assertTrue(all.toString(), all.any { it.contains("healthcare professional") })
    }

    @Test fun openingHrvDetails_keepsTheRowsLatestAndUsual_whenImportContainsFutureReadings() {
        openHrvDetailsWithExcludedReading(90.0, today.plusDays(1))
    }

    @Test fun openingHrvDetails_keepsTheRowsLatestAndUsual_whenImportContainsNonfiniteReadings() {
        openHrvDetailsWithExcludedReading(Double.NaN, today.minusDays(6))
    }

    private fun openHrvDetailsWithExcludedReading(excludedValue: Double, excludedDate: LocalDate) {
        // The five prior valid days have a hand-calculated middle 8 in 10 of 29 to 35 ms.
        val readings = listOf(28.0, 30.0, 32.0, 34.0, 36.0, 33.0).mapIndexed { index, value ->
            MetricReading(MetricType.HRV_RMSSD, value, today.minusDays(5L - index), id = index.toLong())
        } + MetricReading(MetricType.HRV_RMSSD, excludedValue, excludedDate, id = 99)
        val state = MainUiState(profile = UserProfileEntity(), readings = readings,
            signals = SignalEngine.signals(readings))
        var opened by mutableStateOf<MetricType?>(null)
        compose.setContent {
            SpartanTheme {
                val metric = opened
                if (metric == null) InsightsScreen(state, onOpenMetric = { opened = it }, onOpenLabs = {}, onOpenConnections = {})
                else MetricDetailScreen(state, metric, {}, {}, {}, { _, _ -> })
            }
        }
        compose.onNodeWithContentDescription("HRV 33 ms, within your usual of 29 to 35 ms").performClick()
        val detail = compose.everythingSaid()
        assertTrue(detail.toString(), detail.any { "33 ms" in it } && detail.any { "29 to 35 ms" in it })
        assertTrue(detail.toString(), detail.none { "latest 90 ms" in it || "NaN" in it })
    }
}
