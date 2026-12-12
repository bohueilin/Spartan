package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.ReminderSettingsScreen
import com.spartan.ui.theme.SpartanTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReminderSettingsScreenTest {
    private val compose = createComposeRule()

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

    @Test
    fun planRemindersCanBeControlledSeparatelyFromExerciseAndLogging() {
        val enabled = mutableStateOf(false)
        compose.setContent {
            SpartanTheme {
                ReminderSettingsScreen(
                    onBack = {},
                    state = MainUiState(notificationsAvailable = true, planRemindersEnabled = enabled.value),
                    onPlanRemindersChange = { enabled.value = it },
                    onSave = { error("Unexpected scheduled reminder") },
                )
            }
        }
        compose.onNodeWithContentDescription("Plan reminders").assertIsOff().performClick()
        compose.onNodeWithContentDescription("Plan reminders").assertIsOn().performClick()
        compose.onNodeWithContentDescription("Plan reminders").assertIsOff()
        compose.onNodeWithContentDescription("Exercise").performScrollTo().assertIsOff()
        compose.onNodeWithContentDescription("Health logging").performScrollTo().assertIsOff()
    }
}
