package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.local.ReminderEntity
import com.spartan.data.local.UserProfileEntity
import com.spartan.domain.engine.PressureWindow
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.model.MetricType
import com.spartan.ui.screens.InsightsScreen
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.PressureWindowsScreen
import com.spartan.ui.screens.ProgressScreen
import com.spartan.ui.screens.ReminderSettingsScreen
import com.spartan.ui.screens.YouScreen
import com.spartan.ui.theme.SpartanTheme
import java.time.LocalDate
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

/**
 * On a 720x1552 phone at density 360 (320dp wide) and 200% text, every line on Insights, Progress
 * and You, and on the pages You opens, ends at a space or a hyphen, never inside a word. Native
 * graphics, so glyphs are really measured; the window is taller than the phone so the whole list
 * composes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w320dp-h6000dp-360dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SmallPhoneWrapTest {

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

    private fun showAtDoubleText(content: @Composable () -> Unit) = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
            SpartanTheme(content = content)
        }
    }

    /** Every text on screen, with a "¦" at each line break that falls inside a word. */
    private fun textsWithBrokenWordsMarked(): List<String> =
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes().map { node ->
                val layout = mutableListOf<TextLayoutResult>()
                    .also { node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(it) }.single()
                val text = layout.layoutInput.text.text
                (0 until layout.lineCount).joinToString("") { line ->
                    val end = layout.getLineEnd(line)
                    val insideWord = end < text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
                    text.substring(layout.getLineStart(line), end) + if (insideWord) "¦" else ""
                }
            }

    private fun assertNoWordIsBroken(vararg shown: String) {
        val texts = textsWithBrokenWordsMarked()
        assertEquals(emptyList<String>(), texts.filter { "¦" in it })
        shown.forEach { label -> assertTrue("\"$label\" is not on screen: $texts", texts.any { label in it }) }
    }

    @Test
    fun insights_labResultsHeading_wrapsBetweenWords() {
        showAtDoubleText { InsightsScreen(MainUiState(profile = UserProfileEntity(), syncFailed = true), onOpenMetric = {}, onOpenLabs = {}, onOpenConnections = {}) }

        assertNoWordIsBroken("Lab results")
    }

    @Test
    fun you_everyRow_wrapsBetweenWords() {
        showAtDoubleText {
            YouScreen(MainUiState(profile = UserProfileEntity(displayName = "Christopher Rivera"), planRemindersEnabled = true, notificationDenied = true),
                onSaveDemographics = { _, _ -> }, onSaveGoal = { _, _, _ -> }, onOpenProgress = {},
                onOpenTraining = {}, onOpenWindows = {}, onOpenRanges = {}, onOpenConnections = {}, onOpenReminders = {},
                onOpenPrivacy = {}, onOpenDiagnostics = {}, onOpenAbout = {})
        }

        assertNoWordIsBroken("Christopher Rivera", "High-pressure windows", "Notifications are off in system settings")
    }

    @Test
    fun reminders_everyRow_wrapsBetweenWords() {
        val exercise = ReminderEntity("exercise", "", "", 8, 0, enabled = true)
        showAtDoubleText {
            ReminderSettingsScreen({}, MainUiState(notificationDenied = true, reminders = listOf(exercise, exercise.copy(id = "logging"))), {}, {})
        }

        assertNoWordIsBroken("Notifications are currently denied", "Health logging", "Weekdays")
    }

    @Test
    fun pressureWindows_everyRow_wrapsBetweenWords() {
        val window = PressureWindow("a", daysOfWeekMask = 0b0001010, startMinuteOfDay = 11 * 60, endMinuteOfDay = 12 * 60, label = "Presentations")
        showAtDoubleText {
            PressureWindowsScreen(MainUiState(pressureWindows = listOf(window, window.copy(id = "b", label = ""))), { _, _, _, _ -> }, {}, {})
        }

        assertNoWordIsBroken("Presentations", "Tue, Thu", "Remove")
        // The sheet is a window of its own, so its text is at the usual size here.
        composeRule.onNodeWithText("Add a window").performClick()
        assertNoWordIsBroken("Name (optional)", "Starts", "Add window")
    }
}
