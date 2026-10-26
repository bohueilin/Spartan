package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.local.UserProfileEntity
import com.spartan.domain.engine.MetricEngine
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.screens.InsightsScreen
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
    private fun signal(metric: MetricType, value: Double, newest: LocalDate = today) = Signal(
        metric, value, listOf(value - 1, value), null, null, SignalPosition.LEARNING,
        listOf(newest.minusDays(1), newest),
    )

    private fun show(state: MainUiState) = compose.setContent {
        SpartanTheme { InsightsScreen(state, {}, { _, _ -> }, {}) }
    }

    private fun said(): List<String> = compose.onAllNodes(SemanticsMatcher("all") { true }, useUnmergedTree = true)
        .fetchSemanticsNodes().flatMap {
            it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } +
                it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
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
