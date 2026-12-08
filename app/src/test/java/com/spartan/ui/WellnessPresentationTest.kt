package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.robolectric.Shadows
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.screens.HealthyRangesScreen
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.PrivacyScreen
import com.spartan.ui.theme.SpartanTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
