package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.local.UserProfileEntity
import com.spartan.data.profile.ProfilePhotoUiState
import com.spartan.domain.engine.SexAtBirth
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.ProfileSheet
import com.spartan.ui.theme.SpartanTheme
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

/** The About you sheet: the one place for a photo, name, height, age and sex. All of it is optional. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h1200dp")
class AboutYouSheetTest {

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

    private val sam = MainUiState(
        profile = UserProfileEntity(displayName = "Sam Rivera", heightCm = 177.0), userAgeYears = 37, userSexAtBirth = SexAtBirth.FEMALE,
    )
    private val state = mutableStateOf(sam)
    private val events = mutableListOf<String>()
    private val restoration = StateRestorationTester(composeRule)

    private fun show(initial: MainUiState = sam) {
        state.value = initial
        restoration.setContent {
            SpartanTheme {
                ProfileSheet(
                    state.value,
                    onSave = { name, height, age, sex -> events += "$name/$height/$age/$sex" },
                    onDismiss = {},
                    onPickPhoto = { events += "pick" },
                    onRemovePhoto = { events += "remove" },
                )
            }
        }
    }

    private val savedPhoto = ProfilePhotoUiState(photo = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888), hasSavedPhoto = true)

    private fun field(label: String) = composeRule.onNodeWithText(label)

    private fun assertField(label: String, value: String) = field(label).assert(
        SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(value)),
    )

    // --- Photo ---

    @Test
    fun withoutAPhoto_itOffersToAddOne_andHasNothingToRemove() {
        show()

        composeRule.onNodeWithText("Change photo").assertDoesNotExist()
        composeRule.onNodeWithText("Remove photo").assertDoesNotExist()
        composeRule.onNodeWithText("Add photo").performClick()
        assertEquals(listOf("pick"), events)
    }

    @Test
    fun aSavedPhoto_canBeChangedOrRemoved() {
        show(sam.copy(profilePhoto = savedPhoto))

        composeRule.onNodeWithText("Add photo").assertDoesNotExist()
        composeRule.onNodeWithText("Change photo").performClick()
        composeRule.onNodeWithText("Remove photo").performClick()
        assertEquals(listOf("pick", "remove"), events)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement
    @Config(qualifiers = "w320dp-h2000dp", fontScale = 2f)
    fun inLargeText_thePhotoButtonsAreSeparateFullTargets_withWholeLabels() {
        show(sam.copy(profilePhoto = savedPhoto))

        val (change, remove) = listOf("Change photo", "Remove photo").map { label ->
            val text = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
            val layout = mutableListOf<TextLayoutResult>()
                .also { text.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(it) }.single()
            assertFalse(label, layout.didOverflowHeight || layout.multiParagraph.didExceedMaxLines)
            // The letters themselves: a button can measure its paragraph wider than the button is.
            (0 until layout.lineCount).forEach { line -> assertTrue(label, layout.getLineRight(line) <= text.boundsInRoot.width) }
            composeRule.onNodeWithText(label).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
        }
        assertTrue(change.bottom <= remove.top)
    }

    /** The line changes by itself while a photo is prepared, so it is read out when it does. */
    @Test
    fun thePhotoLine_saysWhereAPhotoStays_andWhatHappensToANewOne() {
        fun assertLine(text: String) = composeRule.onNodeWithText(text)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        show()
        assertLine("Your photo stays on this device.")

        state.value = sam.copy(profilePhoto = ProfilePhotoUiState(isWorking = true, hasSavedPhoto = true))
        assertLine("Preparing your photo…")
        composeRule.onNodeWithText("Change photo").assertIsNotEnabled()
        composeRule.onNodeWithText("Remove photo").assertIsNotEnabled()

        // A saved photo is kept when a new one fails, so it can still be changed or removed.
        state.value = sam.copy(profilePhoto = ProfilePhotoUiState(hasError = true, hasSavedPhoto = true))
        assertLine("Couldn’t use this photo. Try another image.")
        composeRule.onNodeWithText("Change photo").assertIsEnabled()
        composeRule.onNodeWithText("Remove photo").assertIsEnabled()
    }

    // --- Details ---

    /** The photo's line speaks for the photo alone, so the details say it for themselves. */
    @Test
    fun theDetailsAreOptional_andSayWhereTheyStay() {
        show()

        composeRule.onNodeWithText("The rest is optional, and stays on this device too.").assertExists()
    }

    @Test
    fun details_startFromWhatIsSaved_andAreSavedAsTheyStand() {
        show()

        assertField("What should we call you?", "Sam Rivera")
        assertField("Height in cm (optional)", "177")
        assertField("Age", "37")
        composeRule.onNodeWithText("Sex at birth").assertExists()
        composeRule.onNodeWithText("Female").assertIsSelected()
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf("Sam Rivera/177.0/37/FEMALE"), events)
    }

    @Test
    fun withNothingSaved_everyFieldIsEmpty_andSavingIsStillFine() {
        show(MainUiState(profile = UserProfileEntity(displayName = "You")))

        listOf("What should we call you?", "Height in cm (optional)", "Age").forEach { assertField(it, "") }
        composeRule.onNodeWithText("Prefer not to say").assertIsSelected()
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf("/null/null/UNSPECIFIED"), events)
    }

    @Test
    fun aWrongNumber_saysWhatToEnter_andHoldsSave() {
        show()

        listOf("0", "NaN").forEach {
            field("Height in cm (optional)").performTextReplacement(it)
            composeRule.onNodeWithText("Enter a positive height in centimeters or leave it blank.").assertExists()
            composeRule.onNodeWithText("Save").assertIsNotEnabled()
        }

        field("Height in cm (optional)").performTextReplacement("")
        listOf("12", "999").forEach {
            field("Age").performTextReplacement(it)
            composeRule.onNodeWithText("Enter an age from 13 to 100 or leave it blank.").assertExists()
            composeRule.onNodeWithText("Save").assertIsNotEnabled()
        }
    }

    @Test
    fun spacesAroundAName_andACommaInAHeight_areFine() {
        show()

        field("What should we call you?").performTextReplacement("  Alex  ")
        field("Height in cm (optional)").performTextReplacement("171,5")
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf("Alex/171.5/37/FEMALE"), events)
    }

    @Test
    fun whatWasTyped_survivesRotation() {
        show()
        field("What should we call you?").performTextReplacement("Alex")
        field("Age").performTextReplacement("31")
        composeRule.onNodeWithText("Male").performClick()

        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf("Alex/177.0/31/MALE"), events)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement
    @Config(qualifiers = "w320dp-h640dp", fontScale = 2f)
    fun save_isInReachWithoutScrolling_onASmallPhoneWithLargeText() {
        show()

        composeRule.onNode(hasText("Save")).assertIsDisplayed()
    }

    /** A label that takes two lines stands half above its field, where the field before it must not be. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measurement
    @Config(qualifiers = "w320dp-h2000dp", fontScale = 2f)
    fun largeLabels_stayClearOfWhatIsAboveThem() {
        show()
        fun labelTop(label: String) = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        fun bottom(text: String) = composeRule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.bottom

        assertTrue(labelTop("What should we call you?") >= bottom("The rest is optional, and stays on this device too."))
        assertTrue(labelTop("Height in cm (optional)") >= bottom("What should we call you?"))
        assertTrue(labelTop("Age") >= bottom("Height in cm (optional)"))
    }
}
