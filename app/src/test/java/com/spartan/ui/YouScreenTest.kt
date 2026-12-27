package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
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
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.BuildConfig
import com.spartan.R
import com.spartan.data.local.ReminderEntity
import com.spartan.data.local.UserProfileEntity
import com.spartan.data.profile.ProfileCrop
import com.spartan.data.profile.ProfilePhotoUiState
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.AvoidOption
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.Goal
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.PlanEngine
import com.spartan.domain.engine.PressureWindow
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.SexAtBirth
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.PlannedWorkout
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.domain.model.TimeOfDay
import com.spartan.domain.model.WeeklyPlan
import com.spartan.domain.model.WorkoutType
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.ProfilePhotoCropDialog
import com.spartan.ui.screens.WhoopImportInfo
import com.spartan.ui.screens.YouScreen
import com.spartan.ui.screens.profileInitials
import com.spartan.ui.screens.dayOfWeek
import com.spartan.ui.theme.SpartanTheme
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

/**
 * You: who Spartan is for, then three open groups (Your data, Plan, App). Each row says how things
 * stand now and opens the page or sheet it is named after. No health values, version or licence
 * text here. The window is tall enough that the whole list composes.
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

    /** Someone whose saved details have loaded, with nothing set yet. */
    private val loaded = MainUiState(profile = UserProfileEntity())

    private val state = mutableStateOf(loaded)

    /** What was opened, saved or started, in order. */
    private val events = mutableListOf<String>()

    private val restoration = StateRestorationTester(composeRule)

    private fun show(initial: MainUiState = loaded, fontScale: Float? = null, diagnostics: Boolean = true) {
        state.value = initial
        restoration.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale ?: density.fontScale)) {
                SpartanTheme {
                    YouScreen(
                        state = state.value,
                        onSaveDemographics = { _, _ -> },
                        onSaveGoal = { type, _, _ -> events += "goal $type" },
                        onOpenProgress = { events += "progress" },
                        onOpenTraining = { events += "weekly plan" },
                        onOpenWindows = { events += "windows" },
                        onOpenRanges = {},
                        onOpenConnections = { events += "WHOOP data" },
                        onOpenReminders = { events += "reminders" },
                        onOpenPrivacy = { events += "privacy" },
                        onOpenDiagnostics = if (diagnostics) { { events += "diagnostics" } } else null,
                        onOpenAbout = { events += "about" },
                        onStartGoalPlan = { preset, _, _, _ -> events += "plan $preset" },
                        onSetCalmerTheme = { events += "calmer $it" },
                        onSetWallpaperColours = { events += "wallpaper $it" },
                        onRemoveProfilePhoto = { events += "remove photo" },
                        onSaveProfile = { name, _, _, _ -> events += "save $name" },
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

    private fun row(title: String) = composeRule.onNode(hasText(title) and hasClickAction())

    /** The row called [title] is read out as its title and [status], and nothing else. */
    private fun assertStatus(title: String, status: String?, now: MainUiState = state.value) {
        state.value = now
        val spoken = row(title).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOfNotNull(title, status), spoken)
    }

    private val editsProfile = SemanticsMatcher("edits the profile") {
        it.config.getOrNull(SemanticsActions.OnClick)?.label == "Edit your profile"
    }

    private fun goal(type: GoalType) = Goal("g", type, 3.0, null, 0, 1)

    private fun window(id: String) = PressureWindow(id, daysOfWeekMask = 0b10, startMinuteOfDay = 11 * 60, endMinuteOfDay = 12 * 60)

    private fun reminder(id: String, on: Boolean) = ReminderEntity(id, id, "", 8, 0, enabled = on)

    @Test
    fun headings_areTheHeadlineThenTheThreeGroups() {
        show()

        val headings = composeRule.onAllNodes(isHeading(), useUnmergedTree = true).fetchSemanticsNodes().map { it.text() }
        assertEquals(listOf("Your plan and settings", "Your data", "Plan", "App"), headings)
    }

    @Test
    fun everyRowIsInItsGroupInOrder_withNothingToOpenFirst() {
        show()

        val expected = listOf(
            "You", "Your plan and settings", "Add your name",
            "Your data", "WHOOP data", "Privacy",
            "Plan", "Goal", "Weekly plan", "Plan settings", "Reminders", "High-pressure windows",
            "App", "Calmer theme", "Wallpaper colors", "About", "Diagnostics",
        )
        assertEquals(expected, allTexts().filter { it in expected })
    }

    @Test
    fun eachRowOpensThePageItNames() {
        show()

        listOf("Weekly plan", "Reminders", "High-pressure windows", "WHOOP data", "Privacy", "About", "Diagnostics").forEach { row(it).performClick() }
        assertEquals(listOf("weekly plan", "reminders", "windows", "WHOOP data", "privacy", "about", "diagnostics"), events)
    }

    @Test
    fun planSettings_openInASheetOfTheSameName() {
        show()

        row("Plan settings").performClick()
        composeRule.onNode(isHeading() and hasText("Plan settings")).assertExists()
    }

    @Test
    fun sampleReadings_areLabelledAndOneTapFromTheirOwnPage_neverShown() {
        val sample = SignalEngine.signals(listOf(MetricReading(MetricType.RECOVERY_SCORE, 57.0, LocalDate.now())))
        show(loaded.copy(whoopIsMock = true, whoopSource = WhoopSource.SAMPLE, signals = sample))

        assertStatus("WHOOP data", "Sample data")
        assertAbsent("57%")
        // The first of the two is the label beside the tab's name.
        composeRule.onAllNodesWithText("Sample data").onFirst().performClick()
        assertEquals(listOf("WHOOP data"), events)
    }

    @Test
    fun withoutReadings_nothingIsCalledSample() {
        show()

        assertAbsent("Sample data")
    }

    // --- Goal ---

    @Test
    fun noGoal_saysNotSet_andPicksOne() {
        show()

        assertStatus("Goal", "Not set")
        row("Goal").performClick()
        composeRule.onNodeWithText("Pick one goal").assertExists()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun aGoal_isNamed_andOpensProgress() {
        show()

        assertStatus("Goal", "Get fitter", loaded.copy(activeGoal = goal(GoalType.FITNESS)))
        row("Goal").performClick()
        assertStatus("Goal", "Get fitter, paused", loaded.copy(pausedGoal = goal(GoalType.FITNESS)))
        row("Goal").performClick()
        assertEquals(listOf("progress", "progress"), events)

        assertStatus("Goal", "Manage weight", loaded.copy(activeGoal = goal(GoalType.WEIGHT_LOSS)))
    }

    /** Progress is where the new goal shows, with any note about a target made safer. */
    @Test
    fun startingAPlan_goesToProgress() {
        show()
        row("Goal").performClick()
        composeRule.onNodeWithText(GoalPreset.GET_FITTER.label).performClick()
        while (composeRule.onAllNodesWithText("Start this plan").fetchSemanticsNodes().isEmpty()) {
            composeRule.onNodeWithText("Next").performClick()
        }

        composeRule.onNodeWithText("Start this plan").performClick()
        assertEquals(listOf("plan GET_FITTER", "progress"), events)
        composeRule.waitForIdle()
        assertAbsent("Start this plan")
    }

    @Test
    fun aCustomGoal_goesToProgressToo() {
        show()
        row("Goal").performClick()
        composeRule.onNodeWithText("Set a custom goal").performClick()

        composeRule.onNodeWithText("Set goal").performClick()
        assertEquals(listOf("goal WEIGHT_LOSS", "progress"), events)
    }

    // --- How things stand ---

    @Test
    fun weeklyPlan_saysTodaysRealPlan_notTheUsualWeeks() {
        val everyDay = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun AM").map { PlannedWorkout(it, WorkoutType.MOBILITY, 20, "Gentle", "") }
        val usual = loaded.copy(weeklyPlan = WeeklyPlan(everyDay, "", ""))
        fun planFor(score: Int) = CoachingEngine().buildPlan(ReadinessSnapshot(1L, recoveryScore = score, band = ReadinessBand.fromRecovery(score))).activities
        show()

        assertStatus("Weekly plan", "Today: strength session, 35\u00a0min", usual.copy(todayActivities = planFor(80)))
        assertStatus("Weekly plan", "Today: loosen hips and shoulders 10\u00a0min, take an easy walk 15\u00a0min", usual.copy(todayActivities = planFor(20)))
        assertStatus("Weekly plan", null, usual.copy(todayActivities = emptyList()))
    }

    @Test
    fun aUsualSession_isFoundOnEveryDayOfTheRealPlan() {
        val plan = PlanEngine().defaultPlan()
        val week = DayOfWeek.entries.map { day -> plan.workouts.first { it.dayOfWeek == day }.type }

        assertEquals(
            listOf(
                WorkoutType.ZONE_2, WorkoutType.STRENGTH, WorkoutType.ZONE_2, WorkoutType.MOBILITY,
                WorkoutType.STRENGTH, WorkoutType.ZONE_2, WorkoutType.RECOVERY,
            ),
            week,
        )
    }

    /** After pain or a referral, no screen suggests a session, and this row is no exception. */
    @Test
    fun onAGentleDay_theWeeklyPlanSuggestsNoSession() {
        val strength = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").map { PlannedWorkout(it, WorkoutType.STRENGTH, 35, "Moderate", "") }
        val gentle = DailyActivity(
            "a", "Gentle, pain-free movement only", ActivityCategory.RECOVERY, ActivityPriority.REQUIRED, "",
            estimatedMinutes = 10, intensity = Intensity.EASY, bestTimeOfDay = TimeOfDay.ANYTIME, ruleId = RuleIds.PAIN_DELOAD,
        )
        show()

        assertStatus("Weekly plan", "Today stays gentle", loaded.copy(weeklyPlan = WeeklyPlan(strength, "", ""), todayActivities = listOf(gentle)))
    }

    @Test
    fun planSettings_sayTheFirstTwoLimits() {
        fun with(limits: PlanConstraints) = loaded.copy(planConstraints = limits)
        show()

        assertStatus("Plan settings", "No limits set")
        assertStatus("Plan settings", "30 min a day, in bed by 11:00 PM", with(PlanConstraints(30, "Knee", 23 * 60, 7 * 60, setOf(AvoidOption.BREATHWORK))))
        assertStatus("Plan settings", "Up at 7:00 AM, no strength training", with(PlanConstraints(wakeMinute = 7 * 60, avoid = setOf(AvoidOption.STRENGTH_TRAINING))))
        assertStatus("Plan settings", "Limits noted", with(PlanConstraints(limitsNote = "Knee")))
    }

    @Test
    fun planSettings_followTheDevicesTwentyFourHourClock() {
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        show(loaded.copy(planConstraints = PlanConstraints(bedtimeMinute = 23 * 60)))

        assertStatus("Plan settings", "In bed by 23:00")
    }

    @Test
    fun reminders_sayWhichAreOn() {
        fun with(plan: Boolean, exercise: Boolean = false, logging: Boolean = false, denied: Boolean = false) = loaded.copy(
            planRemindersEnabled = plan, notificationDenied = denied, reminders = listOf(reminder("exercise", exercise), reminder("logging", logging)),
        )
        show()

        assertStatus("Reminders", "Off")
        assertStatus("Reminders", "Off", with(plan = false, denied = true))
        assertStatus("Reminders", "Plan reminders on", with(plan = true))
        assertStatus("Reminders", "Plan and 1 other on", with(plan = true, exercise = true))
        assertStatus("Reminders", "Plan and 2 others on", with(plan = true, exercise = true, logging = true))
        assertStatus("Reminders", "1 on", with(plan = false, logging = true))
        // Switched on, but Android lets none of them through.
        assertStatus("Reminders", "Notifications are off in system settings", with(plan = true, denied = true))
    }

    @Test
    fun windows_sayHowManyAreSet() {
        show()

        assertStatus("High-pressure windows", "None set")
        assertStatus("High-pressure windows", "1 set", loaded.copy(pressureWindows = listOf(window("a"))))
        assertStatus("High-pressure windows", "2 set", loaded.copy(pressureWindows = listOf(window("a"), window("b"))))
    }

    @Test
    fun whoopData_saysWhatIsInUse() {
        val thisYear = LocalDate.now().withMonth(1).withDayOfMonth(5)
        fun through(day: LocalDate) = loaded.copy(whoopSource = WhoopSource.IMPORT, whoopImportInfo = WhoopImportInfo(9, 0, day.toEpochDay()))
        show()

        assertStatus("WHOOP data", "Nothing added yet")
        assertStatus("WHOOP data", "Imported through Jan 5", through(thisYear))
        val old = thisYear.minusYears(1)
        assertStatus("WHOOP data", "Imported through Jan 5, ${old.year}", through(old))
        // Files that kept their time show both facts, never merged into one.
        val at = LocalDate.of(2026, 12, 26).atTime(10, 12).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        state.value = through(LocalDate.of(2026, 12, 25)).let { it.copy(whoopImportInfo = it.whoopImportInfo!!.copy(importedAtMillis = at)) }
        val (imported, newest) = row("WHOOP data").fetchSemanticsNode().config[SemanticsProperties.Text][1].text.split("\n")
        assertTrue(imported, imported.startsWith("Last import Sat, Dec 26, "))
        assertEquals("Newest reading Fri, Dec 25", newest)
        assertStatus("WHOOP data", "Signed in", loaded.copy(whoopSignedIn = true, whoopSource = WhoopSource.LIVE))
        assertStatus("WHOOP data", "Sign in again to sync", through(thisYear).copy(whoopNeedsReauth = true))
    }

    @Test
    fun privacy_saysWhatCanBeDoneThere() {
        show()

        assertStatus("Privacy", "Export or delete your data")
    }

    @Test
    fun whileLoading_everyRowIsThere_butNothingIsClaimed() {
        show(MainUiState())

        assertStatus("About you", null)
        listOf("Goal", "Weekly plan", "Plan settings", "Reminders", "High-pressure windows", "WHOOP data").forEach { assertStatus(it, null) }
        assertAbsent("Add your name")
        // There may be a goal, so nobody is asked to pick one.
        row("Goal").performClick()
        assertEquals(listOf("progress"), events)
    }

    // --- App ---

    @Test
    fun switches_showTheRealSetting_andApplyAtOnce() {
        show(loaded.copy(calmerTheme = true, wallpaperColours = false))

        assertStatus("Calmer theme", "Quieter colors, less motion")
        row("Calmer theme").assertIsOn().performClick()
        row("Wallpaper colors").assertIsOff().performClick()
        assertEquals(listOf("calmer false", "wallpaper true"), events)
    }

    @Test
    fun withWallpaperColoursOn_theCalmerThemePromisesOnlyLessMotion() {
        show(loaded.copy(wallpaperColours = true))

        row("Wallpaper colors").assertIsOn()
        row("Calmer theme").assertIsOff()
        assertStatus("Calmer theme", "Less motion, colors from your wallpaper")
    }

    @Test
    fun releaseBuild_hasNoDiagnosticsRow() {
        show(diagnostics = false)

        row("About").assertExists()
        assertAbsent("Diagnostics")
    }

    @Test
    fun about_isOneRow_withNoVersionDisclaimerOrLicenceInTheList() {
        show()

        assertStatus("About", null)
        assertAbsent(BuildConfig.VERSION_NAME)
        assertAbsent("general-wellness planner")
        assertAbsent(context.getString(R.string.today_in_context))
        assertAbsent(context.getString(R.string.about_privacy_line))
        assertAbsent("SIL Open Font License")
    }

    // --- The person ---

    @Test
    fun theName_isSaidOnce_andOpensAboutYou() {
        show(MainUiState(profile = UserProfileEntity(displayName = "Mark")))

        assertEquals(1, allTexts().count { it == "Mark" })
        composeRule.onNode(editsProfile).assertHeightIsAtLeast(48.dp).performClick()
        composeRule.onNode(isHeading() and hasText("About you")).assertExists()
    }

    @Test
    fun withoutAName_itAsksForOne_andInventsNoInitials() {
        show()

        assertAbsent("SP")
        assertAbsent("Your profile")
        row("Add your name").performClick()
        composeRule.onNode(isHeading() and hasText("About you")).assertExists()
    }

    @Test
    fun withoutAPhoto_theInitialsStandIn_alsoWhenAPhotoFailed() {
        show(MainUiState(profile = UserProfileEntity(displayName = "Bo-Huei Lin")))
        assertTrue("BL" in allTexts())

        state.value = state.value.copy(profilePhoto = ProfilePhotoUiState(photo = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888), hasSavedPhoto = true))
        assertFalse("BL" in allTexts())

        state.value = state.value.copy(profilePhoto = state.value.profilePhoto.copy(hasError = true))
        assertTrue("BL" in allTexts())
    }

    @Test
    fun photoButtons_areOnlyInAboutYou() {
        show(loaded.copy(profilePhoto = ProfilePhotoUiState(hasSavedPhoto = true)))

        assertAbsent("photo")
        assertAbsent("Remove")
        row("Add your name").performClick()
        composeRule.onNodeWithText("Change photo").assertExists()
        composeRule.onNodeWithText("Remove photo").performClick()
        assertEquals(listOf("remove photo"), events)
    }

    @Test
    fun savingAboutYou_closesIt() {
        show()
        row("Add your name").performClick()
        composeRule.onNodeWithText("What should we call you?").performTextReplacement(" Mark ")

        composeRule.onNodeWithText("Save").performClick()
        assertEquals(listOf("save Mark"), events)
        composeRule.waitForIdle()
        assertAbsent("About you")
    }

    /** A photo is picked from the sheet, so its crop dialog has to be the window on top, also after rotation. */
    @Test
    fun cropping_happensOverAboutYou() {
        fun cropIsOnTop() {
            val crop = composeRule.onNodeWithText("Choose your crop").fetchSemanticsNode().root as ViewRootForTest
            assertSame(ShadowDialog.getLatestDialog().window!!.decorView, crop.view.rootView)
        }
        show()
        row("Add your name").performClick()
        state.value = state.value.copy(profilePhoto = ProfilePhotoUiState(cropSource = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)))
        composeRule.waitForIdle()
        cropIsOnTop()

        restoration.emulateSavedInstanceStateRestore()
        cropIsOnTop()
    }

    @Test
    fun initials_comeOnlyFromAName() {
        assertEquals("BL", profileInitials(" Bo-Huei Lin "))
        assertEquals("M", profileInitials("Mark"))
        assertNull(profileInitials(null))
        assertNull(profileInitials("  "))
    }

    @Test
    fun noHealthValuesPersonalDetailsOrClaims() {
        show(MainUiState(profile = UserProfileEntity(displayName = "Mark"), userAgeYears = 41, userSexAtBirth = SexAtBirth.FEMALE, recoveryScore = 64))

        listOf("Healthy ranges", "General ranges", "64%", "41", "Female", "age and sex", "Premium", "Award").forEach { assertAbsent(it) }
    }

    @Test
    fun everyTarget_isAtLeast48dp() {
        show()

        val targets = composeRule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertTrue("${targets.size}", targets.size >= 12)
        targets.forEach { node ->
            val heightDp = node.boundsInRoot.height / node.layoutInfo.density.density
            assertTrue("\"${node.config.getOrNull(SemanticsProperties.Text)}\" is ${heightDp}dp tall", heightDp >= 48f)
        }
    }

    /**
     * At 200% (Android 14's non-linear scale, as on a device) every Text wraps inside the screen:
     * no line or height is cut off, nothing runs past the right edge, and long lines take more
     * than one line instead of ellipsizing. Native graphics, so glyphs are really measured.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun at200PercentFont_textWrapsAndNothingIsClipped() {
        show(MainUiState(profile = UserProfileEntity(displayName = "Christopher Montgomery-Rivera")), fontScale = 2f)

        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val texts = composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertTrue("${texts.size}", texts.size >= 22)
        val lines = texts.associate { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            assertFalse("\"${node.text()}\" is cut off at 200%", layout.didOverflowHeight || layout.multiParagraph.didExceedMaxLines)
            assertTrue("\"${node.text()}\" runs off screen at 200%", node.boundsInRoot.right <= rootWidth)
            node.text() to layout.lineCount
        }
        assertTrue(lines.getValue("Quieter colors, less motion") > 1)
        assertTrue(lines.getValue("Christopher Montgomery-Rivera") > 1)
    }

    // --- Crop ---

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
        val window = ShadowDialog.getLatestDialog().window!!.decorView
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
}
