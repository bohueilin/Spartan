package com.spartan.ui.screens

import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SleepNeed
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.model.MetricType
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Context beside a coached number belongs to the night or day that number was recorded for. These
 * pure checks keep an adjacent day's duration, a cached snapshot or a plan's target from being
 * shown next to a reading they do not describe. [today] is the screen's calendar day.
 */

/**
 * The day [signal]'s latest reading was recorded: its last date, when there is one date per value,
 * the latest value is finite and is the last one, and that day is not after [today]. Null otherwise.
 */
internal fun readingDay(signal: Signal, today: LocalDate): LocalDate? {
    if (signal.dates.isEmpty() || signal.dates.size != signal.history.size) return null
    val last = signal.history.last()
    if (!last.isFinite() || last != signal.latest) return null
    return signal.dates.last().takeIf { it <= today }
}

/**
 * Hours slept and hours needed for the night [performance] was recorded for. The view model's
 * snapshot pair is used only when that night is [today]'s and the state was built for [today];
 * otherwise the valid sleep-duration readings dated that same night (newest id wins, as in
 * [SignalEngine.signal]) with the need estimated from this performance. Null when either is
 * unknown — never another night's figures and never a fixed duration.
 */
internal fun sleepGotVsNeeded(performance: Signal, state: MainUiState, today: LocalDate): Pair<Double, Double>? {
    val night = readingDay(performance, today) ?: return null
    if (night == today && state.isBuiltFor(today)) {
        val slept = state.sleptHours
        val need = state.sleepNeedHours
        if (slept != null && need != null && slept.isPositiveFinite() && need.isPositiveFinite()) return slept to need
    }
    val sameNight = state.readings.filter {
        it.type == MetricType.SLEEP_DURATION && it.recordedAt == night && it.value?.isPositiveFinite() == true
    }
    val logged = SignalEngine.signal(MetricType.SLEEP_DURATION, sameNight)?.latest ?: return null
    val estimated = SleepNeed.neededHours(logged, performance.latest.roundToInt()) ?: return null
    return logged to estimated
}

/**
 * Today's plan target beside a Day Strain reading, only when that reading is [today]'s and the
 * state that carries the target was built for [today]. The reading's own zone is not affected.
 */
internal fun strainTargetForReading(signal: Signal, state: MainUiState, today: LocalDate): StrainZone? =
    state.strainTarget?.takeIf {
        signal.metric == MetricType.DAY_STRAIN &&
            readingDay(signal, today) == today &&
            state.isBuiltFor(today)
    }

/**
 * Today's "Last night" figures — hours slept and hours needed — only while the state is still
 * [today]'s. Past midnight, before the view model rebuilds, they describe an older night: both null.
 */
internal fun lastNightHours(state: MainUiState, today: LocalDate): Pair<Double?, Double?> =
    if (state.isBuiltFor(today)) state.sleptHours to state.sleepNeedHours else null to null

/**
 * Whether the state's day context ([MainUiState.contextEpochDay]: last night's hours, today's strain
 * target and whether today's plan carries a check-in) was built for [today]. Past midnight, before
 * the view model rebuilds, it is still the previous day's.
 */
internal fun MainUiState.isBuiltFor(today: LocalDate): Boolean = contextEpochDay == today.toEpochDay()

private fun Double.isPositiveFinite(): Boolean = isFinite() && this > 0.0
