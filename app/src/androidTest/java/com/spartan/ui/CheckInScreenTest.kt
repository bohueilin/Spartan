package com.spartan.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.unit.dp
import com.spartan.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose smoke + accessibility assertions against the REAL app in its default mock mode — the
 * deterministic sample WHOOP data acts as the test fixture, so no Hilt test doubles are needed.
 * Covers: onboarding → Today renders a plan; the morning verdict as colour + word +
 * number; a11y contract (labeled checkboxes, 48dp touch targets) on the hero screen.
 */
@RunWith(AndroidJUnit4::class)
class CheckInScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    /**
     * A cold start shows the system splash before `setContent` attaches, so the very first test
     * after an install can query the tree before any hierarchy exists. Wait it out.
     */
    private fun awaitEntryScreen() {
        composeRule.waitUntil(20_000) {
            runCatching {
                composeRule.onAllNodes(hasText("Explore a sample day") or hasText("Sample data")).fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
    }

    private val activityCheckbox = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)

    /**
     * The pages are lazy lists: on a short screen (CI's default emulator is one) rows below the fold are
     * not composed until scrolled to. Scroll the list to what a test asserts instead of assuming it is
     * on screen. False until the list and the node exist, so it can be polled while the first sync settles.
     */
    private fun scrollListTo(matcher: SemanticsMatcher): Boolean = runCatching {
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(matcher)
    }.isSuccess

    /**
     * The next step's checkbox, scrolled into view: the plan's first.
     * 20s: the first sync after a cold install is slow on a software-rendered CI emulator.
     */
    private fun firstActivityCheckbox(): SemanticsNodeInteraction {
        composeRule.waitUntil(20_000) { scrollListTo(activityCheckbox) }
        return composeRule.onAllNodes(activityCheckbox).onFirst()
    }

    private fun completeOnboardingIfShown() {
        awaitEntryScreen()
        // Fresh installs land on onboarding; subsequent runs land on the check-in.
        val onboarding = composeRule.onAllNodesWithText("Explore a sample day").fetchSemanticsNodes()
        if (onboarding.isNotEmpty()) {
            composeRule.onNodeWithText("What should we call you?").assertDoesNotExist()
            composeRule.onNodeWithText("Import my WHOOP export").performScrollTo().assertHeightIsAtLeast(48.dp)
            composeRule.onNodeWithText("Explore a sample day").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        }
    }

    @Test
    fun onboardingLeadsToDailyPlan_withSampleDataLabeled() {
        completeOnboardingIfShown()
        // Honesty requirement: mock mode must be visibly labeled. The chip trails Today's title, the
        // list's first item, so check it before scrolling to the plan (which can dispose the title).
        composeRule.waitUntil(20_000) {
            composeRule.onAllNodesWithText("Sample data").fetchSemanticsNodes().isNotEmpty()
        }
        // The plan is non-empty: at least one activity checkbox exists.
        firstActivityCheckbox().assertExists()
    }

    @Test
    fun skippingAnActivity_confirmsWithAnUndoableSnackbar() {
        completeOnboardingIfShown()
        val title = firstActivityCheckbox().fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].first()
        // Skip from the step's sheet: Today's own Skip button is there only until bedtime.
        val card = hasClickAction() and !activityCheckbox and
            (hasText(title) or hasContentDescription(title, substring = true))
        composeRule.onAllNodes(card).onFirst().performScrollTo().performClick()
        composeRule.onAllNodesWithText("Skip today").onLast().performClick()

        // Every reversible action must confirm itself and offer a way back.
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty()
        }
        val skipped = hasText("Skipped for today", substring = true) or
            hasContentDescription("Skipped for today", substring = true)
        composeRule.waitUntil(5_000) { scrollListTo(skipped) }
        composeRule.onNodeWithText("Undo").performClick()

        // After undo the activity is planned again, so nothing reads as skipped and its check is back.
        composeRule.waitUntil(5_000) { !scrollListTo(skipped) }
        composeRule.waitUntil(5_000) { scrollListTo(activityCheckbox and hasContentDescription(title)) }
    }

    @Test
    fun verdictCard_statesColourWordAndNumber_inSampleMode() {
        completeOnboardingIfShown()
        // The sample day's completed cycle scores 42: a Ready verdict, Yellow. Status is never colour
        // alone, so the card must say the word and the number. The verdict leads the list, so
        // it is on screen without scrolling (scrolling to the plan first could dispose it).
        // TalkBack hears it as one stop, with the provenance the chip shows sighted users.
        val verdict = hasContentDescription("Recovery Yellow, 42 percent", substring = true) and
            hasContentDescription("Sample data", substring = true)
        composeRule.waitUntil(20_000) {
            composeRule.onAllNodes(verdict).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(verdict).assertExists()
    }

    @Test
    fun insightReadingOpensAPageWhoseChartHasOneSummary() {
        completeOnboardingIfShown()
        composeRule.waitUntil(20_000) {
            composeRule.onAllNodesWithText("Insights").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Insights").performClick()
        val reading = hasContentDescription("Recovery 42%", substring = true) and hasClickAction()
        composeRule.waitUntil(20_000) { scrollListTo(reading) }
        composeRule.onNode(reading).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        val summary = hasContentDescription("Recovery, last ", substring = true) and
            hasContentDescription("Readings from", substring = true) and
            hasContentDescription("your usual", substring = true)
        composeRule.waitUntil(20_000) { scrollListTo(summary) }
        composeRule.onNode(summary).assertExists()
    }

    @Test
    fun activityCheckbox_meetsTouchTargetMinimum() {
        completeOnboardingIfShown()
        // First activity checkbox: 48dp minimum touch target (a11y contract from the design system).
        firstActivityCheckbox()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }
}
