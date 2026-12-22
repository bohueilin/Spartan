package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import com.spartan.BuildConfig
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.robolectric.Shadows
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.spartan.ui.screens.ProfileSheet
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertHeightIsAtLeast
import com.spartan.ui.screens.OnboardingScreen
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.screens.HealthyRangesScreen
import com.spartan.ui.components.ScreenTitle
import com.spartan.ui.screens.SampleDataChip
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.ConnectionsScreen
import com.spartan.ui.screens.WhoopDisconnect
import com.spartan.ui.screens.WhoopImportInfo
import com.spartan.domain.engine.SafetyEngine
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import com.spartan.ui.screens.WhoopImportUiState
import com.spartan.data.whoop.csv.WhoopCsvImporter
import com.spartan.ui.screens.PrivacyScreen
import com.spartan.ui.theme.SpartanTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h2000dp")
class WellnessPresentationTest {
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

    private fun connections(state: MainUiState, onDisconnect: () -> Unit = {}) {
        compose.setContent {
            SpartanTheme {
                ConnectionsScreen(state, {}, { onDisconnect() }, {}, {}, {}, {}, {}, {})
            }
        }
    }

    @Test
    fun welcomeKeepsFileSelectionSeparateFromSampleConsentEvenAtDoubleTextSize() {
        var imports = 0
        var choice: Boolean? = null
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                SpartanTheme {
                    OnboardingScreen(MainUiState(), { imports++ }, {}) { choice = it }
                }
            }
        }
        compose.onNodeWithText("What should we call you?").assertDoesNotExist()
        compose.onNodeWithText("Import my WHOOP export").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, imports)
        assertEquals(null, choice)
        compose.onNodeWithText("Explore a sample day").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(true, choice)
        compose.onNodeWithText("Continue without data").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(false, choice)
    }

    @Test
    fun profileAcceptsOptionalDetailsLaterAndRejectsInvalidNumbers() {
        var saved = ""
        compose.setContent {
            SpartanTheme {
                ProfileSheet(MainUiState(), { name, height, age, _ -> saved = "$name/$height/$age" }, {})
            }
        }
        compose.onNodeWithText("What should we call you?").performTextReplacement("  Alex  ")
        compose.onNodeWithText("Height in cm (optional)").performTextReplacement("NaN")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Height in cm (optional)").performTextReplacement("171,5")
        compose.onNodeWithText("Age").performTextReplacement("999")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Age").performTextReplacement("31")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        assertEquals("Alex/171.5/31", saved)
    }

    @Test
    fun welcomePreventsSourceChangesWhileSavingAnImport() {
        compose.setContent {
            SpartanTheme {
                OnboardingScreen(MainUiState(whoopImport = WhoopImportUiState(inProgress = true)), {}, {}, {})
            }
        }
        compose.onNodeWithText("Import my WHOOP export").assertIsNotEnabled()
        compose.onNodeWithText("Explore a sample day").assertIsNotEnabled()
        compose.onNodeWithText("Continue without data").assertIsNotEnabled()
    }

    @Test
    fun importedCsv_isLabelledAsAnImportAndNeedsConfirmationToRemove() {
        var disconnects = 0
        connections(MainUiState(whoopConnected = true, whoopIsMock = false,
            whoopImportInfo = WhoopImportInfo(1, 20000, 20000))) { disconnects++ }
        compose.onNodeWithText("IMPORTED").assertExists()
        compose.onNodeWithText("CONNECTED").assertDoesNotExist()
        compose.onNodeWithText("Disconnect").performClick()
        compose.onNodeWithText("1 day of imported", substring = true).assertExists()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, disconnects)
    }

    /** The confirmation matches MainViewModel.disconnectWhoop(REMOVE_IMPORT); see SourceRemovalTest. */
    @Test
    fun removingAnImport_saysWhatIsRemovedAndWhatStays() {
        val actions = mutableListOf<WhoopDisconnect>()
        val state = MainUiState(whoopConnected = true, whoopIsMock = false, whoopImportInfo = WhoopImportInfo(2, 20000, 20001))
        compose.setContent {
            SpartanTheme { ConnectionsScreen(state, {}, { actions += it }, {}, {}, {}, {}, {}, {}) }
        }
        compose.onNodeWithText("Disconnect").performClick()
        val warning = "Remove 2 days of imported cycles and any imported workouts from Spartan? " +
            "Your export files are not changed. " +
            "Sample data turns off, and today’s unfinished suggestions based on this data are cleared. " +
            "Saved readings stay unless a new import replaces them or you delete local data."
        compose.onNodeWithText("Remove imported WHOOP data?").assertExists()
        compose.onNodeWithText(warning).assertExists()
        compose.onNodeWithText("Disconnect WHOOP?").assertDoesNotExist()
        compose.onNodeWithText("from your plan?", substring = true).assertDoesNotExist()
        compose.onNodeWithText("from this device?", substring = true).assertDoesNotExist()
        assertTrue(SafetyEngine().validateCopy(warning))
        compose.onNodeWithText("Remove").performClick()
        assertEquals(listOf(WhoopDisconnect.REMOVE_IMPORT), actions)
    }

    /** At 200% text on a small phone the whole warning is laid out: the dialog scrolls, never cuts it off. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement; the legacy canvas never wraps
    @Config(qualifiers = "w320dp-h640dp", fontScale = 2f)
    fun removalWarning_isNeverCutOffAtDoubleTextSize() {
        connections(MainUiState(whoopConnected = true, whoopIsMock = false, whoopImportInfo = WhoopImportInfo(2, 20000, 20001)))
        compose.onNodeWithText("Disconnect").performScrollTo().performClick()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Saved readings stay", substring = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertFalse(layouts.single().didOverflowHeight)
    }

    @Test
    fun personalBuildOffersSignInEvenWithAnExport() {
        var signIns = 0
        val state = MainUiState(
            whoopSignInAvailable = true, whoopConnected = true, whoopIsMock = false,
            whoopImportInfo = WhoopImportInfo(2, 20000, 20001),
        )
        compose.setContent {
            SpartanTheme {
                ConnectionsScreen(state, { signIns++ }, {}, {}, {}, {}, {}, {}, {})
            }
        }
        compose.onNodeWithText("Sign in for automatic sync").performClick()
        assertEquals(1, signIns)
        compose.onNodeWithText("IMPORTED").assertExists()
        compose.onNodeWithText("Disconnect").assertExists()
    }

    @Test
    fun personalBuildOffersSignInBeforeFirstImport() {
        connections(MainUiState(whoopSignInAvailable = true, whoopIsMock = false))
        compose.onNodeWithText("Sign in for automatic sync").assertExists()
        compose.onNodeWithText("Use sample data").assertDoesNotExist()
        compose.onNodeWithText("CONNECTED").assertDoesNotExist()
    }

    @Test
    fun importOnlyBuildNeverOffersSignIn() {
        connections(MainUiState())
        compose.onNodeWithText("Sign in for automatic sync").assertDoesNotExist()
        compose.onNodeWithText("Live WHOOP sign-in is not available", substring = true).assertExists()
    }

    /** A release keeps the sample calendar copy and the import-only note whatever the local configuration. */
    @Test
    fun releaseConnections_offerOnlyTheSampleCalendarAndImportNote() {
        connections(MainUiState())
        if (!BuildConfig.DEBUG || BuildConfig.USE_MOCK_CALENDAR) {
            compose.onNodeWithText("does not read or write your Google Calendar", substring = true).assertExists()
            compose.onNodeWithText("Use sample calendar").assertExists()
            compose.onNodeWithText("calendar.freebusy", substring = true).assertDoesNotExist()
            compose.onNodeWithText("calendar.events", substring = true).assertDoesNotExist()
            compose.onNodeWithText("Live sign-in is not available in this version", substring = true).assertExists()
            compose.onNodeWithText("use an available sign-in option", substring = true).assertDoesNotExist()
        } else {
            compose.onNodeWithText("calendar.freebusy", substring = true).assertExists()
            compose.onNodeWithText("use an available sign-in option", substring = true).assertExists()
        }
    }

    @Test
    fun signedInWithExport_disconnectExplainsThatTheExportWillStay() {
        connections(MainUiState(
            whoopSignInAvailable = true, whoopSignedIn = true, whoopIsMock = false,
            whoopImportInfo = WhoopImportInfo(1, 20000, 20000),
        ))
        compose.onNodeWithText("CONNECTED").assertExists()
        compose.onNodeWithText("Sign in for automatic sync").assertDoesNotExist()
        compose.onNodeWithText("Disconnect").performClick()
        compose.onNodeWithText("Your imported data stays", substring = true).assertExists()
    }

    @Test
    fun workoutOnlyImport_doesNotPromiseARealRecoveryPlan() {
        val workouts = WhoopCsvImporter.Summary(0, 20000, 20000, 1, 0, listOf("workouts.csv"), emptyList())
        connections(MainUiState(whoopImport = WhoopImportUiState(summary = workouts)))
        compose.onNodeWithText("1 workout", substring = true).assertExists()
        compose.onNodeWithText("0 days", substring = true).assertDoesNotExist()
        compose.onNodeWithText("now run on your data", substring = true).assertDoesNotExist()
        compose.onNodeWithText("doesn’t change your plan", substring = true).assertExists()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun sampleLabel_doesNotSqueezeTheGreetingAndDates_atDoubleTextSize() {
        val greeting = "Good afternoon, Alex"
        val dates = "Dec 2 – Dec 8"
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                SpartanTheme {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        ScreenTitle(greeting, dates) { SampleDataChip() }
                    }
                }
            }
        }
        val label = compose.onNodeWithText("SAMPLE DATA").fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText(greeting).fetchSemanticsNode().boundsInRoot
        val subtitle = compose.onNodeWithText(dates).fetchSemanticsNode().boundsInRoot
        assertTrue("Label $label should sit below $title and $subtitle", label.top >= subtitle.bottom)
        assertTrue("The greeting should have the full content width", title.width > label.width)
    }

    @Test
    fun legacyRangesRoute_showsRecordedHistory_withoutPopulationThresholds() {
        val day = LocalDate.of(2026, 10, 26)
        val readings = (0..5).map {
            MetricReading(id = it.toLong(), type = MetricType.RESTING_HEART_RATE,
                value = 66.0 + it, recordedAt = day.minusDays(it.toLong()))
        }
        compose.setContent {
            SpartanTheme {
                HealthyRangesScreen(MainUiState(readings = readings), { _, _ -> }, {}, {})
            }
        }
        compose.onNodeWithText("Your recent history").assertExists()
        compose.onNodeWithText("You: 66 bpm").assertExists()
        compose.onNodeWithText("Typical", substring = true).assertDoesNotExist()
        compose.onNodeWithText("60–100", substring = true).assertDoesNotExist()
        compose.onNodeWithText("tighter ranges", substring = true).assertDoesNotExist()
    }

    @Test
    fun privacyScreen_doesNotOfferAnUnconfiguredPolicyLink() {
        compose.setContent {
            SpartanTheme { PrivacyScreen(MainUiState(), {}, {}, {}, policyUrl = "") }
        }
        compose.onNodeWithText("The public privacy policy link is not configured in this build.").assertExists()
        compose.onNodeWithText("Read privacy policy").assertDoesNotExist()
    }

    @Test
    fun configuredPolicy_opensOnlyWhenTapped_andUsesConfiguredDestination() {
        var opened: String? = null
        val destination = "https://policy.example.test/privacy"
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                override fun openUri(uri: String) { opened = uri }
            }) {
                SpartanTheme { PrivacyScreen(MainUiState(), {}, {}, {}, policyUrl = destination) }
            }
        }
        assertEquals(null, opened)
        compose.onNodeWithText("Read privacy policy").performClick()
        assertEquals(destination, opened)
    }
}
