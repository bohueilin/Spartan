package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.spartan.BuildConfig
import com.spartan.ui.screens.AboutScreen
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

/**
 * You → About: the one place the version, the full wellness disclaimer and the font licence appear.
 * It never says less than Today's in-context line (not medical advice; stop and seek care), it says
 * where the data lives, nothing else is claimed, and Back leaves.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h2000dp")
class AboutScreenTest {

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

    private val disclaimer = "Spartan is a general-wellness planner. It is not a medical device and does not diagnose, treat, cure, or prevent " +
        "any medical condition. Consult a healthcare professional for medical advice, diagnosis, or treatment. Do not use Spartan to make " +
        "medical decisions or override professional guidance. Stop any activity that causes pain."

    @Test
    fun theVersionComesFirst_thenWhatSpartanIs_andTheFullDisclaimerWordForWord() {
        composeRule.setContent { SpartanTheme { AboutScreen(onBack = {}) } }

        val texts = composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
            .fetchSemanticsNodes().flatMap { node -> node.config[SemanticsProperties.Text].map { it.text } }
        assertEquals(
            listOf(
                "About",
                "Version ${BuildConfig.VERSION_NAME}",
                "Spartan turns your WHOOP data into a daily plan for movement and rest.",
                disclaimer,
                // At least as much as Today says in context (spec §5).
                "Wellness and fitness guidance, not medical advice. Stop and seek care for pain, illness, or unusual symptoms.",
                "Your data stays on this device. See Privacy for export and deletion.",
                "Licenses",
            ),
            texts,
        )
    }

    @Test
    fun licences_waitInAClosedRow() {
        composeRule.setContent { SpartanTheme { AboutScreen(onBack = {}) } }
        val licence = "Set in Inter and Archivo, used under the SIL Open Font License."

        composeRule.onNodeWithText(licence).assertDoesNotExist()
        composeRule.onNodeWithText("Licenses").performClick()
        composeRule.onNodeWithText(licence).assertExists()
    }

    @Test
    fun back_leaves() {
        var back = false
        composeRule.setContent { SpartanTheme { AboutScreen(onBack = { back = true }) } }

        composeRule.onNodeWithContentDescription("Back").performClick()
        assertTrue(back)
    }
}
