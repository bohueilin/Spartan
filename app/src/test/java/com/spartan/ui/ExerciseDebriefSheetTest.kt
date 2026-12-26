package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.TimeOfDay
import com.spartan.ui.screens.ExerciseDebriefSheet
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

/** The optional sheet after a training activity is checked off: effort, pain and minutes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h1300dp")
class ExerciseDebriefSheetTest {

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

    private val cardio = DailyActivity(
        id = "a", title = "Steady cardio", category = ActivityCategory.ZONE2, priority = ActivityPriority.RECOMMENDED,
        whyItMatters = "", estimatedMinutes = 25, intensity = Intensity.MODERATE, bestTimeOfDay = TimeOfDay.MORNING, ruleId = "r",
    )
    private val saved = mutableListOf<Triple<Int, Int, Boolean>>()
    private var skipped = 0

    private fun showDebrief(alreadyLogged: Boolean = false) = composeRule.setContent {
        SpartanTheme { ExerciseDebriefSheet(cardio, alreadyLogged, { minutes, effort, pain -> saved += Triple(minutes, effort, pain) }, { skipped++ }) }
    }

    private val slider get() = composeRule.onNodeWithContentDescription("Effort, 1 to 10")

    @Test
    fun unchanged_itSavesThePlannedMinutesAndAMiddleEffort() {
        showDebrief()
        composeRule.onNode(isHeading() and hasText("How was it?")).assertExists()
        composeRule.onNodeWithText("Steady cardio").assertExists()
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf(Triple(25, 5, false)), saved)
    }

    @Test
    fun everyAnswerIsSavedAsGiven() {
        showDebrief()
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(8f) }
        composeRule.onNodeWithText("Pain or concerning symptoms").performClick()
        composeRule.onNode(hasSetTextAction()).performTextReplacement("40")
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf(Triple(40, 8, true)), saved)
    }

    @Test
    fun minutesTakeDigits_andBlankMeansAsPlanned() {
        showDebrief()
        composeRule.onNode(hasSetTextAction()).performTextReplacement("40 min")
        composeRule.onNode(hasSetTextAction()).assert(hasText("40"))
        composeRule.onNode(hasSetTextAction()).performTextReplacement("")
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf(Triple(25, 5, false)), saved)
    }

    @Test
    fun theSliderSaysItsNameAndItsNumber_once() {
        showDebrief()
        slider.assert(hasStateDescription("5"))
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }
        slider.assert(hasStateDescription("6"))
        composeRule.onNodeWithText("Effort", substring = true).assertDoesNotExist()
        composeRule.onAllNodesWithContentDescription("1 is very easy, 10 is very hard").assertCountEquals(1)
    }

    @Test
    fun painIsOneSwitch_offToStart_withWhatItChangesBesideIt() {
        showDebrief()
        composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertCountEquals(1)
        composeRule.onNodeWithText("Pain or concerning symptoms").assertIsOff().assertHeightIsAtLeast(48.dp).performClick()
        composeRule.onNodeWithText("Pain or concerning symptoms").assertIsOn()
        composeRule.onNodeWithText("Your effort and pain answers shape next week's plan. Pain means we go gentler. Never push through it.").assertExists()
    }

    @Test
    fun aSecondSessionOfTheSameKindIsSaid_beforeItIsSaved() {
        showDebrief(alreadyLogged = true)
        composeRule.onNodeWithText("You already logged", substring = true).assert(hasText("Saving adds another session.", substring = true))
    }

    @Test
    fun skip_savesNothing() {
        showDebrief()
        composeRule.onNodeWithText("You already logged", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Skip").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, skipped)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun rotationKeepsEveryAnswer() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            SpartanTheme { ExerciseDebriefSheet(cardio, false, { minutes, effort, pain -> saved += Triple(minutes, effort, pain) }, {}) }
        }
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(9f) }
        composeRule.onNodeWithText("Pain or concerning symptoms").performClick()
        composeRule.onNode(hasSetTextAction()).performTextReplacement("30")

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf(Triple(30, 9, true)), saved)
    }
}
