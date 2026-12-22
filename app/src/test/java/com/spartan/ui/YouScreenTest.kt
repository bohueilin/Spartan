package com.spartan.ui

import android.app.Application
import android.graphics.Bitmap
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.BuildConfig
import com.spartan.R
import com.spartan.data.profile.ProfilePhotoUiState
import com.spartan.data.profile.ProfileCrop
import com.spartan.ui.screens.ProfilePhotoCropDialog
import com.spartan.ui.screens.profileInitials
import com.spartan.data.local.UserProfileEntity
import com.spartan.domain.engine.PressureWindow
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import java.time.LocalDate
import com.spartan.domain.engine.SexAtBirth
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.PressureWindowsScreen
import com.spartan.ui.screens.YOU_PRIVACY_CARD_TAG
import com.spartan.ui.screens.YouScreen
import com.spartan.ui.theme.Spacing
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

/**
 * The You list: a profile header, then five groups in order (Your plan, Data and devices, Display,
 * Privacy, About) with their rows; private photo controls and no clinical ranges or values;
 * switches that show the real setting; one About row instead of the inline
 * disclaimer and version; no badge or claim. The window is tall enough that the whole list composes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h4000dp")
class YouScreenTest {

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

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun show(
        state: MainUiState = MainUiState(),
        fontScale: Float? = null,
        onOpenAbout: () -> Unit = {},
        onOpenData: () -> Unit = {},
        onOpenPrivacy: () -> Unit = {},
        onOpenDiagnostics: (() -> Unit)? = {},
        onRemovePhoto: () -> Unit = {},
    ) {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale ?: density.fontScale)) {
                SpartanTheme {
                    YouScreen(
                        state = state,
                        onSaveDemographics = { _, _ -> },
                        onSaveGoal = { _, _, _ -> },
                        onOpenProgress = {},
                        onOpenTraining = {},
                        onOpenWindows = {},
                        onOpenRanges = {},
                        onOpenConnections = onOpenData,
                        onOpenReminders = {},
                        onOpenPrivacy = onOpenPrivacy,
                        onOpenDiagnostics = onOpenDiagnostics,
                        onOpenAbout = onOpenAbout,
                        onRemoveProfilePhoto = onRemovePhoto,
                    )
                }
            }
        }
    }

    private fun SemanticsNode.text(): String =
        config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()

    /** Every Text on screen, top to bottom, one entry per Text composable. */
    private fun allTexts(): List<String> =
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.text() }

    private fun assertAbsent(text: String) {
        val found = composeRule.onAllNodesWithText(text, substring = true, ignoreCase = true, useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("\"$text\" should not be on screen", found.isEmpty())
    }

    private val editsProfile = SemanticsMatcher("edits the profile") {
        it.config.getOrNull(SemanticsActions.OnClick)?.label == "Edit your profile"
    }

    /**
     * How much taller the Privacy card is than its own vertical padding plus the rows whose
     * subtitles are given, in dp: 0 with nothing else inside, 1 with one divider between rows.
     */
    private fun privacyCardExtraDp(vararg rowSubtitles: String): Float {
        val card = composeRule.onNodeWithTag(YOU_PRIVACY_CARD_TAG).fetchSemanticsNode()
        val rows = rowSubtitles.sumOf { subtitle ->
            composeRule.onNode(hasClickAction() and hasText(subtitle)).fetchSemanticsNode().boundsInRoot.height.toDouble()
        }
        return ((card.boundsInRoot.height - rows) / card.layoutInfo.density.density).toFloat() - 2 * Spacing.xs.value
    }

    @Test
    fun headings_areTheTitleThenTheFiveGroupsInOrder() {
        show()

        val headings = composeRule.onAllNodes(isHeading(), useUnmergedTree = true).fetchSemanticsNodes().map { it.text() }
        assertEquals(listOf("You", "Plan", "Data", "Display", "Privacy", "About"), headings)
    }

    @Test
    fun rows_sitInTheirGroupsInOrder() {
        show()
        composeRule.onNodeWithText("Plan").performClick()
        composeRule.onNodeWithText("Display").performClick()

        val expected = listOf(
            "You", "Your profile",
            "Plan", "Goal", "Weekly plan", "Plan settings", "Reminders", "High-pressure windows",
            "Data", "Display", "Calmer theme", "Wallpaper colours",
            "Privacy", "Diagnostics", "About",
        )
        assertEquals(expected, allTexts().filter { it in expected })
    }

    @Test
    fun collapsedGroups_keepPrivacyAndDataOneTapAway_andExplainSampleProvenance() {
        val opened = mutableListOf<String>()
        val sample = SignalEngine.signals(listOf(MetricReading(MetricType.RECOVERY_SCORE, 57.0, LocalDate.now())))
        show(
            MainUiState(whoopIsMock = true, signals = sample),
            onOpenData = { opened += "data" }, onOpenPrivacy = { opened += "privacy" },
        )
        composeRule.onNodeWithText("Your photo stays on this device.").assertExists()
        composeRule.onNodeWithText(context.getString(R.string.checkin_sample_data)).assertExists()
        assertAbsent("57%")
        assertAbsent("Plan settings")
        assertAbsent("Calmer theme")
        composeRule.onNodeWithText("Data").performClick()
        composeRule.onNodeWithText("Privacy").performClick()
        assertEquals(listOf("data", "privacy"), opened)

        composeRule.onNodeWithText("Plan").performClick()
        composeRule.onNodeWithText("Plan settings").assertExists()
        composeRule.onNodeWithText("Plan").performClick()
        assertAbsent("Plan settings")
    }

    @Test
    fun profileGoalPrompt_opensTheExistingGoalWizard() {
        show()
        composeRule.onNodeWithText("Choose a goal for your plan")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.onNodeWithText(context.getString(R.string.wizard_pick_title)).assertExists()
    }

    @Test
    fun goalRow_unset_saysNotSetAndPicksOneGoal() {
        show()
        composeRule.onNodeWithText("Plan").performClick()

        composeRule.onNodeWithText("Not set · pick one focused goal").assertExists()
    }

    @Test
    fun windowsRow_noneSet_saysTheNudgeComesOnDaysYouOpenSpartan() {
        show()
        composeRule.onNodeWithText("Plan").performClick()

        composeRule.onNodeWithText(
            "None set · on days you open Spartan, a breathing-reset nudge 5 minutes before a tense moment",
        ).assertExists()
    }

    @Test
    fun windowsRow_countsTheWindowsSet_oneAndMany() {
        val window = PressureWindow(id = "a", daysOfWeekMask = 0b10, startMinuteOfDay = 11 * 60, endMinuteOfDay = 12 * 60)
        show(MainUiState(pressureWindows = listOf(window, window.copy(id = "b"))))
        composeRule.onNodeWithText("Plan").performClick()

        composeRule.onNodeWithText(
            "2 set · on days you open Spartan, a breathing-reset nudge 5 minutes before each",
        ).assertExists()
    }

    @Test
    fun windowsRow_oneWindow_readsInTheSingular() {
        val window = PressureWindow(id = "a", daysOfWeekMask = 0b10, startMinuteOfDay = 11 * 60, endMinuteOfDay = 12 * 60)
        show(MainUiState(pressureWindows = listOf(window)))
        composeRule.onNodeWithText("Plan").performClick()

        composeRule.onNodeWithText(
            "1 set · on days you open Spartan, a breathing-reset nudge 5 minutes before it",
        ).assertExists()
    }

    @Test
    fun windowsLeadTime_isPluralSafe() {
        assertEquals("1 minute", context.resources.getQuantityString(R.plurals.you_windows_lead, 1, 1))
        assertEquals("5 minutes", context.resources.getQuantityString(R.plurals.you_windows_lead, 5, 5))
    }

    /** The page behind the row: the real lead time, the open-the-app condition, no raw placeholder. */
    @Test
    fun windowsPage_introStatesTheRealMinutesAndWhenTheNudgeComes() {
        composeRule.setContent {
            SpartanTheme { PressureWindowsScreen(MainUiState(), onAddWindow = { _, _, _, _ -> }, onRemoveWindow = {}, onBack = {}) }
        }

        composeRule.onNodeWithText(
            "On days you open Spartan, a notification 5 minutes before each window starts suggests a short breathing reset.",
            substring = true,
        ).assertExists()
        composeRule.onNodeWithText("Spartan sets them up when you open it, so one whose time has already passed is skipped.", substring = true)
            .assertExists()
        assertAbsent("%")
    }

    @Test
    fun noClinicalRangesOrHealthValues_onYou() {
        show(MainUiState(userAgeYears = 34, userSexAtBirth = SexAtBirth.MALE, recoveryScore = 64))

        assertAbsent("Healthy ranges")
        assertAbsent("General ranges")
        assertAbsent("64%")
        assertAbsent("age and sex")
    }

    @Test
    fun emptyPhoto_showsOnlyAddPhoto_andInitials() {
        show(MainUiState(profile = UserProfileEntity(displayName = "Bo-Huei Lin")))

        composeRule.onNodeWithText("Add photo").assertExists()
        assertAbsent("Change photo")
        assertAbsent("Remove")
        composeRule.onNodeWithText("BL", useUnmergedTree = true).assertExists()
    }

    @Test
    fun savedPhoto_showsChangeAndRemove_butNeverAdd() {
        var removed = false
        show(MainUiState(profilePhoto = ProfilePhotoUiState(hasSavedPhoto = true)), onRemovePhoto = { removed = true })
        composeRule.onNodeWithText("Change photo").assertExists()
        assertAbsent("Add photo")
        composeRule.onNodeWithText("Remove").performClick()
        assertTrue(removed)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun photoAndProfileActions_shareOneRowWhenTheyFit() {
        show()

        val add = composeRule.onNodeWithText("Add photo").fetchSemanticsNode().boundsInRoot
        val edit = composeRule.onNode(editsProfile).fetchSemanticsNode().boundsInRoot
        assertEquals(add.top, edit.top, 0.5f)
        assertTrue(add.right < edit.left)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h1400dp")
    fun savedPhotoAtDoubleText_hasSeparateFullSizeTargetsAndUnclippedLabels() {
        show(MainUiState(profilePhoto = ProfilePhotoUiState(hasSavedPhoto = true)), fontScale = 2f)

        val actions = listOf("Change photo", "Remove", "Edit profile").map { label ->
            val button = composeRule.onNode(hasText(label) and hasClickAction())
            button.assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            val text = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            text.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            val layout = layouts.single()
            // A wrap-content button can measure its paragraph at the whole row's width.
            // Check the actual glyphs against the visible bounds of each label.
            assertFalse(label, layout.didOverflowHeight || layout.multiParagraph.didExceedMaxLines)
            for (line in 0 until layout.lineCount) {
                assertTrue(label, layout.getLineLeft(line) >= 0 && layout.getLineRight(line) <= text.boundsInRoot.width)
                assertFalse(label, layout.isLineEllipsized(line))
            }
            button.fetchSemanticsNode().boundsInRoot
        }
        assertTrue(actions.zipWithNext().all { (a, b) -> a.bottom <= b.top || a.right < b.left })
        assertTrue(actions.first().bottom <= actions.last().top)
    }

    @Test
    fun photoError_showsInitialsAndHelpfulMessage() {
        show(MainUiState(profile = UserProfileEntity(displayName = "Bo-Huei Lin"),
            profilePhoto = ProfilePhotoUiState(hasError = true)))
        composeRule.onNodeWithText("BL", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Couldn’t use this photo. Try another image.").assertExists()
    }

    @Test
    fun initials_haveNameAndEmptyFallbacks() {
        assertEquals("BL", profileInitials(" Bo-Huei Lin "))
        assertEquals("M", profileInitials("Mark"))
        assertEquals("SP", profileInitials(null))
    }

    @Test
    fun cropDialog_hasAccessibleControls_andCancelDoesNotSave() {
        var saved = false
        var cancelled = false
        composeRule.setContent {
            SpartanTheme {
                ProfilePhotoCropDialog(Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888), false,
                    onSave = { saved = true }, onCancel = { cancelled = true })
            }
        }
        composeRule.onNodeWithText("Zoom").assertExists()
        composeRule.onNodeWithText("Move left or right").assertExists()
        composeRule.onNodeWithText("Move up or down").assertExists()
        for (label in listOf("Zoom", "Move left or right", "Move up or down")) {
            composeRule.onNodeWithContentDescription(label).performScrollTo()
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
        composeRule.onNodeWithText("Cancel").performScrollTo().performClick()
        assertTrue(cancelled)
        assertFalse(saved)
    }

    @Test
    fun cropAdjustments_surviveSavedStateRestoration() {
        var crop: ProfileCrop? = null
        val restoration = StateRestorationTester(composeRule)
        val bitmap = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
        restoration.setContent {
            SpartanTheme { ProfilePhotoCropDialog(bitmap, false, onSave = { crop = it }, onCancel = {}) }
        }
        composeRule.onNodeWithContentDescription("Zoom").performSemanticsAction(SemanticsActions.SetProgress) { it(2f) }
        composeRule.onNodeWithContentDescription("Move left or right").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        composeRule.onNodeWithContentDescription("Move up or down").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("Save photo").performClick()
        assertEquals(ProfileCrop(2f, 1f, 0f), crop)
    }

    @Test
    fun cropDialog_landscapeAtFullSize_cannotMoveUpOrDown_untilZoomedIn() {
        composeRule.setContent {
            SpartanTheme { ProfilePhotoCropDialog(Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888), false, onSave = {}, onCancel = {}) }
        }
        // At 1× the square already spans the photo's full height, so there is nothing to move up or down.
        composeRule.onNodeWithContentDescription("Move up or down").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Move left or right").assertIsEnabled()
        composeRule.onNodeWithText("Zoom in to move up or down").assertExists()

        composeRule.onNodeWithContentDescription("Zoom").performSemanticsAction(SemanticsActions.SetProgress) { it(2f) }
        composeRule.onNodeWithContentDescription("Move up or down").assertIsEnabled()
        composeRule.onNodeWithText("Zoom in to move up or down").assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real pixels
    fun cropPreview_dimsWhatTheRoundAvatarCutsOff() {
        val white = Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
        composeRule.setContent { SpartanTheme { ProfilePhotoCropDialog(white, false, onSave = {}, onCancel = {}) } }
        composeRule.waitForIdle()
        val preview = composeRule.onNodeWithContentDescription("Circular crop preview").fetchSemanticsNode().boundsInWindow
        val window = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        val image = Bitmap.createBitmap(window.width, window.height, Bitmap.Config.ARGB_8888)
            .also { window.draw(android.graphics.Canvas(it)) }
        val corner = image.getPixel(preview.left.toInt() + 4, preview.top.toInt() + 4)
        val centre = image.getPixel(preview.center.x.toInt(), preview.center.y.toInt())
        assertTrue("corner outside the circle is dimmed", android.graphics.Color.red(corner) < 200)
        assertTrue("centre inside the circle is untouched", android.graphics.Color.red(centre) > 240)
    }

    @Test
    fun cropDialog_saveUsesCenteredSquareByDefault() {
        var crop: ProfileCrop? = null
        composeRule.setContent {
            SpartanTheme {
                ProfilePhotoCropDialog(Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888), false,
                    onSave = { crop = it }, onCancel = {})
            }
        }
        composeRule.onNodeWithText("Save photo").performClick()
        assertEquals(ProfileCrop(), crop)
    }

    @Test
    fun switches_showTheRealSetting_onAndOff() {
        show(MainUiState(calmerTheme = true, wallpaperColours = false))
        composeRule.onNodeWithText("Display").performClick()

        composeRule.onNodeWithText("Calmer theme").assertIsOn()
        composeRule.onNodeWithText("Wallpaper colours").assertIsOff()
        composeRule.onNodeWithText("Colours from your wallpaper").assertExists()
    }

    @Test
    fun switches_showTheRealSetting_offAndOn() {
        show(MainUiState(calmerTheme = false, wallpaperColours = true))
        composeRule.onNodeWithText("Display").performClick()

        composeRule.onNodeWithText("Calmer theme").assertIsOff()
        composeRule.onNodeWithText("Wallpaper colours").assertIsOn()
        // With wallpaper colours on, the calmer theme promises only its motion half.
        composeRule.onNodeWithText("No celebration motion · colours come from your wallpaper").assertExists()
    }

    @Test
    fun debugBuild_privacyAndDiagnostics_areSplitByOneDivider() {
        show()

        composeRule.onNodeWithText("Diagnostics").assertExists()
        // The measure sees a divider: this is the positive control for the release case below.
        assertEquals(1f, privacyCardExtraDp("Export or delete your data on this device", "Debug builds only: operational log"), 0.5f)
    }

    @Test
    fun releaseBuild_hasNoDiagnosticsRow_andNoStrayDivider() {
        show(onOpenDiagnostics = null)

        assertAbsent("Diagnostics")
        assertAbsent("operational log")
        // The card holds its padding and the Privacy row, and nothing under it.
        assertEquals(0f, privacyCardExtraDp("Export or delete your data on this device"), 0.5f)
    }

    @Test
    fun aboutIsOneRow_inPlainWords_withNoVersionDisclaimerOrLicenceInTheList() {
        var opened = false
        show(onOpenAbout = { opened = true })

        composeRule.onNodeWithText("Version, disclaimer and licences").assertExists()
        assertAbsent(BuildConfig.VERSION_NAME)
        assertAbsent("general-wellness planner")
        assertAbsent(context.getString(R.string.today_in_context))
        assertAbsent(context.getString(R.string.about_privacy_line))
        assertAbsent("SIL Open Font License")

        composeRule.onNodeWithText("About").performClick()
        assertTrue(opened)
    }

    @Test
    fun noBadgeOrClaim() {
        show(MainUiState(profile = UserProfileEntity(displayName = "Mark")))

        assertAbsent("Premium")
        assertAbsent("Award")
    }

    @Test
    fun profileHeader_showsNameAndGoalPrompt_andEditsWithA48dpTarget() {
        show(MainUiState(profile = UserProfileEntity(displayName = "Mark"), userAgeYears = 41))

        composeRule.onNodeWithText("Mark").assertExists()
        composeRule.onNodeWithText("Choose a goal for your plan").assertExists()
        assertAbsent("Age 41")
        composeRule.onNode(editsProfile).assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun profileHeader_doesNotPromptForClinicalRanges() {
        show(MainUiState(profile = UserProfileEntity(displayName = "Mark"), userSexAtBirth = SexAtBirth.FEMALE))

        assertAbsent("Female")
        assertAbsent("tighter ranges")
        assertAbsent("Add age and sex")
    }

    @Test
    fun everyTarget_isAtLeast48dp() {
        show()
        composeRule.onNodeWithText("Plan").performClick()
        composeRule.onNodeWithText("Display").performClick()

        val targets = composeRule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertTrue(targets.size >= 13)
        targets.forEach { node ->
            val heightDp = node.boundsInRoot.height / node.layoutInfo.density.density
            assertTrue("\"${node.config.getOrNull(SemanticsProperties.Text)}\" is ${heightDp}dp tall", heightDp >= 48f)
        }
    }

    /**
     * At 200% (Android 14's non-linear scale, as on a device) every Text wraps inside the screen:
     * no line or height is cut off, nothing runs past the right edge, and long subtitles take more
     * than one line instead of ellipsizing. Native graphics, so glyphs are really measured.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun at200PercentFont_textWrapsAndNothingIsClipped() {
        show(MainUiState(profile = UserProfileEntity(displayName = "Mark"), userAgeYears = 41), fontScale = 2f)
        composeRule.onNodeWithText("Plan").performClick()
        composeRule.onNodeWithText("Display").performClick()

        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val texts = composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertTrue(texts.size >= 30)
        val lines = texts.associate { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            assertFalse("\"${node.text()}\" is cut off at 200%", layout.didOverflowHeight || layout.multiParagraph.didExceedMaxLines)
            assertTrue("\"${node.text()}\" runs off screen at 200%", node.boundsInRoot.right <= rootWidth)
            node.text() to layout.lineCount
        }
        assertTrue(lines.getValue("Quieter colours and no celebration motion") > 1)
    }
}
