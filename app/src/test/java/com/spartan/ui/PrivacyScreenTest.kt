package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.export.LocalExportFormatter
import com.spartan.data.local.MetricEntryEntity
import com.spartan.data.local.UserProfileEntity
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.engine.SafetyEngine
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReadinessBand
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.PrivacyScreen
import com.spartan.ui.theme.SpartanTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowDialog

/** Privacy: what is true of one's data, how to take it, what the file holds, and that nothing goes by accident. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement; the legacy canvas never wraps
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h2600dp")
class PrivacyScreenTest {

    private val compose = createComposeRule()

    /** As in CalmThemeTest: release-variant unit tests have no ui-test-manifest activity entry. */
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

    private val shared = mutableListOf<String>()
    private var deletions = 0

    private fun show(state: MainUiState = MainUiState(), policyUrl: String = "") = compose.setContent {
        SpartanTheme { PrivacyScreen(state, onShare = { shared += it }, onDelete = { deletions++ }, onBack = {}, policyUrl = policyUrl) }
    }

    private fun showFile(export: String) {
        show(MainUiState(exportText = export))
        compose.onNodeWithText("What's in the file").performClick()
    }

    private fun rows(count: Int) = (1..count).joinToString("") { "row $it\n" }

    @Test
    fun threeFactsComeFirst_thenExport_thenDelete() {
        show()

        val lines = listOf(
            "Stays on this device", "No Spartan account, ads or tracking", "You choose when to share", "Export my data",
            "The app you choose will receive your health data.", "What's in the file", "Delete my data",
        ).map { compose.onNodeWithText(it).getUnclippedBoundsInRoot() }
        lines.zipWithNext { above, below -> assertTrue(above.bottom <= below.top) }
        assertTrue(lines.last().bottom < 800.dp) // both ways out on the first screen of a normal phone
    }

    @Test
    fun export_handsOverTheWholeFile() {
        show(MainUiState(exportText = rows(500)))

        compose.onNodeWithText("Export my data").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(rows(500)), shared)
    }

    @Test
    fun aFileThatFits_isShownWhole_withoutAMoreNote() {
        showFile(rows(12))

        compose.onNodeWithText("row 12", substring = true).assertExists()
        compose.onNodeWithText("more line", substring = true).assertDoesNotExist()
    }

    /** The export ends in a newline, which must not count as a line of its own. */
    @Test
    fun oneLineTooMany_isCounted() {
        showFile(rows(13))

        compose.onNodeWithText("row 13", substring = true).assertDoesNotExist()
        compose.onNodeWithText("…and 1 more line, included when you share.").assertExists()
    }

    @Test
    fun file_isExplainedInPlainWords_beforeItsOwnLines() {
        val day = LocalDate.of(2026, 12, 24)
        fun reading(type: MetricType, daysAgo: Long, note: String = "") =
            MetricEntryEntity(type = type, value = 102.0, unit = type.unit, note = note, recordedAtEpochDay = day.minusDays(daysAgo).toEpochDay())
        showFile(
            LocalExportFormatter.format(
                profile = UserProfileEntity(), targets = emptyList(), workouts = emptyList(), reminders = emptyList(),
                metrics = listOf(
                    reading(MetricType.RECOVERY_SCORE, 34), reading(MetricType.HRV_RMSSD, 0),
                    // Kept off every other screen, but the file holds it, so this page says so.
                    reading(MetricType.SYSTOLIC_BP, 3), reading(MetricType.DIASTOLIC_BP, 3),
                    reading(MetricType.WEIGHT, 0, "Seed demo data"),
                ),
            ),
        )

        val summary = listOf(
            "2 recovery, heart rate, sleep and strain readings, Nov\u00A020 to Dec\u00A024", "2 blood pressure values, Dec\u00A021",
            "1 body measurement (sample), Dec\u00A024", "Your profile",
        ).map { compose.onNodeWithText(it).getUnclippedBoundsInRoot() }
        assertTrue(summary.all { it.bottom < compose.onNodeWithText("[Profile]", substring = true).getUnclippedBoundsInRoot().top })
    }

    @Test
    fun anEmptyFile_saysSo() {
        showFile("")

        compose.onNodeWithText("No records yet.").assertExists()
    }

    /** Integrations are off in every release build, not only in sample mode. */
    @Test
    fun whatComesInAndGoesOut_namesTheDataSourcesWithoutASampleModeCaveat() {
        show()
        val sources = "Plans use the WHOOP files you import, or clearly labeled sample data. " +
            "A live connection, where offered, needs your consent."
        compose.onNodeWithText(sources).assertDoesNotExist()

        compose.onNodeWithText("What comes in and goes out").performClick()
        compose.onNodeWithText(sources).assertExists()
        compose.onNodeWithText("Spartan has no servers and sends no usage data or crash reports.", substring = true).assertExists()
        compose.onNodeWithText("Google Play handles any rating or review you choose to submit.", substring = true).assertExists()
        compose.onNodeWithText("disabled in sample mode", substring = true).assertDoesNotExist()
        assertTrue(SafetyEngine().validateCopy(sources))
    }

    @Test
    fun noDeveloperWords_whateverIsOpen() {
        show()
        listOf("What's in the file", "What comes in and goes out").forEach { compose.onNodeWithText(it).performClick() }

        listOf("SDK", "backend", "build", "baseline", "configured", "local").forEach {
            compose.onNodeWithText(it, substring = true, ignoreCase = true).assertDoesNotExist()
        }
    }

    @Test
    fun deleting_asksFirst_andOnlyDeleteDeletes() {
        show()
        fun ask() {
            compose.onNodeWithText("Delete my data").assertHeightIsAtLeast(48.dp).performClick()
            compose.onNodeWithText("Delete my data?").assertExists()
            compose.onNodeWithText("This action cannot be undone.", substring = true).assertExists()
        }

        ask()
        compose.onNodeWithText("Cancel").performClick()
        ask()
        compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Delete my data?").assertDoesNotExist()
        assertEquals(0, deletions)

        ask()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete my data?").assertDoesNotExist()
        assertEquals(1, deletions)
    }

    @Test
    fun sampleReadings_areSaidToStayApart_onlyWhileTheyShow() {
        val sample = MainUiState(verdict = MorningVerdict.Ready(20_000L, 71, RecoveryZone.GREEN, ReadinessBand.BALANCED, null, null), whoopIsMock = true)
        var state by mutableStateOf(sample)
        compose.setContent { SpartanTheme { PrivacyScreen(state, {}, {}, {}) } }
        val apart = "Sample readings are never mixed with your own."

        compose.onNodeWithText(apart).assertExists()
        state = sample.copy(whoopIsMock = false)
        compose.onNodeWithText(apart).assertDoesNotExist()
    }

    @Test
    fun aPolicyThatWillNotOpen_saysSoInItsRow() {
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                override fun openUri(uri: String) = throw IllegalArgumentException("no browser")
            }) { SpartanTheme { PrivacyScreen(MainUiState(), {}, {}, {}, policyUrl = "https://policy.example.test/privacy") } }
        }
        val failure = "The privacy policy could not be opened. Please try again when a browser is available."
        compose.onNodeWithText(failure).assertDoesNotExist()

        compose.onNodeWithText("Read the privacy policy").performClick()
        compose.onNodeWithText(failure).assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    /** At 200% text on a small phone what goes and what stays is laid out whole: the dialog scrolls, never cuts it off. */
    @Test
    @Config(qualifiers = "w320dp-h640dp", fontScale = 2f)
    fun deleteDialog_isNotCutOffAtDoubleTextSize() {
        show()
        compose.onNodeWithText("Delete my data").performScrollTo().performClick()

        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText("This action cannot be undone.", substring = true) and hasScrollAction()).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertFalse(layouts.single().didOverflowHeight)
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Delete").assertIsDisplayed()
    }
}
