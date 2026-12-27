package com.spartan.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.R
import com.spartan.data.whoop.WhoopSource
import com.spartan.data.whoop.csv.WhoopCsvImporter
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.BedtimePlan
import com.spartan.domain.engine.Goal
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.PendingReason
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.engine.SuggestedAction
import com.spartan.domain.engine.WhyToday
import com.spartan.domain.engine.WhyTodayEngine
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.DailyPlan
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.domain.model.TimeOfDay
import com.spartan.ui.components.OneShot
import com.spartan.ui.components.OneShotKey
import com.spartan.ui.screens.CheckInScreen
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.TODAY_HERO_TAG
import com.spartan.ui.screens.TODAY_PRIMARY_TAG
import com.spartan.ui.screens.WhoopImportInfo
import com.spartan.ui.screens.WhoopImportUiState
import com.spartan.ui.screens.shortDay
import com.spartan.ui.theme.SpartanTheme
import com.spartan.ui.theme.todayBlockColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Today rendered on the JVM with the real screenshot data (spec §1: Recovery 64%, Yellow; 7h 34m of
 * about 9h 50m needed; data two days old), never the AI images' values. One picture and one state (a
 * finished holding plan is never also "Day complete", nor "Plan pending"), the zone as word and
 * number with one marker slide (and no marker while pending), "Sample data" once on screen, one
 * raised step only while something is open, a night that always acts and owns bedtime (so nothing is
 * offered twice), a "Why?" that never repeats the picture, done stops without strikethrough, and the
 * short in-context line in place of the full disclaimer. A plain Application keeps app start-up out
 * of UI tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class TodayScreenTest {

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
    private val today = LocalDate.now().toEpochDay()
    private val windDown: SuggestedAction = ActionPlaybook.forMetric(MetricType.SLEEP_DEBT).first()

    private fun activity(id: String, title: String, status: ActivityStatus = ActivityStatus.PLANNED) = DailyActivity(
        id = id,
        title = title,
        // Breathwork opens no exercise debrief, so checking a row here stays a plain check.
        category = ActivityCategory.BREATHWORK,
        priority = ActivityPriority.RECOMMENDED,
        whyItMatters = "A calm few minutes.",
        estimatedMinutes = 10,
        intensity = Intensity.EASY,
        bestTimeOfDay = TimeOfDay.ANYTIME,
        status = status,
        ruleId = "rule-$id",
    )

    /** Recovery 64%, Yellow zone, from today's completed cycle. */
    private fun ready(
        revealPlayedForDay: Long? = null,
        activities: List<DailyActivity> = emptyList(),
        previousRecoveryScore: Int? = null,
        strainTarget: StrainZone? = null,
    ) = MainUiState(
        verdict = MorningVerdict.Ready(
            cycleEpochDay = today,
            recoveryScore = 64,
            zone = RecoveryZone.YELLOW,
            band = ReadinessBand.BALANCED,
            previousRecoveryScore = previousRecoveryScore,
            strainTarget = strainTarget,
        ),
        whyToday = WhyToday("Yellow · 64%", listOf("Sleep was 7h 34m of about 9h 50m needed."), "So today keeps things steady."),
        dataThroughEpochDay = today,
        sleptHours = 7 + 34 / 60.0,
        sleepNeedHours = 9 + 50 / 60.0,
        // The view model stamps the pair with the planning day it was built for: today.
        contextEpochDay = today,
        morningRevealPlayedForDay = revealPlayedForDay,
        todayActivities = activities,
        whoopIsMock = false,
        whoopConnected = true,
    )

    /** Tonight comfortably ahead of now (wind-down in 2h 15m), so nothing ticks past lights-out mid-test. */
    private fun tonightAhead(): BedtimePlan {
        val now = LocalTime.now().let { it.hour * 60 + it.minute }
        return BedtimePlan(
            windDownMinute = (now + 135) % (24 * 60),
            lightsOutMinute = (now + 180) % (24 * 60),
            sleepHours = 9 + 50 / 60.0,
            debtHours = 44 / 60.0,
            needHours = 9 + 50 / 60.0,
        )
    }

    /** A minute of day as the screen formats it, on the device's 12/24-hour clock. */
    private fun clockLabel(minute: Int): String {
        val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
        return LocalTime.of(minute / 60 % 24, minute % 60).format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
    }

    private fun show(
        state: MainUiState,
        bedtime: BedtimePlan? = null,
        onRevealPlayed: (Long) -> Unit = {},
        onSavePlanConstraints: (PlanConstraints) -> Unit = {},
        onOpenRecoveryExplainer: () -> Unit = {},
        onManageConnections: () -> Unit = {},
    ) {
        composeRule.setContent {
            SpartanTheme {
                CheckInScreen(
                    state = state,
                    onComplete = {},
                    onUncomplete = {},
                    onSnooze = {},
                    onSkip = {},
                    onSchedule = {},
                    onManageConnections = onManageConnections,
                    onOpenRecoveryExplainer = onOpenRecoveryExplainer,
                    bedtime = bedtime,
                    onMorningRevealPlayed = onRevealPlayed,
                    onSavePlanConstraints = onSavePlanConstraints,
                )
            }
        }
    }

    private fun scrollTo(matcher: SemanticsMatcher) {
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(matcher)
    }

    private fun string(id: Int, vararg args: Any): String = context.getString(id, *args)

    /** The day on the block, as the screen writes it. */
    private val dateLabel get() = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))

    /** The style a Text actually laid out with — decoration and colour included. */
    private fun laidOutStyle(text: String): TextStyle {
        val node = composeRule.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        requireNotNull(node.config[SemanticsActions.GetTextLayoutResult].action).invoke(results)
        return results.first().layoutInput.style
    }

    /** [text] is drawn whole: every line inside its own box, and the box inside the screen. */
    private fun assertFits(text: String) {
        val node = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        requireNotNull(node.config[SemanticsActions.GetTextLayoutResult].action).invoke(results)
        val lines = results.single().multiParagraph
        // The right edge of what is drawn: a wrapped line's trailing space needs no room.
        val width = (0 until lines.lineCount).maxOf { lines.getLineRight(it) }
        assertTrue("$text needs $width x ${lines.height}, has ${node.size}", width <= node.size.width + 1 && lines.height <= node.size.height + 1)
        val screen = composeRule.onRoot().fetchSemanticsNode().size.width
        assertTrue("$text runs off the side", node.positionInRoot.x >= 0 && node.positionInRoot.x + node.size.width <= screen)
    }

    /** The opened action sheet's title is a heading; plan row titles are not. */
    private fun sheetHeading(title: String) = isHeading() and hasText(title)

    // --- One hero, one primary state ---

    /** A holding plan, done and skipped, under a [reason] verdict — the engine's own "Why today?" copy. */
    private fun finishedHolding(reason: PendingReason, lastCycleEpochDay: Long?): MainUiState {
        val verdict = MorningVerdict.Pending(reason, lastCycleEpochDay = lastCycleEpochDay)
        return MainUiState(
            verdict = verdict,
            whyToday = WhyTodayEngine.explain(null, verdict, null, emptyList(), null, null),
            dataThroughEpochDay = lastCycleEpochDay,
            todayActivities = listOf(
                activity("a", "Box breathing", ActivityStatus.DONE),
                activity("b", "Easy walk", ActivityStatus.SKIPPED),
            ),
            whoopIsMock = false,
            whoopConnected = true,
        )
    }

    @Test
    fun disconnectedWithSavedGuidanceDoesNotClaimThePlanHasNotStarted() {
        val verdict = MorningVerdict.Pending(PendingReason.NO_DATA)
        val guidance = activity("gentle", "Gentle, pain-free movement only").copy(ruleId = RuleIds.PAIN_DELOAD)
        show(
            MainUiState(
                verdict = verdict,
                whyToday = WhyTodayEngine.explain(null, verdict, null, emptyList(), null, null),
                todayActivities = listOf(guidance),
                whoopIsMock = false,
                whoopConnected = false,
            ),
        )
        composeRule.onNodeWithTag(TODAY_HERO_TAG)
            .assert(hasText("Your saved actions are still available."))
            .assert(!hasText("Your plan starts", substring = true))
            .assert(!hasText("%", substring = true))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG)
            .assert(hasContentDescription("Review today’s guidance. Gentle, pain-free movement only"))
    }

    @Test
    fun finishedHoldingPlan_stale_isOneHero_withADataOnlyNote_neverPlanPending() {
        val state = finishedHolding(PendingReason.STALE, lastCycleEpochDay = today - 2)
        // The engine's summary leads with "Plan pending" — exactly what must not sit under "complete".
        assertTrue(state.whyToday!!.summary.startsWith("Plan pending"))
        show(state)

        val newest = LocalDate.ofEpochDay(today - 2).format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
        composeRule.onAllNodes(hasTestTag(TODAY_HERO_TAG)).assertCountEquals(1)
        composeRule.onNodeWithTag(TODAY_HERO_TAG)
            .assert(hasText(string(R.string.today_plan_complete)))
            .assert(hasText(string(R.string.today_holding_note_stale_date, newest)))
            .assert(!hasText("Plan pending", substring = true, ignoreCase = true))
            // The note already names the newest day; the freshness line does not repeat it.
            .assert(!hasText(string(R.string.today_fresh_through_date, newest)))
        // The pending title and the "here's a holding plan" offer give way to the one finished state.
        composeRule.onAllNodesWithText(string(R.string.daybreak_today_no_score)).assertCountEquals(0)
        composeRule.onAllNodesWithText(state.whyToday!!.conclusion).assertCountEquals(0)
        // Nothing is left open: no primary button; the Tonight card carries the one bedtime action.
        composeRule.onAllNodes(hasTestTag(TODAY_PRIMARY_TAG)).assertCountEquals(0)

        assertNoDayCompleteCopy()
        // Down the whole list: still no second "complete" card, and still just the one hero.
        scrollTo(hasText(string(R.string.today_in_context)))
        assertNoDayCompleteCopy()
        assertTrue(composeRule.onAllNodes(hasTestTag(TODAY_HERO_TAG)).fetchSemanticsNodes().size <= 1)
        assertTrue(composeRule.onAllNodesWithText(string(R.string.today_plan_complete), useUnmergedTree = true).fetchSemanticsNodes().size <= 1)
    }

    @Test
    fun finishedHoldingPlan_cycleStillScoring_saysSo_once() {
        show(finishedHolding(PendingReason.NO_COMPLETED_CYCLE, lastCycleEpochDay = today - 1))

        composeRule.onNodeWithTag(TODAY_HERO_TAG)
            .assert(hasText(string(R.string.today_plan_complete)))
            .assert(hasText(string(R.string.today_holding_note_cycle)))
            .assert(!hasText("Plan pending", substring = true, ignoreCase = true))
    }

    private val importedAt = LocalDate.now().atTime(7, 12).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun MainUiState.fromFiles(through: Long) = copy(
        whoopSource = WhoopSource.IMPORT, whoopImportInfo = WhoopImportInfo(30, through - 29, through, importedAt),
        lastSyncedAtMillis = importedAt, dataThroughEpochDay = through,
    )

    /** Both dates on one button, each with its label, and the time of the import for TalkBack. */
    private fun assertImportDates(newest: Long) = composeRule.onNodeWithText("Last import")
        .assert(hasText(shortDay(today)) and hasText("Newest reading") and hasText(shortDay(newest)))
        .assert(hasContentDescription("Last import: ${shortDay(today)}, ${clockLabel(7 * 60 + 12)}. Newest reading: ${shortDay(newest)}."))
        .assert(hasClickAction()).assertHeightIsAtLeast(48.dp)

    private fun assertScoredBlock(score: Int, zone: RecoveryZone, headline: Int) {
        val base = ready(activities = listOf(activity("a", "Easy walk"))).fromFiles(today)
        val verdict = (base.verdict as MorningVerdict.Ready).copy(
            recoveryScore = score, zone = zone, band = ReadinessBand.fromRecovery(score),
        )
        show(base.copy(verdict = verdict))
        val number = "$score%"
        composeRule.onNodeWithTag(TODAY_HERO_TAG).assertIsDisplayed()
            .assert(hasText("Recovery") and hasText(zone.label) and hasText(number) and hasText(string(headline)))
            .assert(hasContentDescription("Recovery ${zone.label}, $score percent", substring = true))
        // The score is the poster's two colors swapped, and the answer is the largest thing on it.
        val poster = todayBlockColors(zone, neutral = false, dark = false, calm = false)
        assertEquals(poster.fill, laidOutStyle(number).color)
        assertEquals(poster.ink, laidOutStyle(string(headline)).color)
        assertTrue(laidOutStyle(string(headline)).fontSize > laidOutStyle(number).fontSize)
        assertImportDates(newest = today)
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assertIsDisplayed()
    }

    @Test
    fun greenBlock_namesTheZoneAndMovement() = assertScoredBlock(82, RecoveryZone.GREEN, R.string.daybreak_today_move)

    @Test
    fun yellowBlock_saysWhenToGoEasier() = assertScoredBlock(42, RecoveryZone.YELLOW, R.string.today_verdict_easy)

    @Test
    fun redBlock_makesRoomForRest() = assertScoredBlock(27, RecoveryZone.RED, R.string.daybreak_today_rest)

    @Test
    fun noScoreBlock_separatesFreshImportFromOldReading_andOffersOneAction() {
        var opened = 0
        val state = finishedHolding(PendingReason.STALE, today - 1).fromFiles(today - 1).copy(todayActivities = emptyList())
        show(state, onManageConnections = { opened++ })
        val headline = string(R.string.daybreak_today_no_score)
        composeRule.onNodeWithTag(TODAY_HERO_TAG).assert(hasText(headline)).assert(!hasText("%", substring = true))
        assertEquals(todayBlockColors(null, neutral = false, dark = false, calm = false).ink, laidOutStyle(headline).color)
        composeRule.onNodeWithTag(TODAY_HERO_TAG).assert(hasText("Your files end on ${shortDay(today - 1).replace(' ', '\u00A0')}. Spartan will not guess."))
        val dates = assertImportDates(newest = today - 1).performClick()
        val button = composeRule.onNodeWithText(string(R.string.whoop_import_newer)).assertIsDisplayed().assertHeightIsAtLeast(56.dp)
        assertTrue(dates.fetchSemanticsNode().boundsInRoot.bottom < button.fetchSemanticsNode().boundsInRoot.top)
        assertEquals(20f, laidOutStyle(string(R.string.whoop_import_newer)).fontSize.value, 0f)
        button.performClick()
        assertEquals(2, opened)
        composeRule.onNodeWithText(string(R.string.onboarding_import)).assertDoesNotExist()
    }

    @Test
    fun importOutcome_doesNotReplaceLastGoodDatesOrTheFinishedHeadline() {
        val state = finishedHolding(PendingReason.STALE, today - 1).fromFiles(today - 1)
        val swap = showSwappable(state.copy(whoopImport = WhoopImportUiState(inProgress = true)))
        composeRule.onNodeWithText(string(R.string.connections_import_in_progress)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.whoop_import_newer)).assertIsNotEnabled()
        swap(state.copy(whoopImport = WhoopImportUiState(failed = true)))
        composeRule.onNodeWithText(string(R.string.connections_import_failed_title)).assertIsDisplayed()
        assertImportDates(newest = today - 1)
        val summary = WhoopCsvImporter.Summary(30, today - 30, today - 1, 0, 0, emptyList(), emptyList())
        swap(state.copy(whoopImport = WhoopImportUiState(summary = summary)))
        composeRule.onNodeWithText(string(R.string.connections_import_success_title)).assertIsDisplayed()
        assertImportDates(newest = today - 1)
        composeRule.onNodeWithTag(TODAY_HERO_TAG).assert(hasText(string(R.string.today_plan_complete)))
    }

    @Test
    @Config(qualifiers = "w320dp-h690dp-night")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun noScoreBlock_legacyImportAtDoubleText_keepsBothFactsAndTheActionReachable() {
        val state = finishedHolding(PendingReason.STALE, today - 1).fromFiles(today - 1).copy(
            todayActivities = emptyList(), whoopImportInfo = WhoopImportInfo(2, today - 2, today - 1),
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                SpartanTheme { CheckInScreen(state, {}, {}, {}, {}, {}, {}) }
            }
        }
        listOf(string(R.string.daybreak_today_no_score), "Last import", "Date unavailable", "Newest reading", shortDay(today - 1)).forEach { assertFits(it) }
        val action = string(R.string.whoop_import_newer)
        composeRule.onNodeWithText(action).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        assertFits(action)
    }

    @Test
    fun todaysUnscoredCycle_keepsTheDatesWhileLoading_andExplainsWhatIsMissing() {
        val state = finishedHolding(PendingReason.NO_COMPLETED_CYCLE, today).fromFiles(today)
        val swap = showSwappable(state.copy(verdict = null))
        assertImportDates(newest = today)
        swap(state)
        assertImportDates(newest = today)
        composeRule.onNodeWithTag(TODAY_HERO_TAG).assert(hasText(string(R.string.today_holding_note_cycle)))
    }

    @Test
    @Config(qualifiers = "w411dp-h780dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun nextActionFitsOnFirstScreen_onThePoster_andIsNotListedTwice() {
        val plan = listOf(
            activity("a", "Morning walk", ActivityStatus.DONE).copy(bestTimeOfDay = TimeOfDay.MORNING),
            activity("b", "Stretch", ActivityStatus.DONE).copy(bestTimeOfDay = TimeOfDay.MIDDAY),
            activity("c", "Drink a glass of water").copy(whyItMatters = "Staying hydrated supports how you feel through the day."),
        )
        val usual = Signal(MetricType.RECOVERY_SCORE, 64.0, listOf(49.0, 55.0, 78.0, 62.0, 70.0, 64.0), 49.0, 78.0, SignalPosition.WITHIN)
        show(ready(activities = plan).fromFiles(today).copy(signals = listOf(usual)))
        val label = composeRule.onNodeWithText(string(R.string.today_see_the_steps), useUnmergedTree = true)
            .assertIsDisplayed().getUnclippedBoundsInRoot()
        val screen = composeRule.onRoot().getUnclippedBoundsInRoot()
        // Allow room for the bottom of the 52dp button below its centred label.
        assertTrue("Action $label must fit in $screen", label.bottom + 16.dp <= screen.bottom)
        composeRule.onAllNodesWithText("Drink a glass of water", useUnmergedTree = true).assertCountEquals(1)
        // It can be put off from right there too.
        listOf(R.string.checkin_find_time, R.string.checkin_skip_today).forEach { composeRule.onNodeWithText(string(it)).assert(hasClickAction()) }
    }

    @Test
    fun waitingForANewerExport_hasOneFilledButton_andTheSavedStepsStayInTheList() {
        val state = finishedHolding(PendingReason.STALE, today - 1).fromFiles(today - 1).copy(todayActivities = listOf(activity("a", "Box breathing")))
        show(state)
        composeRule.onNodeWithText(string(R.string.whoop_import_newer)).assertIsDisplayed()
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.daybreak_today_holding)).assertExists()
        composeRule.onNodeWithText("Box breathing").performScrollTo().assert(hasClickAction())
    }

    @Test
    fun calmerShowsFinalMarker_andConsumesTheRevealForThisDay() {
        val played = mutableListOf<Long>()
        val state = ready()
        composeRule.setContent {
            SpartanTheme(calmer = true) {
                CheckInScreen(state, {}, {}, {}, {}, {}, {}, onMorningRevealPlayed = { played += it })
            }
        }
        composeRule.onNode(SemanticsMatcher.keyIsDefined(OneShotKey), useUnmergedTree = true)
            .assert(SemanticsMatcher.expectValue(OneShotKey, OneShot.SHOW_FINAL))
        assertEquals(listOf(today), played)
    }

    private fun assertNoDayCompleteCopy() {
        composeRule.onAllNodesWithText("Recovery earned", substring = true, ignoreCase = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Day complete", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test
    fun finishedReadyPlan_keepsTheScore_underOneCompleteHeadline() {
        show(ready(revealPlayedForDay = today, activities = listOf(activity("a", "Box breathing", ActivityStatus.DONE))))

        composeRule.onNodeWithTag(TODAY_HERO_TAG)
            .assert(hasText(string(R.string.today_plan_complete)))
            .assert(hasContentDescription("Recovery Yellow, 64 percent", substring = true))
            .assert(hasText("64%"))
        // The verdict's own headline gives way; there is no second card saying the day is done.
        composeRule.onAllNodesWithText(string(R.string.today_verdict_balanced)).assertCountEquals(0)
        assertNoDayCompleteCopy()
    }

    // --- The Pending hero ---

    @Test
    fun unfinishedPendingHero_hasNoMarkerAndNoNumber() {
        show(
            MainUiState(
                verdict = MorningVerdict.Pending(PendingReason.NO_COMPLETED_CYCLE, lastCycleEpochDay = today - 1),
                whyToday = WhyToday(
                    summary = "Today's WHOOP cycle is still being scored.",
                    reasons = listOf("A WHOOP cycle runs from when you fall asleep to when you next fall asleep, so recovery is scored after you wake."),
                    conclusion = "Here's a gentle holding plan until it arrives.",
                ),
                dataThroughEpochDay = today - 1,
                todayActivities = listOf(activity("a", "Box breathing", ActivityStatus.DONE), activity("b", "Easy walk")),
                whoopIsMock = false,
                whoopConnected = true,
            ),
        )

        val hero = composeRule.onNodeWithTag(TODAY_HERO_TAG)
        hero.assert(hasText(string(R.string.daybreak_today_no_score)))
        composeRule.onNodeWithText(string(R.string.daybreak_today_why)).performClick()
        composeRule.onNodeWithText("A WHOOP cycle runs", substring = true).assertExists()
        composeRule.onNodeWithText("Here's a gentle holding plan", substring = true).assertExists()
        // No marker. The stops' checks carry OneShotKey too, so only the picture's descendants count.
        val inHero = hasAnyAncestor(hasTestTag(TODAY_HERO_TAG))
        composeRule.onAllNodes(inHero and SemanticsMatcher.keyIsDefined(OneShotKey), useUnmergedTree = true).assertCountEquals(0)
        // No number: nothing in the hero reads as a percentage, on screen or to TalkBack.
        composeRule.onAllNodes(inHero and hasText("%", substring = true), useUnmergedTree = true).assertCountEquals(0)
        hero.assert(!hasText("%", substring = true) and !hasContentDescription("percent", substring = true))
    }

    // --- The Ready hero ---

    @Test
    fun readyVerdict_saysTheZoneWordAndNumber_andTheMarkerSlidesOnce() {
        val played = mutableListOf<Long>()
        var opened = 0
        show(
            ready(revealPlayedForDay = null, strainTarget = StrainZone.LIGHT),
            onRevealPlayed = { played += it },
            onOpenRecoveryExplainer = { opened++ },
        )

        composeRule.onNodeWithTag(TODAY_HERO_TAG)
            .assert(hasText("64%"))
            .assert(hasContentDescription("Strain target", substring = true))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(hasText(string(R.string.today_verdict_balanced)))
            // One TalkBack stop: headline, zone word and number, and where the numbers come from.
            .assert(hasContentDescription("A steady day. Recovery Yellow, 64 percent", substring = true))
            .assert(hasContentDescription(string(R.string.today_fresh_through_today), substring = true))
            .assert(hasClickAction())
            .performClick()
        assertEquals(1, opened)
        // The zone is a word on the page, never only a colour.
        composeRule.onNode(hasText("Yellow") and hasAnyAncestor(hasTestTag(TODAY_HERO_TAG)), useUnmergedTree = true).assertExists()
        val inHero = hasAnyAncestor(hasTestTag(TODAY_HERO_TAG))
        composeRule.onAllNodes(inHero and hasText("64%", substring = true), useUnmergedTree = true).assertCountEquals(1)
        // "Why?" is the one other target on the poster.
        composeRule.onNode(inHero and hasClickAction(), useUnmergedTree = true).assert(hasAnyDescendant(hasText(string(R.string.daybreak_today_why))))
        composeRule.onNode(SemanticsMatcher.keyIsDefined(OneShotKey), useUnmergedTree = true)
            .assert(SemanticsMatcher.expectValue(OneShotKey, OneShot.PLAY_ONCE))
        assertEquals(listOf(today), played)
    }

    @Test
    fun readyHero_carriesTheComparisonAndTheStrainTarget_butNotTonightsBedtime() {
        val plan = tonightAhead()
        val strain = StrainZone.MODERATE
        show(ready(revealPlayedForDay = today, previousRecoveryScore = 81, strainTarget = strain), bedtime = plan)

        val expected = listOf(
            string(R.string.today_verdict_balanced),
            string(R.string.today_zone_a11y, "Yellow", 64),
            string(R.string.today_vs_down, 81),
            string(R.string.today_strain_range, strain.low, strain.high, strain.label),
            string(R.string.today_fresh_through_today),
        ).joinToString(". ")
        val lightsOut = clockLabel(plan.lightsOutMinute)
        composeRule.onNodeWithTag(TODAY_HERO_TAG)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(expected)))
            .assert(!hasText(lightsOut, substring = true))
        // Keep the overview short. The visible details belong in the expandable explanation.
        composeRule.onNodeWithText(string(R.string.daybreak_today_why)).performClick()
        composeRule.onNodeWithText(string(R.string.today_strain_range, strain.low, strain.high, strain.label)).assertExists()
        scrollTo(hasText(string(R.string.tonight_title, lightsOut)))
    }

    @Test
    fun sampleData_showsOnceAtTheTop_andTalkBackStillHearsItWithTheVerdict() {
        show(ready(revealPlayedForDay = today).copy(whoopIsMock = true))

        composeRule.onAllNodesWithText(string(R.string.checkin_sample_data), useUnmergedTree = true).assertCountEquals(1)
        val inHero = hasAnyAncestor(hasTestTag(TODAY_HERO_TAG))
        composeRule.onAllNodes(inHero and hasText(string(R.string.today_fresh_sample), substring = true), useUnmergedTree = true)
            .assertCountEquals(0)
        composeRule.onNodeWithTag(TODAY_HERO_TAG)
            .assert(hasContentDescription(string(R.string.today_fresh_through_today), substring = true))
            .assert(hasContentDescription(string(R.string.today_fresh_sample), substring = true))
    }

    @Test
    fun sampleChip_isHidden_whenThereIsNoDataToLabel() {
        // Sample mode after "Delete local data": nothing on screen is sample data, so nothing says so.
        val verdict = MorningVerdict.Pending(PendingReason.NO_DATA)
        val why = WhyTodayEngine.explain(null, verdict, null, emptyList(), null, null)
        var opened = 0
        show(MainUiState(verdict = verdict, whyToday = why, whoopIsMock = true), onManageConnections = { opened++ })

        composeRule.onAllNodesWithText(string(R.string.checkin_sample_data), useUnmergedTree = true).assertCountEquals(0)
        composeRule.onNodeWithTag(TODAY_HERO_TAG).assert(!hasText(why.conclusion))
        // One way in, at the top, and not said again at the end.
        composeRule.onNodeWithText(string(R.string.onboarding_import)).assertIsDisplayed().performClick()
        assertEquals(1, opened)
        scrollTo(hasText(string(R.string.today_in_context)))
        composeRule.onAllNodesWithText(string(R.string.checkin_connect_whoop), useUnmergedTree = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("sample data", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test
    fun personalPendingStateDoesNotOfferUnavailableSampleDataOrRepeatConsent() {
        val verdict = MorningVerdict.Pending(PendingReason.NO_DATA)
        fun pending(connected: Boolean) = MainUiState(
            verdict = verdict, whoopIsMock = false, whoopConnected = connected,
            whoopSignInAvailable = true, whoopSignedIn = connected,
            whyToday = WhyTodayEngine.explain(null, verdict, null, emptyList(), null, null,
                signInAvailable = true, signedIn = connected),
        )
        var state by mutableStateOf(pending(false))
        composeRule.setContent { SpartanTheme { CheckInScreen(state, {}, {}, {}, {}, {}, {}) } }
        composeRule.onNodeWithTag(TODAY_HERO_TAG).assert(hasText("Sign in to WHOOP", substring = true))
        composeRule.onAllNodesWithText("sample data", substring = true, ignoreCase = true).assertCountEquals(0)
        state = pending(true)
        composeRule.onNodeWithTag(TODAY_HERO_TAG).assert(!hasText("Sign in", substring = true))
        val waiting = hasText(string(R.string.checkin_empty_wait))
        scrollTo(waiting)
        composeRule.onNode(waiting).assertExists()
        composeRule.onAllNodesWithText("sample data", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test
    fun failedRefreshDoesNotCallAnEmptyScreenSampleDataOrOfferLiveSignIn() {
        val verdict = MorningVerdict.Pending(PendingReason.SYNC_FAILED)
        val why = WhyTodayEngine.explain(null, verdict, null, emptyList(), null, null)
        show(MainUiState(verdict = verdict, whyToday = why, syncFailed = true))

        composeRule.onNodeWithTag(TODAY_HERO_TAG).assert(hasText(why.conclusion))
        composeRule.onNodeWithText(string(R.string.onboarding_import)).assertIsDisplayed()
        composeRule.onAllNodesWithText("sample data", substring = true, ignoreCase = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Connect WHOOP", substring = true).assertCountEquals(0)
    }

    @Test
    fun sourcePromptReflectsVisibleReadingsAndDoesNotOfferLiveSignInForAnImport() {
        val planned = ready(revealPlayedForDay = today, activities = listOf(activity("walk", "Take an easy walk")))
        var state by mutableStateOf(planned.copy(whoopIsMock = true, whoopConnected = false))
        composeRule.setContent { SpartanTheme { CheckInScreen(state, {}, {}, {}, {}, {}, {}) } }
        val prompt = hasText(string(R.string.checkin_connect_whoop))
        scrollTo(prompt)
        composeRule.onNode(prompt).assert(hasText("This is sample data", substring = true))

        state = state.copy(whoopIsMock = false, whoopImportInfo = WhoopImportInfo(1, today, today))
        composeRule.onNode(prompt)
            .assert(!hasText("sample data", substring = true, ignoreCase = true))
            .assert(!hasText("Connect WHOOP", substring = true))
            .assert(hasText("Import", substring = true))

        state = state.copy(whoopConnected = true)
        composeRule.onAllNodes(prompt).assertCountEquals(0)
    }

    @Test
    fun theDateIsALabel_withoutDatedHistory() {
        show(ready(revealPlayedForDay = today))

        composeRule.onNodeWithText(dateLabel).assertHasNoClickAction()
    }

    @Test
    fun readyVerdict_alreadyRevealedToday_showsTheMarkerInPlace() {
        val played = mutableListOf<Long>()
        show(ready(revealPlayedForDay = today), onRevealPlayed = { played += it })

        composeRule.onNode(SemanticsMatcher.keyIsDefined(OneShotKey), useUnmergedTree = true)
            .assert(SemanticsMatcher.expectValue(OneShotKey, OneShot.SHOW_FINAL))
        assertEquals(emptyList<Long>(), played)
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Measure Inter with Android's text shaping and line breaks.
    fun largeText_keepsTheDateTheUsualAndTheNumberApart() {
        val usual = Signal(MetricType.RECOVERY_SCORE, 64.0, listOf(49.0, 55.0, 78.0, 62.0, 70.0, 64.0), 49.0, 78.0, SignalPosition.WITHIN)
        val state = ready(revealPlayedForDay = today).copy(whoopIsMock = true, signals = listOf(usual))
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                SpartanTheme { CheckInScreen(state, {}, {}, {}, {}, {}, {}) }
            }
        }
        fun bounds(text: String) = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val order = listOf(dateLabel, string(R.string.today_fresh_sample), string(R.string.today_verdict_balanced), "64%", "Your usual 49 to 78%")
        order.forEach { assertFits(it) }
        order.zipWithNext().forEach { (above, below) ->
            assertTrue("$above above $below", bounds(above).bottom <= bounds(below).top || bounds(above).right <= bounds(below).left)
        }
    }

    // --- The one primary action ---

    @Test
    fun primaryAction_opensTheFirstActionsSheet_thenTheNextActionsSheet() {
        var state by mutableStateOf(ready(revealPlayedForDay = today, activities = listOf(activity("a", "Box breathing"), activity("b", "Easy walk"))))
        composeRule.setContent {
            SpartanTheme {
                CheckInScreen(
                    state = state,
                    onComplete = { id ->
                        state = state.copy(todayActivities = state.todayActivities.map { if (it.id == id) it.copy(status = ActivityStatus.DONE) else it })
                    },
                    onUncomplete = {},
                    onSnooze = {},
                    onSkip = {},
                    onSchedule = {},
                    onManageConnections = {},
                )
            }
        }

        composeRule.onAllNodes(sheetHeading("Box breathing"), useUnmergedTree = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Box breathing", useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG)
            .assert(hasText("Box breathing"))
            .assert(hasContentDescription("First step. Box breathing.", substring = true))
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            .performClick()
        // The first action's own sheet, not just any sheet.
        composeRule.onNode(sheetHeading("Box breathing"), useUnmergedTree = true).assertExists()
        composeRule.onAllNodes(sheetHeading("Easy walk"), useUnmergedTree = true).assertCountEquals(0)

        // Done from the sheet moves the highlight to the next action.
        composeRule.onNodeWithText(string(R.string.checkin_mark_done)).performClick()
        composeRule.onAllNodes(sheetHeading("Box breathing"), useUnmergedTree = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("Box breathing", useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG)
            .assert(hasText("Easy walk"))
            .assert(hasContentDescription("Next up. Easy walk.", substring = true))
            .performClick()
        composeRule.onNode(sheetHeading("Easy walk"), useUnmergedTree = true).assertExists()
        composeRule.onAllNodes(sheetHeading("Box breathing"), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun gentleGuidanceIsNeverARequiredOrOverdueWorkout() {
        val guidance = activity("gentle", "Gentle, pain-free movement only").copy(
            priority = ActivityPriority.REQUIRED, ruleId = RuleIds.PAIN_DELOAD,
        )
        show(ready(revealPlayedForDay = today, activities = listOf(guidance)))
        fun noPressure() {
            listOf("Required", "Overdue", "Due").forEach { text ->
                composeRule.onAllNodesWithText(text, useUnmergedTree = true).assertCountEquals(0)
            }
        }
        noPressure()
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG)
            .assert(hasText("Review today’s guidance"))
            .assert(hasContentDescription("Review today’s guidance. Gentle, pain-free movement only. You flagged pain recently, so today stays gentle"))
            .performClick()
        composeRule.onNode(sheetHeading(guidance.title), useUnmergedTree = true).assertExists()
        noPressure()
    }

    @Test
    fun aPersonalSessionCanStayOnTheListWithoutBeingPromotedOnAGentleDay() {
        val gentle = activity("gentle", "Gentle option", ActivityStatus.DONE).copy(ruleId = RuleIds.PAIN_DELOAD)
        val custom = activity("mine", "My training session").copy(
            ruleId = ActionPlaybook.USER_ADDED_RULE, intensity = Intensity.MODERATE,
        )
        show(ready(revealPlayedForDay = today, activities = listOf(gentle, custom)))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("My training session", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Ready for a big day").assertDoesNotExist()
        composeRule.onNodeWithText("Set aside for today", useUnmergedTree = true).performScrollTo().performClick()
        composeRule.onNodeWithText("This session is still on your list.", substring = true).assertExists()
        composeRule.onNodeWithText("Snooze 1 hour").assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.checkin_mark_done)).assertDoesNotExist()
    }

    private fun openRecordedSessionOnGentleDay(status: ActivityStatus) {
        val guidance = activity("gentle", "Gentle option").copy(ruleId = RuleIds.PAIN_DELOAD)
        val strength = activity("strength", "Recorded strength", status).copy(
            intensity = Intensity.HARD,
            whyItMatters = "It's a good window for strength.",
            instructions = listOf("Begin the first set."),
        )
        show(ready(revealPlayedForDay = today, activities = listOf(guidance, strength)))
        composeRule.onNodeWithText(strength.title, useUnmergedTree = true).performScrollTo().performClick()
        composeRule.onNode(sheetHeading(strength.title), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText(strength.whyItMatters).assertDoesNotExist()
        composeRule.onNodeWithText(strength.instructions.first()).assertDoesNotExist()
        listOf(R.string.checkin_find_time, R.string.checkin_snooze_hour,
            R.string.checkin_mark_done, R.string.checkin_skip_today).forEach {
            composeRule.onNodeWithText(string(it)).assertDoesNotExist()
        }
    }

    @Test
    fun completedSessionIsHistoryWithUndoAfterPain() {
        openRecordedSessionOnGentleDay(ActivityStatus.DONE)
        composeRule.onNodeWithText(string(R.string.checkin_mark_not_done)).performClick()
        composeRule.onNode(sheetHeading("Recorded strength"), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun skippedSessionCannotRestartStrenuousCoachingAfterPain() {
        openRecordedSessionOnGentleDay(ActivityStatus.SKIPPED)
        composeRule.onNodeWithText(string(R.string.checkin_mark_not_done)).assertDoesNotExist()
    }

    @Test
    fun theStepsSheetLeadsToTheReadingBehindIt_andClosesFirst() {
        val linked = activity("a", "Box breathing").copy(relatedMetric = MetricType.RECOVERY_SCORE)
        val opened = mutableListOf<MetricType>()
        composeRule.setContent {
            SpartanTheme {
                CheckInScreen(ready(revealPlayedForDay = today, activities = listOf(linked)), {}, {}, {}, {}, {}, {}, onOpenMetric = { opened += it })
            }
        }
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).performClick()
        composeRule.onNodeWithText("Open Recovery details").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(MetricType.RECOVERY_SCORE), opened)
        composeRule.onNode(sheetHeading("Box breathing"), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun everyInstructionIsOnTheSheetAtOnce_numberedInOrder() {
        val steps = listOf("Sit comfortably.", "Relax your shoulders.", "Breathe normally.")
        show(ready(revealPlayedForDay = today, activities = listOf(activity("a", "Pause").copy(instructions = steps))))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).performClick()

        val tops = steps.mapIndexed { index, step ->
            // One TalkBack stop each: the number, then what to do.
            composeRule.onNode(hasText("${index + 1}") and hasText(step)).performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText(step, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        }
        assertEquals(tops.sorted(), tops)
        // Nothing has to be swiped to while moving.
        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).assertDoesNotExist()
    }

    @Test
    fun aSingleInstructionHasNoNumber() {
        val action = activity("a", "Pause").copy(instructions = listOf("Sit comfortably."))
        show(ready(revealPlayedForDay = today, activities = listOf(action)))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).performClick()
        composeRule.onNodeWithText("Sit comfortably.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("1", useUnmergedTree = true).assertDoesNotExist()
    }

    /** The night's "Add" for its wind-down. */
    private val addWindDown = hasContentDescription(string(R.string.insights_add_a11y, windDown.title)) and hasClickAction()

    @Test
    fun finishedPlan_withoutABedtime_hasNoPrimary_andOneSetBedtimeButton_atNight() {
        show(ready(revealPlayedForDay = today, activities = listOf(activity("a", "Box breathing", ActivityStatus.DONE))), bedtime = null)

        // Nothing is left open, so there is no primary button to repeat the Tonight card's action.
        composeRule.onAllNodes(hasTestTag(TODAY_PRIMARY_TAG)).assertCountEquals(0)
        composeRule.onAllNodesWithText(string(R.string.wizard_plan_settings_save)).assertCountEquals(0)
        scrollTo(addWindDown)
        composeRule.onAllNodesWithText(string(R.string.today_set_bedtime)).assertCountEquals(1)
        composeRule.onNode(hasText(string(R.string.today_set_bedtime)) and hasClickAction())
            .assert(hasContentDescription(string(R.string.today_set_bedtime_a11y)))
            .performClick()
        composeRule.onNodeWithText(string(R.string.wizard_plan_settings_save)).assertExists()
    }

    @Test
    fun finishedPlan_withABedtime_hasNoPrimary_theNightAddsTheWindDown_thenItIsTheNextStep() {
        val added = mutableListOf<Pair<SuggestedAction, MetricType>>()
        var state by mutableStateOf(ready(revealPlayedForDay = today, activities = listOf(activity("a", "Box breathing", ActivityStatus.DONE))))
        composeRule.setContent {
            SpartanTheme {
                CheckInScreen(
                    state, {}, {}, {}, {}, {}, {},
                    bedtime = tonightAhead(),
                    onAddAction = { action, metric ->
                        added += action to metric
                        state = state.copy(todayActivities = state.todayActivities + ActionPlaybook.toActivity(action, metric, today))
                    },
                )
            }
        }

        composeRule.onAllNodes(hasTestTag(TODAY_PRIMARY_TAG)).assertCountEquals(0)
        scrollTo(addWindDown)
        composeRule.onAllNodes(addWindDown).assertCountEquals(1)
        composeRule.onNode(addWindDown).performClick()
        // Filed under sleep debt.
        assertEquals(listOf(windDown to MetricType.SLEEP_DEBT), added)
        // Now it is a stop on the day's line and the next step, so the night no longer repeats it.
        composeRule.onAllNodes(addWindDown).assertCountEquals(0)
        scrollTo(hasTestTag(TODAY_PRIMARY_TAG))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assert(hasText(windDown.title))
        composeRule.onAllNodesWithText(windDown.title, useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun nothingLeftToDo_hasNoPrimaryButton_andTheNightClosesTheDay() {
        val plannedWindDown = ActionPlaybook.toActivity(windDown, MetricType.SLEEP_DEBT, today).copy(status = ActivityStatus.DONE)
        val plan = tonightAhead()
        show(
            ready(revealPlayedForDay = today, activities = listOf(activity("a", "Box breathing", ActivityStatus.DONE), plannedWindDown)),
            bedtime = plan,
        )

        composeRule.onNodeWithTag(TODAY_HERO_TAG).assert(hasText(string(R.string.today_plan_complete)))
        composeRule.onAllNodes(hasTestTag(TODAY_PRIMARY_TAG)).assertCountEquals(0)
        scrollTo(hasText(string(R.string.tonight_title, clockLabel(plan.lightsOutMinute))))
        composeRule.onAllNodes(addWindDown).assertCountEquals(0)
    }

    // --- Tonight ---

    @Test
    fun theBedtimeStopIsTheNight_saidOnce_andTheNextStepWhenItIsAllThatIsLeft() {
        val plan = tonightAhead()
        val title = "In bed by ${clockLabel(plan.lightsOutMinute)}"
        val anchor = activity("bed", title).copy(ruleId = RuleIds.SLEEP_ANCHOR, category = ActivityCategory.SLEEP)
        show(ready(revealPlayedForDay = today, activities = listOf(anchor)), bedtime = plan)

        scrollTo(hasTestTag(TODAY_PRIMARY_TAG))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assert(hasText(title)).assert(hasContentDescription("First step. $title.", substring = true))
        composeRule.onAllNodesWithText(title, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNode(isHeading() and hasText(title) and hasTestTag(TODAY_PRIMARY_TAG)).assertExists()
        // Its check is its own target, like every other stop's.
        composeRule.onNode(hasContentDescription(title) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    /** Build 1: "Last night" is the night the state was built for, today's, and nothing older. One TalkBack sentence. */
    private val lastNightLine get() = context.getString(R.string.today_tonight_last_night, "7h 34m", "9h 50m")

    private fun lastNightShown() =
        composeRule.onAllNodes(hasText("Last night", substring = true) or hasContentDescription("Last night", substring = true), useUnmergedTree = true)
            .fetchSemanticsNodes().size

    /** Down to the end of the list, so everything the night says is on screen. */
    private fun scrollToTheEnd() = scrollTo(hasText(string(R.string.today_in_context)))

    @Test
    fun tonight_saysLastNight_onceForTodaysState() {
        show(ready(revealPlayedForDay = today), bedtime = tonightAhead())
        scrollToTheEnd()
        composeRule.onAllNodes(hasContentDescription(lastNightLine)).assertCountEquals(1)
        composeRule.onNodeWithText("Slept 7h 34m", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Needed about 9h 50m", useUnmergedTree = true).assertExists()
    }

    @Test
    fun tonight_neverCallsYesterdaysStateLastNight_pastMidnight() {
        show(ready(revealPlayedForDay = today).copy(contextEpochDay = today - 1), bedtime = tonightAhead())
        scrollToTheEnd()
        assertEquals(0, lastNightShown())
    }

    /** WHOOP's sleep need already counts recent short nights: the debt explains the target and is never added to it. */
    @Test
    fun theSleepTargetCountsTheDebtOnce_andAGivenBedtimeIsNeverCalledAnEstimate() {
        val plan = tonightAhead()
        var bedtime by mutableStateOf(plan)
        composeRule.setContent { SpartanTheme { CheckInScreen(ready(revealPlayedForDay = today), {}, {}, {}, {}, {}, {}, bedtime = bedtime) } }
        scrollToTheEnd()
        composeRule.onNodeWithText(string(R.string.today_tonight_need_debt, "9h 50m", "44m"), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText(string(R.string.today_tonight_debt, "44m"), useUnmergedTree = true).assertDoesNotExist()

        bedtime = plan.copy(fromUserBedtime = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(string(R.string.today_tonight_user), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("estimated", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.today_tonight_debt, "44m"), useUnmergedTree = true).assertExists()
    }

    @Test
    fun tonightWithoutATarget_andYesterdaysState_saysWhatToDo_notThatLastNightIsKnown() {
        show(ready(revealPlayedForDay = today).copy(contextEpochDay = today - 1), bedtime = null)
        scrollTo(hasText(string(R.string.today_tonight_no_target_title)))
        composeRule.onNodeWithText(string(R.string.today_tonight_no_sleep_body)).assertExists()
        assertEquals(0, lastNightShown())
    }

    @Test
    fun tonightWithoutATarget_setsTheUsualBedtime_andSavesThroughToday() {
        val saved = mutableListOf<PlanConstraints>()
        show(
            ready(revealPlayedForDay = today, activities = listOf(activity("a", "Box breathing"))).copy(sleptHours = null, sleepNeedHours = null),
            bedtime = null,
            onSavePlanConstraints = { saved += it },
        )

        scrollTo(hasText(string(R.string.today_tonight_no_target_title)))
        // No sleep data either: it says what to do, not only what is missing.
        composeRule.onNodeWithText(string(R.string.today_tonight_no_sleep_body)).assertExists()
        // Without a target the wind-down is still one tap away, below the bedtime button.
        scrollTo(addWindDown)
        val setBedtime = composeRule.onNode(hasText(string(R.string.today_set_bedtime)) and hasClickAction())
        val windDownTop = composeRule.onNode(hasText(windDown.title), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue(windDownTop > setBedtime.fetchSemanticsNode().boundsInRoot.bottom)
        // The primary step only ever opens an action, so this is the card's own button.
        setBedtime
            .assert(hasContentDescription(string(R.string.today_set_bedtime_a11y)))
            .performClick()

        composeRule.onNodeWithText(string(R.string.wizard_plan_settings_save)).performClick()
        assertEquals(1, saved.size)
    }

    @Test
    fun pastLightsOut_theNightOffersNoWindDown_andAPlannedOneStaysAStop() {
        val now = LocalTime.now().let { it.hour * 60 + it.minute }
        // Lights-out was half an hour ago: "Lights out soon", and no step for a time already gone.
        val late = BedtimePlan(
            windDownMinute = Math.floorMod(now - 75, 24 * 60),
            lightsOutMinute = Math.floorMod(now - 30, 24 * 60),
            sleepHours = 9 + 50 / 60.0,
            debtHours = 44 / 60.0,
            needHours = 9 + 50 / 60.0,
        )
        val base = ready(revealPlayedForDay = today, activities = listOf(activity("a", "Box breathing", ActivityStatus.DONE)))
        var state by mutableStateOf(base)
        composeRule.setContent {
            SpartanTheme { CheckInScreen(state, {}, {}, {}, {}, {}, {}, bedtime = late) }
        }

        scrollTo(hasText(string(R.string.tonight_title_late)))
        composeRule.onNodeWithText(string(R.string.tonight_body_late, clockLabel(late.lightsOutMinute))).assertExists()
        composeRule.onAllNodes(addWindDown).assertCountEquals(0)
        composeRule.onAllNodesWithText(windDown.title).assertCountEquals(0)

        // Already in the plan, it is a stop on the day's line, and still never offered again.
        state = base.copy(todayActivities = base.todayActivities + ActionPlaybook.toActivity(windDown, MetricType.SLEEP_DEBT, today))
        scrollTo(hasTestTag(TODAY_PRIMARY_TAG))
        composeRule.onAllNodesWithText(windDown.title, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onAllNodes(addWindDown).assertCountEquals(0)
    }

    // --- Why? ---

    /** A Ready day up from 58% yesterday, explained by the real engine (its summary repeats the hero). */
    private fun readyUpFromYesterday(): MainUiState {
        val state = ready(revealPlayedForDay = today, activities = listOf(activity("a", "Box breathing")), previousRecoveryScore = 58)
        val readings = ReadinessSnapshot(today, dayStrainPrior = 9.5, previousCycleEpochDay = today - 1)
        val why = WhyTodayEngine.explain(readings, state.verdict!!, null, emptyList(), state.sleptHours, state.sleepNeedHours)
        return state.copy(whyToday = why)
    }

    @Test
    fun whyToday_opensInPlace_saysEachReasonOnce_andNeverRepeatsThePicture() {
        val state = readyUpFromYesterday()
        val why = requireNotNull(state.whyToday)
        assertTrue(why.summary.contains("up from 58% yesterday"))
        show(state)

        composeRule.onNodeWithTag(TODAY_HERO_TAG).assert(hasContentDescription(string(R.string.today_vs_up, 58), substring = true))
        val row = composeRule.onNode(hasText(string(R.string.daybreak_today_why)) and hasClickAction())
        composeRule.onNodeWithText("Up from 58% yesterday", useUnmergedTree = true).assertExists()
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(R.string.today_why_collapsed)))
            .assert(!hasText("64%", substring = true))
        (why.reasons + why.conclusion).forEach { composeRule.onAllNodesWithText(it).assertCountEquals(0) }
        row.performClick()
        (why.reasons + why.conclusion).forEach { composeRule.onAllNodesWithText(it, useUnmergedTree = true).assertCountEquals(1) }
        // Yesterday's strain is one of the reasons here, so the facts under them leave it out.
        composeRule.onAllNodesWithText("strain was", substring = true, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onAllNodesWithText("58%", substring = true, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNode(hasText(string(R.string.today_why_hide)) and hasClickAction()).performClick()
        composeRule.onAllNodesWithText(why.conclusion).assertCountEquals(0)
    }

    @Test
    fun whyToday_withReadings_showsWhatEachOnePutInThePlan() {
        val readings = listOf(
            Signal(MetricType.RECOVERY_SCORE, 64.0, listOf(70.0, 72.0, 74.0, 64.0), 70.0, 74.0, SignalPosition.BELOW),
            Signal(MetricType.HRV_RMSSD, 58.0, listOf(66.0, 70.0, 58.0), 65.0, 71.0, SignalPosition.BELOW),
            Signal(MetricType.RESTING_HEART_RATE, 54.0, listOf(53.0, 54.0, 55.0), 53.0, 55.0, SignalPosition.WITHIN),
        )
        val breathing = activity("a", "Breathe slowly").copy(ruleId = RuleIds.LOW_HRV_TREND, relatedMetric = MetricType.HRV_RMSSD)
        // A goal's card names a metric too, but no reading put it there.
        val goalCard = activity("b", "Stretch").copy(ruleId = RuleIds.GOAL_FOCUS, relatedMetric = MetricType.RECOVERY_SCORE)
        val opened = mutableListOf<MetricType>()
        composeRule.setContent {
            SpartanTheme {
                CheckInScreen(
                    ready(revealPlayedForDay = today, activities = listOf(breathing, goalCard)).copy(signals = readings),
                    {}, {}, {}, {}, {}, {}, onOpenMetric = { opened += it },
                )
            }
        }
        composeRule.onNode(hasText(string(R.string.daybreak_today_why)) and hasClickAction()).performClick()
        composeRule.onNodeWithContentDescription("HRV 58 ms, below your usual. In your plan: Breathe slowly", substring = true, ignoreCase = true)
            .performScrollTo().performClick()
        assertEquals(listOf(MetricType.HRV_RMSSD), opened)
        composeRule.onAllNodes(hasContentDescription("In your plan", substring = true)).assertCountEquals(1)
        composeRule.onNodeWithContentDescription("Resting HR 54 bpm", substring = true).assert(hasContentDescription("usual range", substring = true, ignoreCase = true))
    }

    @Test
    fun whyToday_withoutObservations_showsThePlansConclusionOnce() {
        val why = WhyToday("Yellow · 64%", emptyList(), "So today keeps things steady.")
        show(ready(revealPlayedForDay = today).copy(whyToday = why))
        scrollTo(hasText(string(R.string.daybreak_today_why)))
        composeRule.onNode(hasText(string(R.string.daybreak_today_why)) and hasClickAction())
            .assert(!hasText(why.conclusion))
            .performClick()
        composeRule.onAllNodesWithText(why.conclusion, useUnmergedTree = true).assertCountEquals(1)
    }

    /** On a wide window the answer and its one action stand beside the rest of the day, not above it. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun aWideWindow_putsTheAnswerAndTheNextStepBesideTheDay() {
        val state = readyWith(listOf(activity("a", "Box breathing"), activity("b", "Easy walk")))
        show(state)
        val answer = composeRule.onNodeWithTag(TODAY_HERO_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        val next = composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        val rest = composeRule.onNode(hasText("Easy walk") and hasClickAction())
            .getUnclippedBoundsInRoot()
        assertTrue("$next under $answer", next.top >= answer.bottom && next.right <= answer.right)
        assertTrue("$rest beside $answer", rest.left >= answer.right && rest.bottom <= next.bottom)
        // "Why?" opens in place, as it does on a phone.
        composeRule.onNodeWithText(requireNotNull(state.whyToday).conclusion).assertDoesNotExist()
        composeRule.onNode(hasText(string(R.string.daybreak_today_why)) and hasClickAction()).performClick()
        composeRule.onNodeWithText(state.whyToday!!.conclusion).assertExists()
    }

    /** TalkBack reads a button's own sentence and then every word left inside it, so those words must be marked as said. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun whatIsInOneSentence_isNotReadOutAgain() {
        show(readyWith(listOf(activity("a", "Box breathing"), activity("b", "Easy walk"))).fromFiles(today))
        val rows = SemanticsMatcher("several words in one sentence") {
            it.config.contains(SemanticsProperties.ContentDescription) && it.config.contains(SemanticsProperties.Text) && it.config[SemanticsProperties.Text].size > 1
        }
        val found = composeRule.onAllNodes(rows).fetchSemanticsNodes()
        assertTrue("the dates, the score and the next step: ${found.size}", found.size >= 3)
        val spokenTwice = found.flatMap { row ->
            val sentence = row.config[SemanticsProperties.ContentDescription].joinToString()
            composeRule.onAllNodes(hasAnyAncestor(SemanticsMatcher("inside") { it.id == row.id }) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
                .fetchSemanticsNodes().filterNot { it.config.contains(SemanticsProperties.InvisibleToUser) }
                .map { it.config[SemanticsProperties.Text].joinToString() }.filter { it in sentence }
        }
        assertEquals(emptyList<String>(), spokenTwice)
    }

    /** Without a score the one thing to do is the import. It must be on a small phone's first screen, above the tab bar. */
    @Test
    @Config(qualifiers = "w320dp-h569dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aSmallPhone_showsTheImportButtonWithoutScrolling() {
        show(finishedHolding(PendingReason.STALE, today - 1).fromFiles(today - 1).copy(todayActivities = emptyList()))
        val button = composeRule.onNodeWithText(string(R.string.whoop_import_newer)).getUnclippedBoundsInRoot()
        val statusBar = 24.dp
        val tabBar = 104.dp
        assertTrue("$button", button.bottom <= 569.dp - tabBar - statusBar)
    }

    // --- Action rows ---

    @Test
    fun doneRow_hasNoStrikethrough_andKeepsItsFullContrastTitle() {
        lateinit var colors: ColorScheme
        composeRule.setContent {
            SpartanTheme {
                colors = MaterialTheme.colorScheme
                CheckInScreen(
                    ready(
                        revealPlayedForDay = today,
                        activities = listOf(
                            activity("a", "Box breathing", ActivityStatus.DONE),
                            activity("b", "Easy walk", ActivityStatus.SKIPPED),
                            activity("c", "Evening stretch"),
                        ),
                    ),
                    {}, {}, {}, {}, {}, {},
                )
            }
        }

        val done = laidOutStyle("Box breathing")
        assertNotEquals(TextDecoration.LineThrough, done.textDecoration)
        assertEquals(colors.onSurface, done.color)
        // A skipped row is quieter, but never struck through either.
        val skipped = laidOutStyle("Easy walk")
        assertNotEquals(TextDecoration.LineThrough, skipped.textDecoration)
        assertEquals(colors.onSurfaceVariant, skipped.color)
        composeRule.onNodeWithText(string(R.string.checkin_skipped_today), useUnmergedTree = true).assertExists()
        // Already done on a visit: the filled check shows its final frame, no replayed celebration.
        composeRule.onAllNodes(SemanticsMatcher.expectValue(OneShotKey, OneShot.SHOW_FINAL), useUnmergedTree = true).assertCountEquals(2)
    }

    // --- The in-context line ---

    @Test
    fun theListEndsWithTheInContextLine_notTheFullDisclaimer() {
        show(ready(revealPlayedForDay = today, activities = listOf(activity("a", "Box breathing"))))

        scrollTo(hasText(string(R.string.today_in_context)))
        composeRule.onNodeWithText(
            "Wellness and fitness guidance, not medical advice. Stop and seek care for pain, illness, or unusual symptoms.",
        ).assertExists()
        composeRule.onAllNodesWithText(string(R.string.wellness_disclaimer)).assertCountEquals(0)
    }
    @Test
    fun recoveryHeroIncludesPersonalUsualFromRuntimeSignal() {
        val signal = Signal(
            MetricType.RECOVERY_SCORE, 64.0, listOf(49.0, 55.0, 78.0, 62.0, 70.0, 64.0),
            49.0, 78.0, SignalPosition.WITHIN,
        )
        show(ready().copy(signals = listOf(signal)))
        val description = composeRule.onNodeWithTag(TODAY_HERO_TAG).fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString(" ")
        assertTrue(description, description.contains("In your usual range"))
        assertTrue(description, description.contains("49") && description.contains("78"))
    }

    @Test
    fun recoveryHeroUsesCurrentHistory_whenImportedFutureRecoveryHasADifferentScore() {
        val readings = listOf(40.0, 42.0, 44.0, 46.0, 48.0, 64.0, 90.0).mapIndexed { index, value ->
            com.spartan.domain.model.MetricReading(MetricType.RECOVERY_SCORE, value,
                LocalDate.ofEpochDay(today).minusDays(5L - index), id = index.toLong())
        }
        show(ready().copy(readings = readings, signals = com.spartan.domain.engine.SignalEngine.signals(readings)))
        val description = composeRule.onNodeWithTag(TODAY_HERO_TAG).fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString(" ")
        assertTrue(description, description.contains("Above your usual"))
        assertTrue(description, description.contains("Your usual 41 to 47%"))
    }


    @Test
    fun dateHistoryKeepsMissingNightsBlankAndExcludesFutureReadings() {
        val date = LocalDate.ofEpochDay(today)
        val values = listOf(-2L to 53.0, 0L to 64.0, 1L to 99.0).mapIndexed { index, (offset, score) ->
            com.spartan.domain.model.MetricReading(MetricType.RECOVERY_SCORE, score, date.plusDays(offset), id = index.toLong())
        }
        show(ready().copy(signals = com.spartan.domain.engine.SignalEngine.signals(values)))
        composeRule.onNodeWithText(dateLabel).assertHeightIsAtLeast(48.dp).performClick()
        composeRule.onNodeWithText(string(R.string.daybreak_today_history)).assertExists()
        composeRule.onNodeWithText("Yellow · 53%").assertExists()
        composeRule.onAllNodesWithText(string(R.string.daybreak_today_no_reading), useUnmergedTree = true).assertCountEquals(5)
        composeRule.onNodeWithText("99%", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("0%", substring = true).assertDoesNotExist()
    }

    @Test
    fun checkingThePrimaryRowAndUndoingDoNotOpenItsSteps() {
        val plan = listOf(activity("a", "Box breathing"), activity("b", "Easy walk"))
        var state by mutableStateOf(ready(revealPlayedForDay = today, activities = plan))
        composeRule.setContent {
            SpartanTheme {
                CheckInScreen(
                    state,
                    { id -> state = state.copy(todayActivities = plan.map { if (it.id == id) it.copy(status = ActivityStatus.DONE) else it }) },
                    { state = state.copy(todayActivities = plan) },
                    {}, {}, {}, {},
                )
            }
        }
        val checkbox = composeRule.onNodeWithContentDescription("Box breathing")
        checkbox.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        composeRule.onNode(sheetHeading("Box breathing")).assertDoesNotExist()
        composeRule.onNodeWithText("1 of 2 done\u00A0· 20 min").assertExists()
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assert(hasText("Easy walk"))
        checkbox.performClick()
        composeRule.onNodeWithText("0 of 2 done\u00A0· 20 min").assertExists()
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assert(hasText("Box breathing"))
    }

    @Test
    fun aGreenScoreKeepsItsNumberAndDefersToAnAdjustedPlan() {
        val base = ready(activities = listOf(activity("gentle", "Gentle option").copy(ruleId = RuleIds.PAIN_DELOAD)))
        val verdict = (base.verdict as MorningVerdict.Ready).copy(
            recoveryScore = 80, zone = RecoveryZone.GREEN, band = ReadinessBand.PRIMED,
        )
        show(base.copy(verdict = verdict))
        composeRule.onNodeWithTag(TODAY_HERO_TAG)
            .assert(hasText("80%")).assert(hasContentDescription("Recovery Green, 80 percent", substring = true))
            .assert(hasText(string(R.string.daybreak_today_rest)))
        composeRule.onNodeWithText(string(R.string.today_pain_note), useUnmergedTree = true).assertExists()
        // The poster gives up green, so the color never argues with rest.
        assertEquals(todayBlockColors(null, neutral = true, dark = false, calm = false).fill, laidOutStyle("80%").color)
    }

    @Test
    @Config(qualifiers = "w320dp-h690dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Measure Inter with Android's text shaping and line breaks.
    fun narrowPhoneAtDoubleTextFitsAFullScoreAndSeparateActionTargets() {
        val title = "Hydration and evening check-in"
        val base = ready(revealPlayedForDay = today, activities = listOf(activity("a", title)))
        val scored = (base.verdict as MorningVerdict.Ready).copy(
            recoveryScore = 100, zone = RecoveryZone.GREEN, band = ReadinessBand.PRIMED,
        )
        val state = base.copy(verdict = scored, whoopIsMock = true)
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                SpartanTheme { CheckInScreen(state, {}, {}, {}, {}, {}, {}) }
            }
        }
        assertFits("100%")
        assertFits("Recovery")
        assertFits("Green")
        assertFits(string(R.string.daybreak_today_move))
        scrollTo(hasTestTag(TODAY_PRIMARY_TAG))
        assertFits(title)
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithContentDescription(title).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    // --- The first action's reason ---

    private val goalReason = "Part of your Feel steadier goal"
    private val painReason = "You flagged pain recently, so today stays gentle"
    private val checkInReason = "One of today's readings is outside your usual range"

    private val painRow = activity("pain", "Gentle, pain-free movement only").copy(
        category = ActivityCategory.RECOVERY, priority = ActivityPriority.REQUIRED, ruleId = RuleIds.PAIN_DELOAD,
    )
    private val checkInRow = activity("check-in", "Check in with how you feel").copy(
        category = ActivityCategory.RECOVERY, priority = ActivityPriority.REQUIRED,
        ruleId = RuleIds.CLINICIAN_REFERRAL, intensity = Intensity.REST,
    )

    /**
     * A Ready day for today whose plan is [activities], explained by the real engine (so "Why this
     * plan?" ends on the plan's own conclusion), with [goal] active. As the view model does, the
     * state says whether today's plan carries the check-in.
     */
    private fun readyWith(activities: List<DailyActivity>, goal: GoalType? = null): MainUiState {
        val base = ready(revealPlayedForDay = today, activities = activities)
        val plan = DailyPlan(today, "Today", ReadinessBand.BALANCED, activities)
        return base.copy(
            whyToday = WhyTodayEngine.explain(null, base.verdict!!, plan, emptyList(), base.sleptHours, base.sleepNeedHours),
            activeGoal = goal?.let { Goal("g", it, targetValue = 3.0, baselineValue = null, startEpochDay = today - 7, targetEpochDay = today + 21) },
            planHasCheckIn = activities.any { it.ruleId == RuleIds.CLINICIAN_REFERRAL },
        )
    }

    /** Shows [initial]; the returned function swaps in another state on the same screen. */
    private fun showSwappable(initial: MainUiState, bedtime: BedtimePlan? = null): (MainUiState) -> Unit {
        var state by mutableStateOf(initial)
        composeRule.setContent { SpartanTheme { CheckInScreen(state, {}, {}, {}, {}, {}, {}, bedtime = bedtime) } }
        return { next -> composeRule.runOnIdle { state = next } }
    }

    private fun countText(text: String, substring: Boolean = false): Int =
        composeRule.onAllNodesWithText(text, substring = substring, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun goalDay_saysWhichGoalTheHighlightedActionServes_onceAndInsideItsOpenTarget() {
        val plan = listOf(activity("a", "Box breathing"), activity("b", "Easy walk"))
        val swap = showSwappable(readyWith(plan, GoalType.STRESS_RESILIENCE))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG)
            .assert(hasText(goalReason))
            .assert(hasContentDescription("First step. Box breathing. 10 min · Anytime. $goalReason"))
            .assertHeightIsAtLeast(86.dp)
        assertEquals(1, countText(goalReason))
        // The check stays its own 48dp target, named by the action alone.
        composeRule.onNode(hasContentDescription("Box breathing") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        // The reason follows the highlight to the next action.
        swap(readyWith(plan.map { if (it.id == "a") it.copy(status = ActivityStatus.DONE) else it }, GoalType.STRESS_RESILIENCE))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG)
            .assert(hasText("Easy walk")).assert(hasText(goalReason))
            .assert(hasContentDescription("Next up. Easy walk. 10 min · Anytime. $goalReason"))
        assertEquals(1, countText(goalReason))
    }

    @Test
    @Config(qualifiers = "w411dp-h2000dp")
    fun painDay_keepsThePainReason_afterItsGuidanceIsDone_andNeverOffersTheGoal() {
        val plan = listOf(painRow, activity("a", "Box breathing"))
        val swap = showSwappable(readyWith(plan, GoalType.STRESS_RESILIENCE))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG)
            .assert(hasText(painReason))
            .assert(hasContentDescription("Review today’s guidance. Gentle, pain-free movement only. $painReason"))
        assertEquals(0, countText("Part of your", substring = true))
        // Once on screen while "Why?" is closed. Opened, the plan's own conclusion begins the same way.
        assertEquals(1, countText(painReason, substring = true))
        composeRule.onNode(hasText(string(R.string.daybreak_today_why)) and hasClickAction()).performClick()
        composeRule.onNodeWithText("You flagged pain recently, so today stays gentle. Stop anything that hurts.").assertExists()
        assertEquals(2, countText(painReason, substring = true))
        // TalkBack hears the row's reason once, in the row.
        composeRule.onAllNodes(hasContentDescription(painReason, substring = true)).assertCountEquals(1)
        // Guidance done, the day is still adjusted ("Plan adjusted"): the next action keeps the pain reason.
        swap(readyWith(listOf(painRow.copy(status = ActivityStatus.DONE), plan[1]), GoalType.STRESS_RESILIENCE))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assert(hasText("Box breathing")).assert(hasText(painReason))
        assertEquals(0, countText("Part of your", substring = true))
    }

    @Test
    fun checkInDay_namesTheReadingOnly_aheadOfPainAndGoal_withNoCauseOrDiagnosis() {
        show(readyWith(listOf(checkInRow, painRow, activity("a", "Box breathing")), GoalType.STRESS_RESILIENCE))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG)
            .assert(hasText(checkInReason))
            .assert(hasContentDescription("Review today’s guidance. Check in with how you feel. $checkInReason"))
        assertEquals(0, countText(painReason, substring = true))
        assertEquals(0, countText("Part of your", substring = true))
        val said = composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        listOf("because", "diagnos", "illness", "sick", "symptom", "push").forEach {
            assertFalse("\"$it\" in: $said", said.contains(it, ignoreCase = true))
        }
    }

    @Test
    fun aCompletedCheckIn_keepsItsReasonOnlyWhileTodaysPlanCarriesIt() {
        val plan = listOf(checkInRow.copy(status = ActivityStatus.DONE), activity("a", "Box breathing"))
        val swap = showSwappable(readyWith(plan, GoalType.STRESS_RESILIENCE))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assert(hasText("Box breathing")).assert(hasText(checkInReason))
        // A completed row an earlier plan left behind says nothing about today's readings.
        swap(readyWith(plan, GoalType.STRESS_RESILIENCE).copy(planHasCheckIn = false))
        assertEquals(0, countText(checkInReason))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assert(hasText("Box breathing")).assert(hasText(goalReason))
    }

    /**
     * A re-plan can carry a check-in that the rows saved earlier the same day lack. The row then
     * follows the plan's own conclusion — the check-in line — and never offers the goal beside the session.
     */
    @Test
    fun aCheckInOnlyTodaysPlanCarries_namesTheReading_neverTheGoal() {
        val session = activity("s", "Strength session").copy(category = ActivityCategory.STRENGTH, intensity = Intensity.MODERATE)
        val seeded = readyWith(listOf(session), GoalType.FITNESS)
        val replanned = DailyPlan(today, "Today", ReadinessBand.BALANCED, listOf(checkInRow, session))
        val why = WhyTodayEngine.explain(null, seeded.verdict!!, replanned, emptyList(), seeded.sleptHours, seeded.sleepNeedHours)
        show(seeded.copy(planHasCheckIn = true, whyToday = why))
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG)
            .assert(hasText("Strength session")).assert(hasText(checkInReason))
            .assert(hasContentDescription(checkInReason, substring = true))
        assertEquals(0, countText("Part of your", substring = true))
        assertTrue(why.conclusion, why.conclusion.startsWith(checkInReason))
    }

    @Test
    fun noReason_withoutEvidenceForToday() {
        val breathing = listOf(activity("a", "Box breathing"))
        val goalDay = readyWith(breathing, GoalType.STRESS_RESILIENCE)
        val anchor = activity("anchor", "In bed by 10:40 PM").copy(
            category = ActivityCategory.SLEEP, ruleId = RuleIds.SLEEP_ANCHOR, intensity = Intensity.REST, bestTimeOfDay = TimeOfDay.EVENING,
        )
        val swap = showSwappable(goalDay)
        // The control: with evidence, the line is there.
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assert(hasText(goalReason))
        listOf(
            "no goal" to readyWith(breathing),
            "a weight goal" to readyWith(breathing, GoalType.WEIGHT_LOSS),
            "breathwork is not training" to readyWith(breathing, GoalType.FITNESS),
            "the bedtime anchor" to readyWith(listOf(anchor), GoalType.SLEEP_RECOVERY),
            "the bedtime anchor on a pain day" to readyWith(listOf(painRow.copy(status = ActivityStatus.DONE), anchor), GoalType.SLEEP_RECOVERY),
            "yesterday's state, still on screen" to goalDay.copy(contextEpochDay = today - 1),
            "no score for today yet" to goalDay.copy(verdict = MorningVerdict.Pending(PendingReason.NO_COMPLETED_CYCLE)),
        ).forEach { (case, state) ->
            swap(state)
            composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assertExists()
            listOf("Part of your", painReason, checkInReason).forEach { assertEquals("$case: $it", 0, countText(it, substring = true)) }
            assertEquals(case, 0, composeRule.onAllNodes(hasContentDescription("Part of your", substring = true)).fetchSemanticsNodes().size)
        }
    }

    @Test
    fun noReason_onceLightsOutHasPassed() {
        val now = LocalTime.now().let { it.hour * 60 + it.minute }
        val pastLightsOut = BedtimePlan(
            windDownMinute = Math.floorMod(now - 75, 24 * 60),
            lightsOutMinute = Math.floorMod(now - 30, 24 * 60),
            sleepHours = 8.0, debtHours = 0.0, needHours = 8.0,
        )
        showSwappable(readyWith(listOf(activity("a", "Box breathing")), GoalType.STRESS_RESILIENCE), bedtime = pastLightsOut)
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).assert(hasText("Box breathing"))
        assertEquals(0, countText(goalReason))
    }

    /** The other side of the gate: with tonight's bedtime still ahead, the reason stays with the action. */
    @Test
    fun reason_staysWithTheAction_untilLightsOut() {
        showSwappable(readyWith(listOf(activity("a", "Box breathing")), GoalType.STRESS_RESILIENCE), bedtime = tonightAhead())
        composeRule.onNodeWithTag(TODAY_PRIMARY_TAG)
            .assert(hasText("Box breathing")).assert(hasText(goalReason))
            .assert(hasContentDescription("First step. Box breathing. 10 min · Anytime. $goalReason"))
        assertEquals(1, countText(goalReason))
    }

    @Test
    @Config(qualifiers = "w320dp-h690dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Measure Inter with Android's text shaping and line breaks.
    fun narrowPhoneAtDoubleText_wrapsTheReasonInsideTheOpenTarget_clearOfTheCheck() {
        val state = readyWith(listOf(painRow, activity("a", "Box breathing")), GoalType.STRESS_RESILIENCE)
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                SpartanTheme { CheckInScreen(state, {}, {}, {}, {}, {}, {}) }
            }
        }
        scrollTo(hasTestTag(TODAY_PRIMARY_TAG))
        assertFits(painReason)
        val reason = composeRule.onNodeWithText(painReason, useUnmergedTree = true).fetchSemanticsNode()
        val row = composeRule.onNodeWithTag(TODAY_PRIMARY_TAG).fetchSemanticsNode().boundsInRoot
        val check = composeRule.onNodeWithContentDescription("Review today’s guidance")
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
        val text = reason.boundsInRoot
        assertTrue("$text inside $row", text.left >= row.left && text.right <= row.right && text.top >= row.top && text.bottom <= row.bottom)
        assertTrue("$text clear of $check", text.top >= check.bottom)
        composeRule.onAllNodes(hasContentDescription(painReason, substring = true)).assertCountEquals(1)
    }
}
