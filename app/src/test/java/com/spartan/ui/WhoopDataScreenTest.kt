package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.whoop.WhoopSource
import com.spartan.data.whoop.csv.WhoopCsvImporter
import com.spartan.ui.screens.ConnectionsScreen
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.WhoopDisconnect
import com.spartan.ui.screens.WhoopImportInfo
import com.spartan.ui.screens.WhoopImportUiState
import com.spartan.ui.theme.SpartanTheme
import java.time.LocalDate
import java.time.ZoneId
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

/** WHOOP data: whose readings are in use, how to get one's own in, and what each way out really does. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement; the legacy canvas never wraps
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h2000dp")
class WhoopDataScreenTest {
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

    private val lastDay = LocalDate.of(2026, 12, 24)
    private val importedAt = lastDay.atTime(7, 2).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val files = WhoopImportInfo(35, lastDay.minusDays(34).toEpochDay(), lastDay.toEpochDay(), importedAt)

    private val nothing = MainUiState()
    private val sample = MainUiState(whoopConnected = true)
    private val imported = MainUiState(whoopConnected = true, whoopIsMock = false, whoopSource = WhoopSource.IMPORT, whoopImportInfo = files)
    private val signedOut = MainUiState(whoopSignInAvailable = true, whoopIsMock = false)
    private val signedIn = signedOut.copy(whoopSignedIn = true, whoopConnected = true, whoopSource = WhoopSource.LIVE)

    private var state by mutableStateOf(nothing)
    private val calls = mutableListOf<Any>()

    private fun show(first: MainUiState) {
        state = first
        compose.setContent {
            SpartanTheme {
                ConnectionsScreen(
                    state, { calls += "connect" }, { calls += it }, { calls += "import" }, { calls += "dismiss" },
                    { calls += "calendar on" }, { calls += "calendar off" }, { calls += "privacy" }, { calls += "back" },
                )
            }
        }
    }

    private fun words(): List<String> =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { node -> node.config[SemanticsProperties.Text].flatMap { it.text.split(Regex("\\s+")) } }

    @Test
    fun firstLine_saysWhoseReadingsAreInUse_andIsReadOutWhenItChanges() {
        show(nothing)
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        fun expect(line: String, next: MainUiState) {
            state = next
            compose.onNodeWithText(line).assert(polite)
        }

        compose.onNodeWithText("WHOOP data").assert(isHeading())
        expect("No readings yet.", nothing)
        expect("You're looking at sample data.", sample)
        expect("Thu, Dec 24, 7:02 AM", imported)
        expect("No readings yet.", signedOut)
        expect("Signed in to WHOOP. New readings arrive by themselves.", signedIn)
        expect("Automatic sync stopped. Sign in again to resume it.", signedOut.copy(whoopNeedsReauth = true))
        // Files that are not the answer still say how far they reach, never as if it were the live data.
        expect("Showing your imported data while a new WHOOP cycle is unavailable.", signedIn.copy(whoopSource = WhoopSource.IMPORT, whoopImportInfo = files))
        compose.onNodeWithText("Your WHOOP files, through Thu, Dec 24.").assertExists()
        expect("Signed in to WHOOP. New readings arrive by themselves.", signedIn.copy(whoopImportInfo = files))
        compose.onNodeWithText("Your WHOOP files, through Thu, Dec 24.").assertExists()
        compose.onNodeWithText("Last import", substring = true).assertDoesNotExist()
    }

    @Test
    fun nothingOpened_isNinetyWordsOrFewer() {
        show(nothing)
        listOf(nothing, sample, imported, signedIn).forEach {
            state = it
            compose.waitForIdle()
            assertTrue("${words().size} words: ${words().joinToString(" ")}", words().size <= 90)
        }
    }

    @Test
    fun ownFilesComeFirst_andSampleDataIsAskedForAtTheEnd() {
        show(nothing)

        val import = compose.onNodeWithText("Import my WHOOP export").assertHeightIsAtLeast(48.dp)
        val sample = compose.onNodeWithText("Use sample data").assertHeightIsAtLeast(48.dp)
        assertTrue(import.getUnclippedBoundsInRoot().bottom < sample.getUnclippedBoundsInRoot().top)
        import.performClick()
        sample.performClick()
        assertEquals(listOf<Any>("import", "connect"), calls)
        compose.onNodeWithText("Sign in", substring = true).assertDoesNotExist()
    }

    @Test
    fun filesAlreadyIn_asksForNewerOnes() {
        show(imported)

        compose.onNodeWithText("Import my WHOOP export").assertDoesNotExist()
        compose.onNodeWithText("Import a newer export").performClick()
        assertEquals(listOf<Any>("import"), calls)
    }

    @Test
    fun theLastImport_isFirst_andSaysWhenItCameInAndHowFarItReaches() {
        val now = LocalDate.now()
        fun reaching(day: LocalDate) = imported.copy(whoopImportInfo = files.copy(lastDayEpoch = day.toEpochDay()))
        fun words(day: LocalDate) = day.format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d", java.util.Locale.getDefault()))
        show(reaching(now))

        val button = compose.onNodeWithText("Import a newer export").getUnclippedBoundsInRoot().top
        assertTrue(compose.onNodeWithText("Last import").getUnclippedBoundsInRoot().bottom < button)
        compose.onNodeWithText("Up to date, with readings through ${words(now)}.").assertExists()
        // An export made today can end yesterday, which is why today still has no score.
        state = reaching(now.minusDays(1))
        compose.onNodeWithText("No readings after ${words(now.minusDays(1))}.").assertExists()
        compose.onNodeWithText("Up to date", substring = true).assertDoesNotExist()
    }

    @Test
    fun theOutcomeOfAnImport_standsAboveEverythingToPress() {
        val summary = WhoopCsvImporter.Summary(35, lastDay.minusDays(34).toEpochDay(), lastDay.toEpochDay(), 0, 0, emptyList(), emptyList())
        show(imported)
        listOf(
            "Import complete" to WhoopImportUiState(summary = summary),
            "Import didn't work" to WhoopImportUiState(failed = true),
        ).forEach { (title, import) ->
            state = imported.copy(whoopImport = import)
            val top = compose.onNodeWithText(title).getUnclippedBoundsInRoot().top
            assertTrue(title, top < compose.onNodeWithText("Last import").getUnclippedBoundsInRoot().top)
            assertTrue(title, top < compose.onNodeWithText("Import a newer export").getUnclippedBoundsInRoot().top)
        }
    }

    /** The first screen turns the sample day on without a connection, and the page must not say there is nothing. */
    @Test
    fun theFirstScreensSampleDay_isInUseToo() {
        show(MainUiState(whoopSource = WhoopSource.SAMPLE))
        compose.onNodeWithText("No readings yet.").assertDoesNotExist()
        compose.onNodeWithText("Stop using sample data").assertExists()
    }

    @Test
    fun sampleData_stopsAtOnce_becauseNothingIsLost() {
        show(sample)

        compose.onNodeWithText("Use sample data").assertDoesNotExist()
        compose.onNodeWithText("Stop using sample data").performClick()
        assertEquals(listOf<Any>(WhoopDisconnect.STOP_SAMPLE), calls)
    }

    @Test
    fun signingOut_asksFirst_andSaysWhatStays() {
        show(signedIn)

        compose.onNodeWithText("Sign out of WHOOP").performClick()
        compose.onNodeWithText("Stop automatic sync? Your saved metric history stays on this device.").assertExists()
        assertEquals(emptyList<Any>(), calls)
        compose.onNodeWithText("Sign out").performClick()
        assertEquals(listOf<Any>(WhoopDisconnect.SIGN_OUT), calls)
    }

    /** What the dialog says and what its button does must be the same thing, whatever happens meanwhile. */
    @Test
    fun aDialogAboutSomethingThatHasChanged_closes() {
        show(imported)
        compose.onNodeWithText("Remove my imported files").performClick()
        compose.onNodeWithText("Remove 35 days", substring = true).assertExists()

        state = nothing
        compose.onNodeWithText("Remove 35 days", substring = true).assertDoesNotExist()
        assertEquals(emptyList<Any>(), calls)
    }

    @Test
    fun whatSpartanReads_isInTheOpen_aboveTheButtonThatAsksForIt() {
        show(signedOut)

        val signIn = compose.onNodeWithText("Sign in for automatic sync").getUnclippedBoundsInRoot().top
        listOf(
            "Reads your recovery, sleep, strain, HRV, resting heart rate, and respiratory rate to personalize your daily plan. " +
                "Read-only. No data is written back to WHOOP.",
            "read:recovery and read:sleep, recovery and sleep", "read:cycles, daily strain",
            "read:profile, basic profile. Offline access lets Spartan refresh your data between visits.",
        ).forEach { assertTrue(it, compose.onNodeWithText(it).getUnclippedBoundsInRoot().bottom < signIn) }
        // The way out it names is the button that will be there.
        compose.onNodeWithText("Sign out of WHOOP to stop automatic sync.", substring = true).assertExists()
        compose.onNodeWithText("Import my WHOOP export").assertExists()
        compose.onNodeWithText("sample data", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    @Test
    fun rowsStayClosedUntilPressed_andHoldTheExportFacts() {
        show(nothing)
        fun opens(row: String, vararg lines: String) {
            lines.forEach { compose.onNodeWithText(it, substring = true).assertDoesNotExist() }
            compose.onNodeWithText(row).assertHeightIsAtLeast(48.dp).performClick()
            lines.forEach { compose.onNodeWithText(it, substring = true).assertExists() }
        }

        opens(
            "What Spartan reads and why",
            "recovery, heart rate, HRV, respiratory rate, sleep, strain, energy burned, workouts and journal entries", "stay on this device",
            "never sold or used for ads", "Live WHOOP sign-in is not available in this version.",
        )
        opens("What an export leaves out", "heart rate timeline", "Strength Trainer workouts", "Steps")
        opens("How often you can export", "Once every 24 hours", "usually within 24 hours")
    }

    @Test
    fun threeStepsAreRead_eachWithItsNumber() {
        show(nothing)

        compose.onNodeWithText("How to get your files").assert(isHeading())
        listOf("In the WHOOP app, open More, then Data Export.", "Open the email link within 7 days and unzip it.", "Choose the CSV files here.")
            .forEachIndexed { i, step ->
                val said = compose.onNodeWithText(step).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
                assertEquals(listOf("${i + 1}", step), said)
            }
    }

    @Test
    fun whileWhoopOrAnImportIsBusy_noSourceCanBeChanged() {
        show(signedOut.copy(whoopConnecting = true, whoopConnected = true, whoopImportInfo = files))
        listOf("Waiting for WHOOP…", "Import a newer export", "Remove my imported files").forEach { compose.onNodeWithText(it).assertIsNotEnabled() }

        state = nothing.copy(whoopImport = WhoopImportUiState(inProgress = true))
        listOf("Import my WHOOP export", "Use sample data").forEach { compose.onNodeWithText(it).assertIsNotEnabled() }

        state = sample.copy(whoopImport = WhoopImportUiState(inProgress = true))
        compose.onNodeWithText("Stop using sample data").assertIsNotEnabled()
    }

    @Test
    fun importIsReadOut_whileItRuns_whenItIsDone_andWhenItFails() {
        val summary = WhoopCsvImporter.Summary(35, lastDay.minusDays(34).toEpochDay(), lastDay.toEpochDay(), 12, 9, listOf("workouts.csv"), listOf("notes.csv"))
        show(nothing)
        fun announced(import: WhoopImportUiState): String {
            state = nothing.copy(whoopImport = import)
            compose.waitForIdle()
            return compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)).fetchSemanticsNodes()
                .joinToString(" ") { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text } }
        }

        assertTrue("Importing your WHOOP data…" in announced(WhoopImportUiState(inProgress = true)))
        val done = announced(WhoopImportUiState(summary = summary))
        assertTrue(done, "Import complete" in done && "35 days" in done && "12 workouts" in done && "9 journal days" in done)
        assertTrue(done, "Nov\u00A020 to Dec\u00A024" in done && "notes.csv" in done)
        val failed = announced(WhoopImportUiState(failed = true, failedButRecognized = listOf("journal_entries.csv")))
        assertTrue(failed, "Import didn't work" in failed && "journal_entries.csv" in failed)
        compose.onNodeWithText("Dismiss").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf<Any>("dismiss"), calls)
    }

    @Test
    fun sampleCalendar_isOneSwitch_andNeverCallsItselfGoogle() {
        show(nothing)

        compose.onNodeWithText("Google", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Connect", substring = true).assertDoesNotExist()
        compose.onNodeWithText("It does not read your calendar.", substring = true).assertExists()
        compose.onNodeWithText("Sample calendar").assertIsOff().performClick()
        state = nothing.copy(calendarConnected = true)
        compose.onNodeWithText("Sample calendar").assertIsOn().performClick()
        assertEquals(listOf<Any>("calendar on", "calendar off"), calls)
    }

    @Test
    fun realCalendar_saysWhatItReadsBeforeItAsks() {
        show(nothing.copy(calendarIsStub = false))

        compose.onNodeWithText("Google Calendar").assert(isHeading())
        val connect = compose.onNodeWithText("Connect Calendar")
        listOf("never event titles or details", "calendar.freebusy", "calendar.events").forEach {
            val line = compose.onNodeWithText(it, substring = true).getUnclippedBoundsInRoot()
            assertTrue(it, line.bottom < connect.getUnclippedBoundsInRoot().top)
        }
        compose.onNodeWithText("Sample calendar").assertDoesNotExist()
        connect.performClick()
        state = state.copy(calendarConnected = true)
        compose.onNodeWithText("Disconnect").performClick()
        assertEquals(listOf<Any>("calendar on", "calendar off"), calls)
    }

    @Test
    fun rowToPrivacy_saysWhatIsThere() {
        show(nothing)

        val row = compose.onNodeWithText("Export or delete your data").performClick()
        assertEquals("Open Privacy", row.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        assertEquals(listOf<Any>("privacy"), calls)
    }
}
