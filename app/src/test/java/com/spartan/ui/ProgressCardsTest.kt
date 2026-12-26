package com.spartan.ui

import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.domain.engine.Goal
import com.spartan.domain.engine.GoalEngine
import com.spartan.domain.engine.GoalProgress
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.screens.GoalRingFace
import com.spartan.ui.screens.WeekMean
import com.spartan.ui.screens.calmerThemeBodyRes
import com.spartan.ui.screens.goalHeroNote
import com.spartan.ui.screens.goalRingBeside
import com.spartan.ui.screens.goalRingFace
import com.spartan.ui.screens.goalRingFraction
import com.spartan.ui.screens.goalRingSize
import com.spartan.ui.screens.weekMean
import com.spartan.ui.screens.weeklyRingCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Progress's own logic: the goal ring states the real, uncapped session count (and never a big 0)
 * and draws nothing before there is something to show, and the line beside it never repeats that
 * count; a week's average reads only that week; and the calmer theme's subtitle on You only
 * promises what still applies when wallpaper colours win.
 */
class ProgressCardsTest {

    private val today = 20_000L

    /** Data through Fri Oct 23; today is Sun Oct 25, so the week is Oct 19–25 (spec §1). */
    private val oct25 = LocalDate.of(2026, 10, 25)

    private fun goal(type: GoalType, target: Double) = Goal(
        id = "g", type = type, targetValue = target, baselineValue = null,
        startEpochDay = today - 7, targetEpochDay = today + 21,
    )

    private fun progress(sessions: Int?, fraction: Double = 1.0) = GoalProgress(
        fraction = fraction, timeFraction = 0.25, onTrack = true, summary = "", sessionsThisWeek = sessions,
    )

    /** A daily signal whose readings end Fri Oct 23, one a day. */
    private fun signal(metric: MetricType, vararg values: Double): Signal {
        val dates = values.indices.map { LocalDate.of(2026, 10, 23).minusDays((values.size - 1 - it).toLong()) }
        return Signal(metric, values.last(), values.toList(), null, null, SignalPosition.LEARNING, dates)
    }

    // --- Goal ring ---

    @Test
    fun weeklyRing_statesTheRealCount_evenAboveTheTarget() {
        // The ring itself is full (fraction capped at 1.0); the words still say 7, not 5.
        assertEquals(7 to 5, weeklyRingCount(goal(GoalType.FITNESS, 5.0), progress(7)))
        assertEquals(2 to 3, weeklyRingCount(goal(GoalType.STRESS_RESILIENCE, 3.0), progress(2)))
    }

    @Test
    fun weeklyRing_followsTheEngine_forEveryHabitGoal() {
        val fitness = goal(GoalType.FITNESS, 3.0)
        assertEquals(5 to 3, weeklyRingCount(fitness, GoalEngine.progress(fitness, emptyList(), today, trainingSessionsThisWeek = 5)))
        val calm = goal(GoalType.STRESS_RESILIENCE, 4.0)
        assertEquals(1 to 4, weeklyRingCount(calm, GoalEngine.progress(calm, emptyList(), today, breathworkThisWeek = 1)))
        val recovery = goal(GoalType.RECOVERY, 2.0)
        assertEquals(0 to 2, weeklyRingCount(recovery, GoalEngine.progress(recovery, emptyList(), today)))
    }

    @Test
    fun weeklyRing_isOnlyForGoalsCountedInSessions() {
        val weight = goal(GoalType.WEIGHT_LOSS, 6.0)
        assertNull(weeklyRingCount(weight, GoalEngine.progress(weight, emptyList(), today)))
        assertNull(weeklyRingCount(goal(GoalType.SLEEP_RECOVERY, 5.0), progress(null)))
    }

    @Test
    fun weeklyRing_guardsACorruptTarget() {
        assertNull(weeklyRingCount(goal(GoalType.FITNESS, Double.NaN), progress(2)))
        assertNull(weeklyRingCount(goal(GoalType.FITNESS, Double.POSITIVE_INFINITY), progress(2)))
        // A zero target reads as one session, as the engine scores it.
        assertEquals(2 to 1, weeklyRingCount(goal(GoalType.FITNESS, 0.0), progress(2)))
    }

    @Test
    fun ringFace_countsSessions_andShowsWhatIsToGo_insteadOfABigZero() {
        assertEquals(GoalRingFace.Count(2, 3), goalRingFace(goal(GoalType.FITNESS, 3.0), progress(2, 0.67)))
        assertEquals(GoalRingFace.ToGo(3), goalRingFace(goal(GoalType.FITNESS, 3.0), progress(0, 0.0)))
        // Outcome goals: the engine's real share, uncapped in words, and nothing until there is some.
        assertEquals(GoalRingFace.Percent(50), goalRingFace(goal(GoalType.WEIGHT_LOSS, 6.0), progress(null, 0.5)))
        assertEquals(GoalRingFace.Percent(120), goalRingFace(goal(GoalType.WEIGHT_LOSS, 6.0), progress(null, 1.2)))
        assertNull(goalRingFace(goal(GoalType.WEIGHT_LOSS, 6.0), progress(null, 0.0)))
        assertNull(goalRingFace(goal(GoalType.WEIGHT_LOSS, 6.0), progress(null, Double.NaN)))
    }

    @Test
    fun ringFraction_isTheEnginesValue_clamped() {
        assertEquals(0.5f, goalRingFraction(progress(null, 0.5)), 0f)
        assertEquals(1f, goalRingFraction(progress(null, 1.2)), 0f)
        assertEquals(0f, goalRingFraction(progress(null, Double.NaN)), 0f)
    }

    @Test
    fun ring_growsWithText_andStacksUnderTheWordsWhenTheyWouldSqueeze() {
        assertEquals(84.dp, goalRingSize(1f))
        assertEquals(168.dp, goalRingSize(2f))
        assertEquals(168.dp, goalRingSize(3f))
        // A 320dp phone leaves the card 240dp: beside at 100%, stacked at 200%.
        assertTrue(goalRingBeside(240.dp, 1f))
        assertFalse(goalRingBeside(240.dp, 2f))
        assertTrue(goalRingBeside(520.dp, 1.5f))
    }

    // --- A week's average ---

    @Test
    fun weekMean_averagesOnlyTheLastSevenDays() {
        // Oct 17–23; the week Oct 19–25 holds the last five readings (81 on Tue Oct 20).
        val recovery = signal(MetricType.RECOVERY_SCORE, 40.0, 40.0, 61.0, 81.0, 59.0, 63.0, 64.0)
        assertEquals(WeekMean(66, 5), weekMean(recovery, oct25))
        // Without dates it falls back to the last seven readings.
        assertEquals(WeekMean(58, 7), weekMean(recovery.copy(dates = emptyList()), oct25))
        // A week with no readings has no mean, rather than reaching back.
        assertNull(weekMean(recovery, oct25.plusDays(14)))
        assertNull(weekMean(null, oct25))
    }

    // --- The line beside the ring ---

    @Test
    fun heroNote_aHabitGoalAddsOnlyItsContext_neverTheCountAgain() {
        val fitness = Goal("g", GoalType.FITNESS, targetValue = 3.0, baselineValue = 62.0, startEpochDay = today - 7, targetEpochDay = today + 21)
        val restingHr = (0..6).map { MetricReading(MetricType.RESTING_HEART_RATE, 60.5, LocalDate.ofEpochDay(today - it)) }

        val withContext = GoalEngine.progress(fitness, restingHr, today, trainingSessionsThisWeek = 2)
        // The engine's summary is unchanged (You still shows it); the context is also exposed alone.
        assertEquals("2 of 3 training sessions this week · resting HR down 1.5 bpm since your goal started", withContext.summary)
        assertEquals("resting HR down 1.5 bpm since your goal started", withContext.contextNote)
        assertEquals("Resting HR down 1.5 bpm since your goal started", goalHeroNote(withContext))

        // Before the first session and without readings: no line at all, never "0 of 3" under the ring.
        val zero = GoalEngine.progress(fitness, emptyList(), today)
        assertEquals("0 of 3 training sessions this week", zero.summary)
        assertNull(zero.contextNote)
        assertNull(goalHeroNote(zero))

        // An outcome goal has no ring count, so it keeps the engine's summary.
        val weight = Goal("w", GoalType.WEIGHT_LOSS, targetValue = 6.0, baselineValue = 80.0, startEpochDay = today - 7, targetEpochDay = today + 21)
        val outcome = GoalEngine.progress(weight, listOf(MetricReading(MetricType.WEIGHT, 79.0, LocalDate.ofEpochDay(today))), today)
        assertNull(outcome.contextNote)
        assertEquals(outcome.summary, goalHeroNote(outcome))
    }

    // --- You → Display ---

    @Test
    fun calmerThemeSubtitle_dropsTheColourPromise_whenWallpaperColoursWin() {
        assertEquals(R.string.more_calmer_theme_body_wallpaper, calmerThemeBodyRes(wallpaperAvailable = true, wallpaperColours = true))
        assertEquals(R.string.more_calmer_theme_body, calmerThemeBodyRes(wallpaperAvailable = true, wallpaperColours = false))
        // Below Android 12 a stored "on" does nothing, so the calmer colours still apply.
        assertEquals(R.string.more_calmer_theme_body, calmerThemeBodyRes(wallpaperAvailable = false, wallpaperColours = true))
        assertEquals(R.string.more_calmer_theme_body, calmerThemeBodyRes(wallpaperAvailable = false, wallpaperColours = false))
    }
}
