package com.spartan.ui

import android.app.Application
import androidx.activity.ComponentActivity
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.CoachingOptions
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.PendingReason
import com.spartan.domain.engine.VerdictEngine
import com.spartan.domain.model.DayFeel
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.ui.screens.CheckInScreen
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.WhoopImportInfo
import com.spartan.ui.theme.SpartanTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Today asks how the person feels only on a day without a score, and never shows the answer as one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h1500dp")
class FeelQuestionTest {
    private val compose = createComposeRule()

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
    }).around(compose)

    private val day = LocalDate.now().toEpochDay()
    private val question = "How do you feel today?"

    private fun oldFiles(feel: DayFeel? = null, pain: Boolean = false): MainUiState {
        val stale = ReadinessSnapshot(day, recoveryScore = 80, band = ReadinessBand.PRIMED, isStale = true, cycleEpochDay = day - 2)
        val input = feel?.let { ReadinessSnapshot(day, band = it.band, feel = it) } ?: stale
        val plan = CoachingEngine().buildPlan(input, CoachingOptions(maxActivities = 5, minActivities = 3, painFlag = pain))
        return MainUiState(
            verdict = VerdictEngine.verdict(stale, null), todayActivities = plan.activities, dayFeel = plan.feel, whoopIsMock = false,
            whoopSource = WhoopSource.IMPORT, whoopImportInfo = WhoopImportInfo(5, day - 6, day - 2), onboardingComplete = true, contextEpochDay = day,
        )
    }

    private fun show(state: MainUiState, onFeel: (DayFeel) -> Unit = {}) = compose.setContent {
        SpartanTheme { CheckInScreen(state, {}, {}, {}, {}, {}, {}, onFeel = onFeel) }
    }

    @Test
    fun withOldFiles_itAsks_andPassesTheAnswerOn() {
        val picked = mutableListOf<DayFeel>()
        show(oldFiles()) { picked += it }
        compose.onNodeWithText(question).assertIsDisplayed()
        listOf("Worn out", "A bit tired", "Good").forEach { compose.onNodeWithText(it).assertHeightIsAtLeast(48.dp).performClick() }
        assertEquals(DayFeel.entries.toList(), picked)
    }

    @Test
    fun whenWhoopCannotBeReached_aPlanAlreadyMadeIsNotAskedAbout() {
        show(oldFiles().copy(verdict = MorningVerdict.Pending(PendingReason.SYNC_FAILED), whoopSource = WhoopSource.NONE))
        compose.onAllNodesWithText(question).assertCountEquals(0)
    }

    @Test
    fun withNoDataAtAll_itAsksToo() {
        show(MainUiState(verdict = MorningVerdict.Pending(PendingReason.NO_DATA), whoopIsMock = false, onboardingComplete = true, contextEpochDay = day))
        compose.onNodeWithText(question).assertIsDisplayed()
    }

    @Test
    fun afterAnAnswer_todayGivesAnAnswer_saysWhereItCameFrom_andCanBeChanged() {
        show(oldFiles(DayFeel.TIRED))
        compose.onNodeWithText("Go easier today").assertIsDisplayed()
        compose.onNodeWithText("Planned from how you feel: a bit tired").assertIsDisplayed()
        compose.onNodeWithText("There is no score for today yet.").assertIsDisplayed()
        compose.onAllNodesWithText("No score for today yet").assertCountEquals(0)
        compose.onAllNodesWithText(question).assertCountEquals(0)

        compose.onNodeWithText("Change my answer").performClick()
        compose.onNodeWithText(question).assertIsDisplayed()
        compose.onNodeWithText("A bit tired").assertIsSelected()
    }

    @Test
    fun aPainDay_neverAsks() {
        show(oldFiles(pain = true))
        compose.onAllNodesWithText(question).assertCountEquals(0)
    }

    @Test
    fun aScoredDay_neverAsks() {
        val scored = ReadinessSnapshot(day, recoveryScore = 60, band = ReadinessBand.BALANCED)
        show(oldFiles().copy(verdict = VerdictEngine.verdict(scored, null), todayActivities = CoachingEngine().buildPlan(scored).activities))
        compose.onAllNodesWithText(question).assertCountEquals(0)
    }
}
