package com.spartan.data

import com.spartan.data.calendar.CalendarResponseMapper
import com.spartan.data.calendar.FreeBusyCalendar
import com.spartan.data.calendar.FreeBusyPeriod
import com.spartan.data.calendar.FreeBusyResponse
import com.spartan.data.whoop.WhoopCycleRecord
import com.spartan.data.whoop.WhoopCycleScore
import com.spartan.data.whoop.WhoopRecoveryRecord
import com.spartan.data.whoop.WhoopRecoveryScore
import com.spartan.data.whoop.WhoopResponseMapper
import com.spartan.data.whoop.WhoopSleepNeeded
import com.spartan.data.whoop.WhoopSleepRecord
import com.spartan.data.whoop.WhoopSleepScore
import com.spartan.data.whoop.WhoopStageSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class Phase2MapperTest {

    private val mapper = WhoopResponseMapper(ZoneId.of("UTC"))

    @Test
    fun whoopResponseMapper_joinsRecoverySleepCycleByDay() {
        val recovery = listOf(
            WhoopRecoveryRecord(
                createdAt = "2024-01-02T06:00:00Z", scoreState = "SCORED",
                score = WhoopRecoveryScore(recoveryScore = 44.0, restingHeartRate = 60.0, hrvRmssdMilli = 45.0),
            ),
        )
        val sleep = listOf(
            WhoopSleepRecord(
                start = "2024-01-01T23:00:00Z", end = "2024-01-02T06:30:00Z", nap = false, scoreState = "SCORED",
                score = WhoopSleepScore(
                    sleepPerformancePercentage = 80.0, respiratoryRate = 15.0,
                    stageSummary = WhoopStageSummary(totalInBedMilli = 28_800_000, totalAwakeMilli = 1_800_000),
                    sleepNeeded = WhoopSleepNeeded(needFromSleepDebtMilli = 3_600_000),
                ),
            ),
        )
        val cycle = listOf(
            WhoopCycleRecord(
                start = "2024-01-02T00:00:00Z", scoreState = "SCORED",
                score = WhoopCycleScore(strain = 12.5, kilojoule = 8368.0),
            ),
        )

        val snaps = mapper.toSnapshots(recovery, sleep, cycle)
        assertEquals(1, snaps.size)
        val s = snaps.single()
        assertEquals(LocalDate.of(2024, 1, 2).toEpochDay(), s.dateEpochDay)
        assertEquals(44, s.recoveryScore)
        assertEquals(45.0, s.hrvMs!!, 0.001)
        assertEquals(60.0, s.restingHeartRate!!, 0.001)
        assertEquals(80, s.sleepPerformance)
        assertEquals(7.5, s.sleepDurationHours!!, 0.001)   // (8h in bed - 0.5h awake)
        assertEquals(1.0, s.sleepDebtHours!!, 0.001)
        assertEquals(15.0, s.respiratoryRate!!, 0.001)
        assertEquals(12.5, s.dayStrain!!, 0.001)
        assertEquals(2000.0, s.energyKcal!!, 1.0)          // 8368 kJ * 0.239006
        assertFalse(s.isMock)
    }

    @Test
    fun missingInvalidAndExplicitZeroReadingsAreDistinct() {
        val time = "2024-01-02T06:00:00Z"
        val snapshot = mapper.toSnapshots(
            recovery = listOf(WhoopRecoveryRecord(time, score = WhoopRecoveryScore(Double.NaN, Double.POSITIVE_INFINITY, -1.0))),
            sleep = listOf(
                WhoopSleepRecord(
                    end = time,
                    score = WhoopSleepScore(
                        sleepPerformancePercentage = 101.0,
                        respiratoryRate = Double.NEGATIVE_INFINITY,
                        stageSummary = WhoopStageSummary(totalInBedMilli = 27_000_000),
                        sleepNeeded = WhoopSleepNeeded(needFromSleepDebtMilli = 0),
                    ),
                ),
            ),
            cycle = listOf(WhoopCycleRecord(start = time, score = WhoopCycleScore(strain = 0.0, kilojoule = Double.NaN))),
        ).single()
        assertNull(snapshot.recoveryScore)
        assertNull(snapshot.restingHeartRate)
        assertNull(snapshot.hrvMs)
        assertNull(snapshot.sleepPerformance)
        assertNull(snapshot.sleepDurationHours)
        assertNull(snapshot.respiratoryRate)
        assertNull(snapshot.energyKcal)
        assertEquals(0.0, snapshot.dayStrain!!, 0.0)
        assertEquals(0.0, snapshot.sleepDebtHours!!, 0.0)
    }

    @Test
    fun impossibleStageTotalsDoNotCreateZeroHoursOrOverflow() {
        val bad = listOf(
            WhoopStageSummary(null, 0),
            WhoopStageSummary(10_000, 20_000),
            WhoopStageSummary(-1, 0),
            WhoopStageSummary(10_000, Long.MIN_VALUE),
        )
        for (summary in bad) {
            val sleep = WhoopSleepRecord(
                end = "2024-01-02T06:00:00Z",
                score = WhoopSleepScore(sleepPerformancePercentage = 79.0, stageSummary = summary),
            )
            assertNull(mapper.toSnapshots(emptyList(), listOf(sleep), emptyList()).single().sleepDurationHours)
        }
    }

    @Test
    fun emptyAndUnscoredRecordsCannotManufactureADay() {
        val time = "2024-01-02T06:00:00Z"
        val snapshots = mapper.toSnapshots(
            recovery = listOf(
                WhoopRecoveryRecord(time, "PENDING", WhoopRecoveryScore(recoveryScore = 0.0)),
                WhoopRecoveryRecord(time, score = WhoopRecoveryScore(recoveryScore = -1.0)),
            ),
            sleep = listOf(
                WhoopSleepRecord(end = time, score = WhoopSleepScore()),
                WhoopSleepRecord(end = time, scoreState = "UNSCORABLE", score = WhoopSleepScore(80.0)),
            ),
            cycle = listOf(
                WhoopCycleRecord(start = time, score = WhoopCycleScore()),
                WhoopCycleRecord(start = time, scoreState = "PENDING", score = WhoopCycleScore(strain = 0.0)),
            ),
        )
        assertTrue(snapshots.isEmpty())
    }

    @Test
    fun repeatedDaysPreferScoredMeasurementsAndFillOnlyTheirMissingFields() {
        val time = "2024-01-02T06:00:00Z"
        val scored = WhoopRecoveryRecord(time, "SCORED", WhoopRecoveryScore(recoveryScore = 74.0, restingHeartRate = 55.0))
        val partial = WhoopRecoveryRecord(time, score = WhoopRecoveryScore(recoveryScore = 42.0, hrvRmssdMilli = 45.0))
        val pending = WhoopRecoveryRecord(time, "PENDING", WhoopRecoveryScore(recoveryScore = 0.0))
        for (records in listOf(listOf(scored, partial, pending), listOf(pending, partial, scored))) {
            val snapshot = mapper.toSnapshots(records, emptyList(), emptyList()).single()
            assertEquals(74, snapshot.recoveryScore)
            assertEquals(55.0, snapshot.restingHeartRate!!, 0.0)
            assertEquals(45.0, snapshot.hrvMs!!, 0.0)
        }
    }

    @Test
    fun calendarResponseMapper_parsesBusyPeriodsToTimeWindows() {
        val response = FreeBusyResponse(
            calendars = mapOf(
                "primary" to FreeBusyCalendar(
                    busy = listOf(FreeBusyPeriod(start = "2024-01-02T09:00:00Z", end = "2024-01-02T10:00:00Z")),
                ),
            ),
        )
        val windows = CalendarResponseMapper.toBusyWindows(response)
        assertEquals(1, windows.size)
        val expectedStart = Instant.parse("2024-01-02T09:00:00Z").epochSecond / 60
        assertEquals(expectedStart, windows.single().startEpochMinute)
        assertEquals(60L, windows.single().durationMinutes)
    }
}
