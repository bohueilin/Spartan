package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.spartan.domain.engine.MetricEngine
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.screens.AddMetricScreen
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
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Adding or correcting one result: what is saved is what was typed, and nothing is saved by mistake. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class AddMetricScreenTest {
    private val compose = createComposeRule()

    /** Release unit tests have no activity entry of their own for Compose. */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Context>()
            Shadows.shadowOf(app.packageManager).addOrUpdateActivity(ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = app.packageName
            })
        }
    }).around(compose)

    private val saved = mutableListOf<Triple<MetricType, String, String>>()
    private var closed = 0

    /** The view model's own rule, where text it cannot read counts as no value at all. */
    private val save = { type: MetricType, value: String, note: String ->
        MetricEngine().validate(type, value.toDoubleOrNull()).also { if (it) saved += Triple(type, value, note) }
    }

    private fun show(reading: MetricReading? = null) = compose.setContent { SpartanTheme { AddMetricScreen(reading, save, onDone = { closed++ }) } }

    private fun heading() = compose.onNode(isHeading()).fetchSemanticsNode().config[SemanticsProperties.Text].single().text
    private fun value() = compose.onNode(hasText("Value") and hasSetTextAction())
    private fun note() = compose.onNode(hasText("Note") and hasSetTextAction())
    private fun typed(field: SemanticsNodeInteraction) = field.fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text
    private fun pressSave() = compose.onNodeWithText("Save").performClick()
    private fun pick(metric: MetricType) {
        compose.onNode(hasText("Measurement")).performClick()
        compose.onNodeWithText(metric.label).performScrollTo().performClick()
    }

    @Test fun aNewResult_isSavedAsTyped_andThePageCloses() {
        show()
        assertEquals("Add a result", heading())
        compose.onNodeWithText("Saved with today's date.").assertExists()
        compose.onNode(hasText("Measurement")).assertTextContains("Fasting glucose")
        value().performTextInput("96")
        compose.onNodeWithText("mg/dL", useUnmergedTree = true).assertExists()
        note().performTextInput("Annual check")
        pressSave()
        assertEquals(listOf(Triple(MetricType.FASTING_GLUCOSE, "96", "Annual check")), saved)
        assertEquals(1, closed)
    }

    @Test fun theMenu_offersEveryMetricButBloodPressure_andTheUnitFollows() {
        show()
        compose.onNode(hasText("Measurement")).performClick()
        val said = compose.everythingSaid()
        val bloodPressure = setOf(MetricType.SYSTOLIC_BP, MetricType.DIASTOLIC_BP)
        assertEquals(emptyList<MetricType>(), MetricType.entries.filter { it !in bloodPressure && it.label !in said })
        assertEquals(emptyList<MetricType>(), bloodPressure.filter { it.label in said })
        // Labs, then the body, as on the page the form opens from. What a wearable measures comes last.
        val order = listOf("Fasting glucose", "CAC", "Weight", "Waist-to-height ratio", "Strength sessions", "Resting heart rate", "Recovery")
        assertEquals(order, order.sortedBy { said.lastIndexOf(it) })
        compose.onNodeWithText("Weight").performScrollTo().performClick()
        compose.onNodeWithText("Vitamin D 25-OH").assertDoesNotExist()
        value().performTextInput("77.6")
        compose.onNodeWithText("kg", useUnmergedTree = true).assertExists()
        pressSave()
        assertEquals(listOf(Triple(MetricType.WEIGHT, "77.6", "")), saved)
    }

    @Test fun anEdit_startsFromTheEntryAsItIs_andSaysWhichOne() {
        val day = LocalDate.now().minusYears(1)
        show(MetricReading(MetricType.TG_HDL_RATIO, 3.26, day, "Second test", id = 4))
        assertEquals("Edit result", heading())
        compose.onNodeWithText("Your result from ${day.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))}.").assertExists()
        compose.onNodeWithText("Saved with today's date.").assertDoesNotExist()
        pressSave()
        assertEquals(listOf(Triple(MetricType.TG_HDL_RATIO, "3.26", "Second test")), saved)
        assertEquals(1, closed)
    }

    @Test fun aWholeNumber_isEditedWithoutADecimalPoint() {
        show(MetricReading(MetricType.FASTING_GLUCOSE, 108.0, LocalDate.now(), id = 4))
        assertEquals("108", typed(value()))
    }

    @Test fun aRefusedValue_staysWithItsReason_untilItChanges() {
        show()
        value().performTextInput("5.4")
        note().performTextInput("Annual check")
        pressSave()
        assertEquals(0, closed)
        assertEquals("5.4", typed(value()))
        // The field is where the reason is, so that is where someone types next and what is read out.
        value().assertIsFocused().assertTextContains("Check the number and its unit")
        value().performTextReplacement("97")
        compose.onNodeWithText("Check the number", substring = true).assertDoesNotExist()
        pressSave()
        assertEquals(listOf(Triple(MetricType.FASTING_GLUCOSE, "97", "Annual check")), saved)
    }

    @Test fun aReason_goesWhenTheMetricChanges_andNamesNoUnitWhereThereIsNone() {
        show()
        pressSave()
        value().assertTextContains("Check the number and its unit")
        pick(MetricType.BMI)
        compose.onNodeWithText("Check the number", substring = true).assertDoesNotExist()
        pressSave()
        value().assertTextContains("Check the number")
        assertEquals(emptyList<Any>(), saved)
    }

    @Test fun anEmptyValue_isNotBackYet_forTheThreeThatCanWait_andThePageSaysSo() {
        val hint = "Leave it blank if it is not back yet"
        show()
        compose.onNodeWithText(hint).assertDoesNotExist()
        listOf(MetricType.APOB, MetricType.LPA, MetricType.CAC).forEach { metric ->
            pick(metric)
            value().assertTextContains(hint)
            pressSave()
        }
        assertEquals(listOf(MetricType.APOB, MetricType.LPA, MetricType.CAC).map { Triple(it, "", "") }, saved)
    }

    /** Someone who typed a number must never find "Not back yet" in its place. */
    @Test fun textThatIsNotANumber_isRefused_neverSavedAsNotBackYet() {
        show()
        pick(MetricType.CAC)
        listOf("1,200", "about 90", "NaN", "Infinity", "12 34").forEach { text ->
            value().performTextReplacement(text)
            pressSave()
            value().assertTextContains("Check the number and its unit")
        }
        assertEquals(emptyList<Any>(), saved)
        assertEquals(0, closed)
        // Spaces around a number are no reason to refuse it.
        value().performTextReplacement(" 120 ")
        pressSave()
        assertEquals(listOf(Triple(MetricType.CAC, "120", "")), saved)
    }

    /** Many keyboards offer only the phone's own decimal mark, and the app's numbers are written with it. */
    @Test fun aDecimalComma_isReadWhereThePhoneUsesOne() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            show(MetricReading(MetricType.WEIGHT, 77.9, LocalDate.now(), id = 4))
            assertEquals("77,9", typed(value()))
            value().performTextReplacement("77,6")
            pressSave()
            value().performTextReplacement("77.5")
            pressSave()
            assertEquals(listOf("77.6", "77.5"), saved.map { it.second })
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun whatWasTyped_andWhyItWasRefused_surviveRotation() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { SpartanTheme { AddMetricScreen(onSave = save, onDone = {}) } }
        pick(MetricType.WEIGHT)
        value().performTextInput("7")
        note().performTextInput("Before breakfast")
        pressSave()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNode(hasText("Measurement")).assertTextContains("Weight")
        assertEquals("7", typed(value()))
        assertEquals("Before breakfast", typed(note()))
        value().assertTextContains("Check the number and its unit")
    }

    /** Opens the form with a keyboard [height] px tall over the bottom of the window. */
    private fun showWithKeyboard(height: Int) {
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            SpartanTheme { AddMetricScreen(onSave = save, onDone = {}) }
        }
        compose.runOnIdle {
            ViewCompat.dispatchApplyWindowInsets(
                view, WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height)).build(),
            )
        }
        compose.waitForIdle()
    }

    @Test fun theKeyboard_neverHidesSave() {
        showWithKeyboard(height = 700)
        val bottom = compose.onNodeWithText("Save").getUnclippedBoundsInRoot().bottom
        assertTrue("Save ends at $bottom, the keyboard starts at 541.dp", bottom <= 541.dp)
        value().performTextInput("96")
        pressSave()
        assertEquals(1, saved.size)
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun onASmallPhone_theReasonIsInView_aboveTheKeyboard() {
        showWithKeyboard(height = 520)
        value().performTextInput("5.4")
        pressSave()
        compose.waitForIdle()
        val reason = compose.onNodeWithText("Check the number and its unit", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val save = compose.onNodeWithText("Save").getUnclippedBoundsInRoot()
        assertTrue("the reason ends at ${reason.bottom}, Save starts at ${save.top}", reason.bottom <= save.top)
        compose.assertEveryTextIsWhole()
    }

    @Test
    @Config(qualifiers = "w320dp-h2600dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun atTheLargestTextOnANarrowPhone_everyWordIsWhole() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                SpartanTheme { AddMetricScreen(onSave = save, onDone = {}) }
            }
        }
        listOf(MetricType.APOB, MetricType.WAIST_CIRCUMFERENCE, MetricType.STRENGTH_SESSIONS).forEach { metric ->
            pick(metric)
            value().performTextReplacement("99999")
            pressSave()
            compose.assertEveryTextIsWhole()
        }
        assertEquals(emptyList<Any>(), saved)
    }
}
