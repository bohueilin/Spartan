package com.spartan.ui

import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.isBuiltFor
import com.spartan.ui.screens.lastNightHours
import com.spartan.ui.screens.readingDay
import com.spartan.ui.screens.sleepGotVsNeeded
import com.spartan.ui.screens.strainTargetForReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Build 1 date matrix: a sleep comparison or a strain target belongs to the same recorded day as
 * the reading it sits beside. Tuesday 15 Dec 2026 is "today" throughout; every value is synthetic.
 */
class SignalContextTest {

    private val tue = LocalDate.of(2026, 12, 15)
    private val mon = tue.minusDays(1)
    private val wed = tue.plusDays(1)

    private fun perf(vararg days: Pair<LocalDate, Double>): Signal =
        SignalEngine.signal(MetricType.SLEEP_PERFORMANCE, days.mapIndexed { i, (d, v) -> MetricReading(MetricType.SLEEP_PERFORMANCE, v, d, id = i.toLong()) })!!

    private fun duration(day: LocalDate, hours: Double, id: Long = 0) = MetricReading(MetricType.SLEEP_DURATION, hours, day, id = id)

    private fun strain(day: LocalDate, value: Double = 12.0): Signal =
        SignalEngine.signal(MetricType.DAY_STRAIN, listOf(MetricReading(MetricType.DAY_STRAIN, value, day)))!!

    /** A cached last-night pair, stamped with the planning day the view model built it for. */
    private fun cached(day: LocalDate, slept: Double = 6.0, need: Double = 8.0, readings: List<MetricReading> = emptyList()) =
        MainUiState(readings = readings, sleptHours = slept, sleepNeedHours = need, contextEpochDay = day.toEpochDay())

    // --- A2 · adjacent nights never supply evidence for one another ---

    @Test
    fun a2_mondayScore_usesMondayDuration_andIgnoresBothTuesdaySources() {
        val state = cached(tue, readings = listOf(duration(mon, 7.0), duration(tue, 6.0)))
        assertEquals(7.0 to 8.75, sleepGotVsNeeded(perf(mon to 80.0), state, tue))
    }

    // --- A3 · today's own night ---

    @Test
    fun a3_tuesdayScore_estimatesFromTuesdayDuration_withoutACachedPair() {
        val state = MainUiState(readings = listOf(duration(tue, 6.0)))
        assertEquals(6.0 to 7.5, sleepGotVsNeeded(perf(tue to 80.0), state, tue))
    }

    @Test
    fun a3_aCompleteTuesdaySnapshot_winsOverTheEstimate() {
        val state = cached(tue, readings = listOf(duration(tue, 6.0)))
        assertEquals(6.0 to 8.0, sleepGotVsNeeded(perf(tue to 80.0), state, tue))
    }

    @Test
    fun a3_anIncompleteOrInvalidSnapshot_fallsBackToTheSameNightsEstimate() {
        val rows = listOf(duration(tue, 6.0))
        listOf(
            MainUiState(readings = rows, sleptHours = 6.0, contextEpochDay = tue.toEpochDay()),
            MainUiState(readings = rows, sleepNeedHours = 8.0, contextEpochDay = tue.toEpochDay()),
            cached(tue, slept = Double.NaN, readings = rows),
            cached(tue, need = Double.POSITIVE_INFINITY, readings = rows),
            cached(tue, slept = 0.0, readings = rows),
            // A snapshot pair with no planning day cannot be shown as today's.
            MainUiState(readings = rows, sleptHours = 6.0, sleepNeedHours = 8.0),
        ).forEach { state -> assertEquals(state.toString(), 6.0 to 7.5, sleepGotVsNeeded(perf(tue to 80.0), state, tue)) }
    }

    // --- A4 · cached context after midnight never becomes today's ---

    @Test
    fun a4_tuesdayScore_withMondaysCachedPair_andNoTuesdayDuration_hasNoComparison() {
        assertNull(sleepGotVsNeeded(perf(tue to 80.0), cached(mon), tue))
    }

    @Test
    fun a4_acrossARollover_theSameStateStopsVouchingForTheNight() {
        // Built on Monday for Monday's night; the screen stays open past midnight.
        val state = cached(mon)
        val monday = perf(mon to 80.0)
        assertEquals(6.0 to 8.0, sleepGotVsNeeded(monday, state, mon))
        assertNull(sleepGotVsNeeded(monday, state, tue))
        // Tuesday's score arrives before the view model rebuilds: still no borrowed pair.
        assertNull(sleepGotVsNeeded(perf(mon to 75.0, tue to 80.0), state, tue))
    }

    // --- A5 · incomplete dates, future rows and bad input establish nothing ---

    @Test
    fun a5_noDate_mismatchedDates_futureOnly_nonFinite_orNoDuration_giveNoComparison() {
        val tueDuration = MainUiState(readings = listOf(duration(tue, 6.0)))
        val undated = Signal(MetricType.SLEEP_PERFORMANCE, 80.0, listOf(80.0), null, null, SignalPosition.LEARNING)
        val mismatched = Signal(MetricType.SLEEP_PERFORMANCE, 80.0, listOf(70.0, 80.0), null, null, SignalPosition.LEARNING, listOf(tue))
        val future = Signal(MetricType.SLEEP_PERFORMANCE, 80.0, listOf(80.0), null, null, SignalPosition.LEARNING, listOf(wed))
        val nan = Signal(MetricType.SLEEP_PERFORMANCE, Double.NaN, listOf(Double.NaN), null, null, SignalPosition.LEARNING, listOf(tue))
        val infinite = Signal(MetricType.SLEEP_PERFORMANCE, Double.POSITIVE_INFINITY, listOf(Double.POSITIVE_INFINITY), null, null, SignalPosition.LEARNING, listOf(tue))
        listOf(undated, mismatched, future, nan, infinite).forEach { signal ->
            assertNull(signal.toString(), readingDay(signal, tue))
            assertNull(signal.toString(), sleepGotVsNeeded(signal, tueDuration, tue))
        }
        // Only a future (Wednesday) duration, a non-finite one, or none at all.
        val score = perf(tue to 80.0)
        assertNull(sleepGotVsNeeded(score, MainUiState(readings = listOf(duration(wed, 6.0))), tue))
        assertNull(sleepGotVsNeeded(score, MainUiState(readings = listOf(duration(tue, Double.NaN))), tue))
        assertNull(sleepGotVsNeeded(score, MainUiState(readings = listOf(MetricReading(MetricType.SLEEP_DURATION, null, tue))), tue))
        assertNull(sleepGotVsNeeded(score, MainUiState(), tue))
    }

    @Test
    fun a5_readingDay_isTheLatestReadingsOwnDay_neverTheReferenceDay() {
        assertEquals(mon, readingDay(perf(mon to 80.0), tue))
        assertEquals(tue, readingDay(perf(mon to 70.0, tue to 80.0), tue))
    }

    // --- A6 · duplicate imports follow the existing daily selection rule ---

    @Test
    fun a6_twoMondayDurations_useTheLatestValidId_inEitherOrder() {
        val first = duration(mon, 6.0, id = 1)
        val second = duration(mon, 7.0, id = 2)
        listOf(listOf(first, second), listOf(second, first)).forEach { rows ->
            assertEquals(7.0 to 8.75, sleepGotVsNeeded(perf(mon to 80.0), MainUiState(readings = rows), tue))
        }
        // A newer but unreadable row does not hide the valid one.
        val broken = duration(mon, Double.NaN, id = 3)
        assertEquals(7.0 to 8.75, sleepGotVsNeeded(perf(mon to 80.0), MainUiState(readings = listOf(first, second, broken)), tue))
    }

    // --- A7 · capped performance infers no need; genuine figures survive ---

    @Test
    fun a7_zeroOrFullPerformance_withoutAKnownNeed_infersNothing() {
        val rows = MainUiState(readings = listOf(duration(tue, 8.0)))
        assertNull(sleepGotVsNeeded(perf(tue to 0.0), rows, tue))
        assertNull(sleepGotVsNeeded(perf(tue to 100.0), rows, tue))
    }

    @Test
    fun a7_aKnownNeedAt100Percent_isStillShown() {
        assertEquals(8.0 to 8.0, sleepGotVsNeeded(perf(tue to 100.0), cached(tue, slept = 8.0, need = 8.0), tue))
    }

    // --- B · today's strain target stays with today's reading ---

    @Test
    fun b1_todaysStrain_withTodaysState_keepsTheTarget() {
        val state = MainUiState(strainTarget = StrainZone.HIGH, contextEpochDay = tue.toEpochDay())
        assertEquals(StrainZone.HIGH, strainTargetForReading(strain(tue), state, tue))
    }

    @Test
    fun b2_yesterdaysReading_orYesterdaysState_dropsTheTarget() {
        val todayState = MainUiState(strainTarget = StrainZone.HIGH, contextEpochDay = tue.toEpochDay())
        val yesterdayState = MainUiState(strainTarget = StrainZone.HIGH, contextEpochDay = mon.toEpochDay())
        assertNull(strainTargetForReading(strain(mon), todayState, tue))
        assertNull(strainTargetForReading(strain(tue), yesterdayState, tue))
        // A rollover with the screen open: Monday's reading and Monday's plan, now Tuesday.
        assertEquals(StrainZone.HIGH, strainTargetForReading(strain(mon), yesterdayState, mon))
        assertNull(strainTargetForReading(strain(mon), yesterdayState, tue))
    }

    @Test
    fun b3_absentMisalignedOrFutureDates_aMissingTarget_orAnotherMetric_dropTheTarget() {
        val state = MainUiState(strainTarget = StrainZone.HIGH, contextEpochDay = tue.toEpochDay())
        val undated = Signal(MetricType.DAY_STRAIN, 12.0, listOf(12.0), null, null, SignalPosition.LEARNING)
        val misaligned = Signal(MetricType.DAY_STRAIN, 12.0, listOf(10.0, 12.0), null, null, SignalPosition.LEARNING, listOf(tue))
        val future = Signal(MetricType.DAY_STRAIN, 12.0, listOf(12.0), null, null, SignalPosition.LEARNING, listOf(wed))
        listOf(undated, misaligned, future).forEach { assertNull(it.toString(), strainTargetForReading(it, state, tue)) }
        assertNull(strainTargetForReading(strain(tue), state.copy(strainTarget = null), tue))
        assertNull(strainTargetForReading(strain(tue), state.copy(contextEpochDay = null), tue))
        assertNull(strainTargetForReading(perf(tue to 80.0), state, tue))
    }

    // --- Today's "Last night" line: the state's own night, only while it is still today ---

    @Test
    fun lastNight_isTheStatesPair_onlyOnTheDayItWasBuiltFor() {
        assertEquals(6.0 to 8.0, lastNightHours(cached(tue), tue))
        // Built on Monday, read on Tuesday: Monday's night is not "last night" any more.
        assertEquals(null to null, lastNightHours(cached(mon), tue))
        assertEquals(null to null, lastNightHours(MainUiState(sleptHours = 6.0, sleepNeedHours = 8.0), tue))
        // A known slept figure with no need keeps the slept figure, as before.
        assertEquals(6.0 to null, lastNightHours(MainUiState(sleptHours = 6.0, contextEpochDay = tue.toEpochDay()), tue))
    }

    /** The one day check behind every context here and Today's reason line: the state's own day, never another. */
    @Test
    fun theState_isBuiltForItsOwnDay_only() {
        assertTrue(cached(tue).isBuiltFor(tue))
        assertFalse(cached(mon).isBuiltFor(tue))
        assertFalse(cached(tue).isBuiltFor(wed))
        assertFalse(MainUiState().isBuiltFor(tue))
    }
}
