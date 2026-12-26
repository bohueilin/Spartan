package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.domain.model.ReflectionMood
import com.spartan.ui.screens.ReflectionSheet
import com.spartan.ui.theme.SpartanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class ReflectionSheetTest {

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

    @Test
    fun anUnsavedAnswer_isNotCarriedToTheNextDay() {
        var day by mutableStateOf(100L)
        val saved = mutableListOf<Pair<ReflectionMood, String>>()
        composeRule.setContent {
            SpartanTheme {
                ReflectionSheet(day, onSave = { mood, note -> saved += mood to note }, onDismiss = {}, initialMood = ReflectionMood.OKAY)
            }
        }
        composeRule.onNodeWithText("Tough").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("Yesterday's note")

        day = 101L
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save").performClick()

        assertEquals(listOf(ReflectionMood.OKAY to ""), saved)
    }

    private val moods = listOf("Tough", "Okay", "Strong")
    private val picked = "Your last answer. Change it if today was different."
    private val saved = mutableListOf<Pair<ReflectionMood, String>>()
    private var dismissed = 0

    private fun showReflection(last: ReflectionMood? = null) = composeRule.setContent {
        SpartanTheme { ReflectionSheet(100L, onSave = { mood, note -> saved += mood to note }, onDismiss = { dismissed++ }, initialMood = last) }
    }

    @Test
    fun theFirstTime_nothingIsPicked_andSaveWaitsForAnAnswer() {
        showReflection()
        composeRule.onNode(isHeading() and hasText("How did today feel?")).assertExists()
        moods.forEach { composeRule.onNodeWithText(it).assertIsNotSelected() }
        composeRule.onNodeWithText(picked).assertDoesNotExist()
        composeRule.onNodeWithText("Save").assertIsNotEnabled()

        composeRule.onNodeWithText("Strong").performClick()
        composeRule.onNodeWithText("Strong").assertIsSelected()
        composeRule.onNodeWithText("Save").assertIsEnabled().performClick()
        assertEquals(listOf(ReflectionMood.STRONG to ""), saved)
    }

    @Test
    fun theLastAnswerComesPicked_andSaysWhy_untilAnotherIsPicked() {
        showReflection(last = ReflectionMood.OKAY)
        composeRule.onNodeWithText("Okay").assertIsSelected()
        composeRule.onNodeWithText(picked).assertExists()

        composeRule.onNodeWithText("Tough").performClick()
        composeRule.onNodeWithText("Okay").assertIsNotSelected()
        composeRule.onNodeWithText(picked).assertDoesNotExist()
    }

    @Test
    fun aNoteIsSaved_upTo140Characters() {
        showReflection(last = ReflectionMood.STRONG)
        composeRule.onNode(hasSetTextAction()).performTextInput("x".repeat(150))
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf(ReflectionMood.STRONG to "x".repeat(140)), saved)
    }

    @Test
    fun notTonight_savesNothing() {
        showReflection(last = ReflectionMood.STRONG)
        composeRule.onNodeWithText("Not tonight").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, dismissed)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun theThreeMoodsAreEqualChoices_sideBySide() {
        showReflection()
        composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).assertCountEquals(3)
        moods.forEach { composeRule.onNodeWithText(it).assertHeightIsAtLeast(48.dp) }
        val bounds = moods.map { composeRule.onNodeWithText(it).getUnclippedBoundsInRoot() }
        assertEquals(1, bounds.map { it.top }.distinct().size)
        assertTrue(bounds.all { (it.right - it.left - (bounds[0].right - bounds[0].left)).value in -1f..1f })
    }

    @Test
    fun largeTextStacksTheMoods() {
        RuntimeEnvironment.setFontScale(2f)
        showReflection()
        val bounds = moods.map { composeRule.onNodeWithText(it).getUnclippedBoundsInRoot() }
        assertEquals(1, bounds.map { it.left }.distinct().size)
        assertTrue(bounds.zipWithNext().all { (above, below) -> above.bottom <= below.top })
    }

    /** A long name wraps out of the field's outline and over the line above it. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h1500dp")
    fun largeTextOnASmallPhone_keepsTheNotesNameClearOfTheLineAbove() {
        RuntimeEnvironment.setFontScale(2f)
        showReflection(last = ReflectionMood.OKAY)
        composeRule.onNode(hasSetTextAction()).performScrollTo().performClick().performTextInput("a long walk")
        val above = composeRule.onNodeWithText(picked).getUnclippedBoundsInRoot().bottom
        val name = composeRule.onNodeWithText("optional", substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot().top
        assertTrue("the name starts at $name, the line above ends at $above", name >= above)
    }

    @Test
    fun rotationKeepsTheAnswerAndTheNote() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            SpartanTheme { ReflectionSheet(100L, onSave = { mood, note -> saved += mood to note }, onDismiss = {}) }
        }
        composeRule.onNodeWithText("Tough").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("long day")

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf(ReflectionMood.TOUGH to "long day"), saved)
    }
}
