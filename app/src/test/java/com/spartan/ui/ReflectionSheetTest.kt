package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.spartan.domain.model.ReflectionMood
import com.spartan.ui.screens.ReflectionSheet
import com.spartan.ui.theme.SpartanTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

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
}
