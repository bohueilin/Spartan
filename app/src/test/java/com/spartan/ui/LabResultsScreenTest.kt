package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.local.UserProfileEntity
import com.spartan.domain.engine.MetricEngine
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.screens.LabResultsScreen
import com.spartan.ui.screens.MainUiState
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

/**
 * Lab results and body answers "what have I measured, and when?": each entry's own value and date
 * beside the person's previous one, in one fixed order, and never a class, a range or a direction.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h3000dp")
class LabResultsScreenTest {
    private val compose = createComposeRule()

    /** Release unit tests have no activity entry of their own for Compose. */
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
    private var id = 0L
    private fun entry(type: MetricType, value: Double?, daysAgo: Long = 0, note: String = "") =
        MetricReading(type, value, today.minusDays(daysAgo), note, id = ++id)

    /** The state the view model builds from [entries]: the newest of each kind is its assessment. */
    private fun state(vararg entries: MetricReading) = MainUiState(
        profile = UserProfileEntity(), readings = entries.toList(),
        assessments = entries.groupBy { it.type }.values.map { kind -> MetricEngine().assess(kind.maxWith(compareBy({ it.recordedAt }, { it.id }))) },
    )

    private fun show(state: MainUiState, onOpenMetric: (MetricType) -> Unit = {}, onAdd: () -> Unit = {}, onOpenConnections: () -> Unit = {}) =
        compose.setContent { SpartanTheme { LabResultsScreen(state, onOpenMetric, onAdd, onOpenConnections, onBack = {}) } }

    private fun headings() = compose.onAllNodes(isHeading()).fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].single().text }
    private fun short(day: LocalDate, pattern: String = if (day.year == today.year) "MMM d" else "MMM d, yyyy") = day.format(DateTimeFormatter.ofPattern(pattern))

    @Test fun resultsSitInTheirGroups_inOneFixedOrder_andAnEmptyGroupIsLeftOut() {
        show(
            state(
                entry(MetricType.APOB, null), entry(MetricType.WEIGHT, 77.6), entry(MetricType.VITAMIN_D_25OH, 34.0),
                entry(MetricType.WAIST_TO_HEIGHT_RATIO, 0.48), entry(MetricType.FASTING_GLUCOSE, 91.0),
            ),
        )
        assertEquals(listOf("Lab results and body", "Labs", "Body", "Waiting for results"), headings())
        val order = listOf("Labs", "Fasting glucose", "Vitamin D 25-OH", "Body", "Weight", "Waist-to-height ratio", "Waiting for results", "ApoB")
        val tops = order.map { compose.onNodeWithText(it).getUnclippedBoundsInRoot().top.value }
        assertEquals(tops.sorted(), tops)
        compose.onNodeWithText("Your own results over time. One value is not a diagnosis.").assertExists()
    }

    @Test fun whatIsNeitherALabNorTheBody_keepsAPlaceOfItsOwn() {
        show(state(entry(MetricType.STRENGTH_SESSIONS, 3.0), entry(MetricType.CUSTOM, 12.0), entry(MetricType.HDL_C, 52.0)))
        assertEquals(listOf("Lab results and body", "Labs", "Other"), headings())
        compose.onNodeWithText("3 sessions", useUnmergedTree = true).assertExists()
    }

    @Test fun aRow_saysTheValueTheDayAndTheOneBefore_andOpensItsPage() {
        var opened: MetricType? = null
        show(state(entry(MetricType.FASTING_GLUCOSE, 96.0, 40), entry(MetricType.FASTING_GLUCOSE, 91.0, 12)), onOpenMetric = { opened = it })
        val day = short(today.minusDays(12))
        listOf("Fasting glucose", day, "91 mg/dL", "96 mg/dL before").forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertExists() }
        val row = compose.onNodeWithContentDescription("Fasting glucose, 91 mg/dL, $day, 96 mg/dL before")
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals("Open Fasting glucose details", row.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        row.performClick()
        assertEquals(MetricType.FASTING_GLUCOSE, opened)
    }

    @Test fun aResultFromAnotherYear_carriesTheYear_andAFirstOneHasNothingBefore() {
        val old = today.minusYears(1)
        show(state(MetricReading(MetricType.HDL_C, 52.0, old, id = 1)))
        compose.onNodeWithContentDescription("HDL-C, 52 mg/dL, ${short(old, "MMM d, yyyy")}").assertExists()
        compose.onNodeWithText("before", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun twoEntriesOnOneDay_theLaterOneCounts() {
        show(state(entry(MetricType.WEIGHT, 78.4), entry(MetricType.WEIGHT, 77.6)))
        compose.onNodeWithContentDescription("Weight, 77.6 kg, ${short(today)}, 78.4 kg before").assertExists()
    }

    @Test fun aResultThatIsNotBack_saysSo_hasNoNumber_andKeepsTheEarlierOne() {
        show(state(entry(MetricType.LPA, null, 5), entry(MetricType.CAC, null, 5), entry(MetricType.APOB, 88.0, 300), entry(MetricType.APOB, null, 5)))
        val day = short(today.minusDays(5))
        assertEquals(listOf("Lab results and body", "Waiting for results"), headings())
        compose.onNodeWithContentDescription("Lp(a), Lipoprotein(a), Not back yet, $day").assertExists()
        compose.onNodeWithContentDescription("CAC, Coronary artery calcium, Not back yet, $day").assertExists()
        compose.onNodeWithContentDescription("ApoB, Apolipoprotein B, Not back yet, $day, 88 mg/dL before").assertExists()
    }

    @Test fun aNameInShort_isWrittenOutOnce_withOrWithoutItsResult() {
        show(state(entry(MetricType.APOB, 88.0, 5)))
        assertEquals(listOf("Lab results and body", "Labs"), headings())
        compose.onAllNodes(hasText("Apolipoprotein B"), useUnmergedTree = true).assertCountEquals(1)
    }

    /** Values that would each carry a class or a population range somewhere else. */
    @Test fun noValueIsClassed_ranked_orGivenADirection() {
        val state = state(
            entry(MetricType.FASTING_GLUCOSE, 96.0, 90), entry(MetricType.FASTING_GLUCOSE, 118.0), entry(MetricType.TRIGLYCERIDES, 260.0), entry(MetricType.HDL_C, 31.0),
            entry(MetricType.VITAMIN_D_25OH, 12.0), entry(MetricType.BMI, 31.4), entry(MetricType.WAIST_CIRCUMFERENCE, 108.0), entry(MetricType.CAC, 220.0),
        )
        show(state)
        val said = compose.everythingSaid()
        assertTrue(said.toString(), "118 mg/dL" in said && "31.4" in said)
        state.assessments.map { it.clinicalMessage }.forEach { message -> assertTrue(message, message !in said) }
        listOf("normal", "range", "above", "below", "high", "low", "risk", "elevated", "deficient", "obese", "overweight", "better", "worse", "up from", "down from", "target").forEach { word ->
            assertTrue(word, said.none { Regex("\\b$word\\b", RegexOption.IGNORE_CASE).containsMatchIn(it) })
        }
    }

    @Test fun bloodPressureAndTheWearablesReadings_areNotHere() {
        show(state(entry(MetricType.SYSTOLIC_BP, 102.0), entry(MetricType.DIASTOLIC_BP, 67.0), entry(MetricType.RESTING_HEART_RATE, 58.0), entry(MetricType.WEIGHT, 77.6)))
        assertEquals(listOf("Lab results and body", "Body"), headings())
        val said = compose.everythingSaid()
        listOf("BP", "blood pressure", "mmHg", "heart rate").forEach { word -> assertTrue(word, said.none { it.contains(word, ignoreCase = true) }) }
    }

    @Test fun sampleResults_areLabelled_andTheLabelOpensTheirData() {
        var opened = 0
        show(state(entry(MetricType.FASTING_GLUCOSE, 108.0, note = "Seed demo data")), onOpenConnections = { opened++ })
        compose.onNodeWithText("Sample data").performClick()
        assertEquals(1, opened)
    }

    /** Someone looking round the sample can add a result of their own on top of a sample one. */
    @Test fun aSampleValueBehindAnOwnResult_isLabelledToo() {
        show(state(entry(MetricType.WEIGHT, 81.2, note = "Seed demo data"), entry(MetricType.WEIGHT, 77.6)))
        compose.onNodeWithText("81.2 kg before", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Sample data").assertExists()
    }

    @Test fun ownResults_carryNoSampleLabel_andEndWithWhoToAsk() {
        show(state(entry(MetricType.FASTING_GLUCOSE, 91.0)))
        compose.onNodeWithText("Sample data").assertDoesNotExist()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("For questions about your health, speak with a healthcare professional."))
    }

    @Test fun addAResult_isAlwaysInReach_evenBeforeTheFirstOne() {
        var added = 0
        show(state(), onAdd = { added++ })
        assertEquals(listOf("Lab results and body"), headings())
        compose.onNodeWithText("Keep your blood tests and weigh-ins here, and see how they change.").assertExists()
        compose.onNodeWithText("Sample data").assertDoesNotExist()
        compose.onNodeWithText("Add a result").performClick()
        assertEquals(1, added)
    }

    @Test
    @Config(qualifiers = "w320dp-h6000dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun atTheLargestTextOnANarrowPhone_theValueMovesUnderTheWords() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                SpartanTheme {
                    LabResultsScreen(
                        state(
                            entry(MetricType.TRIGLYCERIDES, 134.0, 400, "Seed demo data"), entry(MetricType.TRIGLYCERIDES, 118.0, 12, "Seed demo data"), entry(MetricType.WAIST_TO_HEIGHT_RATIO, 0.48, 400),
                            entry(MetricType.APOB, null), entry(MetricType.CAC, null), entry(MetricType.EXERCISE_MINUTES, 150.0),
                        ),
                        {}, {}, {}, {},
                    )
                }
            }
        }
        compose.assertEveryTextIsWhole()
        val name = compose.onNodeWithText("Triglycerides", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val value = compose.onNodeWithText("118 mg/dL", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("$name / $value", value.top >= name.bottom && value.left == name.left)
    }
}
