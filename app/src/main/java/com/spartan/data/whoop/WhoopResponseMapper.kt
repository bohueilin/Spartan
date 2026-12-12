package com.spartan.data.whoop

import com.spartan.domain.model.WhoopSnapshot
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * Pure normalization from WHOOP API DTOs to per-day [WhoopSnapshot]s. Recovery, sleep, and cycle
 * records are each keyed by their local date and joined; WHOOP's own sleep need rides on the main
 * sleep. Kept free of Android/Retrofit types so it is fully unit-testable — this is the single
 * boundary where WHOOP's shape becomes Spartan's model.
 */
class WhoopResponseMapper(private val zone: ZoneId = ZoneId.systemDefault()) {

    fun toSnapshots(
        recovery: List<WhoopRecoveryRecord>,
        sleep: List<WhoopSleepRecord>,
        cycle: List<WhoopCycleRecord>,
    ): List<WhoopSnapshot> {
        val byDay = sortedMapOf<Long, Builder>()
        fun at(day: Long) = byDay.getOrPut(day) { Builder(day) }

        recovery.ordered(WhoopRecoveryRecord::scoreState, WhoopRecoveryRecord::createdAt).forEach { r ->
            val day = local(r.createdAt)?.toLocalDate()?.toEpochDay() ?: return@forEach
            val s = r.score ?: return@forEach
            val recovery = s.recoveryScore.percent()
            val hrv = s.hrvRmssdMilli.measurement()
            val rhr = s.restingHeartRate.measurement()
            if (recovery == null && hrv == null && rhr == null) return@forEach
            at(day).apply {
                recoveryScore = recoveryScore ?: recovery
                hrvMs = hrvMs ?: hrv
                restingHeartRate = restingHeartRate ?: rhr
            }
        }
        sleep.filterNot { it.nap }.ordered(
            WhoopSleepRecord::scoreState,
            { it.end ?: it.start },
            { it.score?.stageSummary.asleepMillis() },
        ).forEach { sl ->
            val wake = local(sl.end)
            val bed = local(sl.start)
            val day = (wake ?: bed?.takeIf { sl.end == null })?.toLocalDate()?.toEpochDay() ?: return@forEach
            val s = sl.score ?: return@forEach
            val performance = s.sleepPerformancePercentage.percent()
            val rate = s.respiratoryRate.measurement()
            val duration = s.stageSummary.asleepMillis()
            val debt = s.sleepNeeded?.needFromSleepDebtMilli?.takeIf { it >= 0 }
            val need = s.sleepNeeded?.let(::totalNeedMilli)
            if (performance == null && rate == null && duration == null && debt == null && need == null) return@forEach

            // Match the CSV path's main-sleep rule. A duplicate of that same sleep can supply
            // missing fields, but a different session cannot replace its bed or wake time.
            val window = bed to wake
            val target = at(day)
            if (target.sleepWindow != null && target.sleepWindow != window) return@forEach
            target.apply {
                sleepWindow = window
                sleepPerformance = sleepPerformance ?: performance
                respiratoryRate = respiratoryRate ?: rate
                sleepDurationHours = sleepDurationHours ?: duration?.div(3_600_000.0)
                sleepDebtHours = sleepDebtHours ?: debt?.div(3_600_000.0)
                sleepNeedHours = sleepNeedHours ?: need?.div(3_600_000.0)
                bedMinuteOfDay = bed?.minuteOfDay()
                wakeMinuteOfDay = wake?.minuteOfDay()
            }
        }
        cycle.ordered(WhoopCycleRecord::scoreState, { it.end ?: it.start }).forEach { c ->
            val day = local(c.start)?.toLocalDate()?.toEpochDay() ?: return@forEach
            val s = c.score ?: return@forEach
            val strain = s.strain.measurement()
            val energy = s.kilojoule.measurement()
            if (strain == null && energy == null) return@forEach
            at(day).apply {
                dayStrain = dayStrain ?: strain
                energyKcal = energyKcal ?: energy?.times(KJ_TO_KCAL)
            }
        }
        return byDay.values.map { it.build() }
    }

    /**
     * Do not rely on response page order. Prefer an explicitly scored record, then the longest
     * main sleep where relevant, then the most recent timestamp. Equal records keep page order.
     * Missing score_state is supported by existing fixtures, but an explicit non-scored state
     * must never turn a placeholder number into a measurement.
     */
    private fun <T> List<T>.ordered(
        state: (T) -> String?,
        timestamp: (T) -> String?,
        duration: (T) -> Long? = { null },
    ): List<T> = filter { state(it) == null || state(it).equals("SCORED", ignoreCase = true) }
        .sortedWith(
            compareByDescending<T> { state(it) != null }
                .thenByDescending(duration)
                .thenByDescending { local(timestamp(it)) },
        )

    private fun Double?.measurement(): Double? = this?.takeIf { it.isFinite() && it >= 0.0 }

    private fun Double?.percent(): Int? = measurement()?.takeIf { it <= 100.0 }?.toInt()

    private fun WhoopStageSummary?.asleepMillis(): Long? {
        val inBed = this?.totalInBedMilli ?: return null
        val awake = totalAwakeMilli?.takeIf { it in 0L..inBed } ?: return null
        return inBed - awake
    }

    /**
     * The night's whole need: baseline + debt + recent strain, less the recent-nap credit. WHOOP
     * reports that credit as a reduction (negative in its own docs' example), so its size is taken
     * off whichever sign it arrives with. Null without a baseline: the add-ons alone are no need.
     */
    private fun totalNeedMilli(need: WhoopSleepNeeded): Long? {
        val baseline = need.baselineMilli?.takeIf { it > 0 } ?: return null
        val debt = need.needFromSleepDebtMilli ?: 0L
        val strain = need.needFromRecentStrainMilli ?: 0L
        val nap = need.needFromRecentNapMilli ?: 0L
        if (debt < 0 || strain < 0 || nap == Long.MIN_VALUE) return null
        if (debt > Long.MAX_VALUE - baseline || strain > Long.MAX_VALUE - baseline - debt) return null
        return (baseline + debt + strain - abs(nap)).takeIf { it > 0 }
    }

    private fun local(iso: String?): ZonedDateTime? = try {
        iso?.let { Instant.parse(it).atZone(zone) }
    } catch (_: DateTimeException) {
        null
    }

    private fun ZonedDateTime.minuteOfDay(): Int = hour * 60 + minute

    private class Builder(val day: Long) {
        var sleepWindow: Pair<ZonedDateTime?, ZonedDateTime?>? = null
        var recoveryScore: Int? = null
        var hrvMs: Double? = null
        var restingHeartRate: Double? = null
        var sleepPerformance: Int? = null
        var sleepDurationHours: Double? = null
        var sleepDebtHours: Double? = null
        var respiratoryRate: Double? = null
        var dayStrain: Double? = null
        var energyKcal: Double? = null
        var bedMinuteOfDay: Int? = null
        var wakeMinuteOfDay: Int? = null
        var sleepNeedHours: Double? = null

        fun build() = WhoopSnapshot(
            dateEpochDay = day,
            recoveryScore = recoveryScore,
            hrvMs = hrvMs,
            restingHeartRate = restingHeartRate,
            sleepPerformance = sleepPerformance,
            sleepDurationHours = sleepDurationHours?.let { round1(it) },
            sleepDebtHours = sleepDebtHours?.let { round1(it) },
            respiratoryRate = respiratoryRate,
            dayStrain = dayStrain,
            energyKcal = energyKcal?.let { kotlin.math.round(it) },
            bedMinuteOfDay = bedMinuteOfDay,
            wakeMinuteOfDay = wakeMinuteOfDay,
            isMock = false,
            // Two decimals, like the CSV path: minute-level precision for "8h 10m".
            sleepNeedHours = sleepNeedHours?.let { kotlin.math.round(it * 100.0) / 100.0 },
        )
    }

    companion object {
        const val KJ_TO_KCAL = 0.239006
        private fun round1(v: Double) = kotlin.math.round(v * 10.0) / 10.0
    }
}
