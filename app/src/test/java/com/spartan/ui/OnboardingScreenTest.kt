package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.OnboardingScreen
import com.spartan.ui.screens.WhoopImportUiState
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

/** The first screen: a morning, what Spartan does, and three ways to begin. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement; the legacy canvas never wraps
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class OnboardingScreenTest {
    private val compose = createComposeRule()

    // Release tests do not include debug-only ui-test-manifest; register the same host locally.
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            Shadows.shadowOf(context.packageManager).addOrUpdateActivity(ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = context.packageName
            })
        }
    }).around(compose)

    private val choices = listOf("Import my WHOOP export", "Explore a sample day", "Continue without data")

    /** On a phone with a clock and the three-button bar, which together take 72dp of the window. */
    private fun show(state: MainUiState = MainUiState(), onDismissImport: () -> Unit = {}) {
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            SpartanTheme { OnboardingScreen(state, {}, onDismissImport, {}) }
        }
        compose.runOnIdle {
            fun px(dp: Int) = (dp * view.resources.displayMetrics.density).toInt()
            val bars = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(24), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(48)))
            ViewCompat.dispatchApplyWindowInsets(view, bars.build())
        }
    }

    private fun assertChoicesFitAboveTheSystemBar() {
        val end = compose.onRoot().getUnclippedBoundsInRoot().height - 48.dp
        choices.forEach {
            val bottom = compose.onNodeWithText(it).getUnclippedBoundsInRoot().bottom
            assertTrue("$it ends at $bottom, below $end", bottom <= end)
        }
    }

    @Test
    fun morningSitsOverTheWords_andTheThreeChoicesNeedNoScroll() {
        show()

        val window = compose.onRoot().getUnclippedBoundsInRoot().height
        val heading = compose.onNodeWithText("A plan for the day ahead").assert(isHeading()).getUnclippedBoundsInRoot()
        assertTrue("The words start at ${heading.top}", heading.top > window * 0.4f && heading.top < window * 0.55f)
        assertChoicesFitAboveTheSystemBar()
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp")
    fun choicesNeedNoScroll_onAShorterPhone() {
        show()

        assertChoicesFitAboveTheSystemBar()
    }

    @Test
    @Config(qualifiers = "w800dp-h480dp")
    fun pictureSitsBesideTheWords_onAPhoneHeldSideways() {
        show()

        assertTrue(compose.onNodeWithText("A plan for the day ahead").getUnclippedBoundsInRoot().left >= 400.dp)
        assertChoicesFitAboveTheSystemBar()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun choicesNeedNoScroll_onATablet_andStayInOneReadableColumn() {
        show()

        assertChoicesFitAboveTheSystemBar()
        assertTrue(compose.onNodeWithText("Import my WHOOP export").getUnclippedBoundsInRoot().width <= 540.dp)
    }

    @Test
    fun wholeDisclaimerIsOnTheFirstScreen() {
        show()

        compose.onNodeWithText(
            "Spartan is a general-wellness planner. It is not a medical device and does not diagnose, treat, cure, or " +
                "prevent any medical condition. Consult a healthcare professional for medical advice, diagnosis, or " +
                "treatment. Do not use Spartan to make medical decisions or override professional guidance. Stop any " +
                "activity that causes pain.",
        ).assertExists()
    }

    @Test
    fun aBuildWithRealSignIn_offersNoSampleDay() {
        show(MainUiState(whoopSignInAvailable = true))

        compose.onNodeWithText("Import my WHOOP export").assertExists()
        compose.onNodeWithText("Explore a sample day").assertDoesNotExist()
        compose.onNodeWithText("Continue without data").assertExists()
    }

    @Test
    fun failedImport_staysWithItsReasonUntilDismissed_andIsReadOut() {
        var dismissed = 0
        show(MainUiState(whoopImport = WhoopImportUiState(failed = true))) { dismissed++ }

        compose.onNodeWithText("None of the selected files looked like a WHOOP export", substring = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithText("Import didn't work").assertExists()
        choices.forEach { compose.onNodeWithText(it).assertIsEnabled() }
        compose.onNodeWithText("Dismiss").performClick()
        assertEquals(1, dismissed)
    }
}
