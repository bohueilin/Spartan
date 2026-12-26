package com.spartan.ui

import com.spartan.data.export.LocalExportFormatter
import com.spartan.data.local.DailyReflectionEntity
import com.spartan.data.local.GoalEntity
import com.spartan.data.local.MetricEntryEntity
import com.spartan.data.local.PlanWorkoutOverrideEntity
import com.spartan.data.local.PressureWindowEntity
import com.spartan.data.local.ReminderEntity
import com.spartan.data.local.TargetEntity
import com.spartan.data.local.UserProfileEntity
import com.spartan.data.local.WorkoutSessionEntity
import com.spartan.domain.engine.GoalStatus
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.WorkoutType
import com.spartan.ui.screens.ExportedKind
import com.spartan.ui.screens.exportContents
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/** The summary on Privacy is counted from the exported file itself, so it can never leave anything out. */
class ExportContentsTest {
    private val day = LocalDate.of(2026, 12, 24)

    private fun reading(type: MetricType, daysAgo: Long, note: String = "", value: Double? = 1.0) =
        MetricEntryEntity(type = type, value = value, unit = type.unit, note = note, recordedAtEpochDay = day.minusDays(daysAgo).toEpochDay())

    /** One of everything the app can save. */
    private fun everything(
        metrics: List<MetricEntryEntity> = MetricType.entries.map { reading(it, 1) },
        reflections: List<DailyReflectionEntity> = listOf(DailyReflectionEntity(day.toEpochDay(), "OKAY", "Fine")),
        window: String = "Standup",
    ) = LocalExportFormatter.format(
        profile = UserProfileEntity(displayName = "Ada, Local"),
        metrics = metrics,
        targets = listOf(TargetEntity(metricType = MetricType.HDL_C, minValue = 50.0)),
        workouts = listOf(WorkoutSessionEntity(type = WorkoutType.ZONE_2, plannedMinutes = 30, completedMinutes = 30, rpe = 5, painFlag = false, completedAtEpochDay = day.toEpochDay())),
        planOverrides = listOf(PlanWorkoutOverrideEntity("MONDAY", 20)),
        reminders = listOf(ReminderEntity("logging", "Log", "A minute, no more", 20, 30, true)),
        goals = listOf(GoalEntity(id = "g", type = GoalType.FITNESS, targetValue = 3.0, baselineValue = null, startEpochDay = 1, targetEpochDay = 9, status = GoalStatus.PAUSED)),
        pressureWindows = listOf(PressureWindowEntity(id = "w", daysOfWeekMask = 10, startMinuteOfDay = 660, endMinuteOfDay = 720, label = window)),
        planConstraints = PlanConstraints(minutesPerDay = 30, limitsNote = "left knee, no jumping"),
        reflections = reflections,
        lastGoalReviewDay = day.toEpochDay(),
    )

    private fun counts(export: String) = exportContents(export).associate { (it.kind to it.sample) to it.count }

    @Test
    fun everythingInTheFileIsNamed() {
        val export = everything()

        assertEquals(ExportedKind.entries.toSet(), exportContents(export).map { it.kind }.toSet())
        // A section the page has no word for would be left out in silence.
        val sections = export.lines().filter { it.startsWith("[") }.map { it.trim('[', ']') }.toSet()
        assertEquals(sections - "Metrics", ExportedKind.entries.mapNotNull { it.section }.toSet())
    }

    @Test
    fun eachKindIsCounted_withTheDaysItCovers() {
        val contents = exportContents(
            everything(
                metrics = listOf(
                    reading(MetricType.RECOVERY_SCORE, 34), reading(MetricType.HRV_RMSSD, 0), reading(MetricType.SYSTOLIC_BP, 3),
                    reading(MetricType.DIASTOLIC_BP, 3), reading(MetricType.APOB, 12, value = null),
                ),
            ),
        ).associateBy { it.kind }

        assertEquals(2, contents.getValue(ExportedKind.READING).count)
        assertEquals(day.minusDays(34)..day, contents.getValue(ExportedKind.READING).days)
        assertEquals(2, contents.getValue(ExportedKind.BLOOD_PRESSURE).count)
        assertEquals(day.minusDays(3)..day.minusDays(3), contents.getValue(ExportedKind.BLOOD_PRESSURE).days)
        assertEquals(1, contents.getValue(ExportedKind.LAB).count)
        assertEquals(day..day, contents.getValue(ExportedKind.WORKOUT).days)
        assertEquals(day..day, contents.getValue(ExportedKind.REFLECTION).days)
        assertEquals(day..day, contents.getValue(ExportedKind.CHECK_IN).days)
        assertEquals(null, contents.getValue(ExportedKind.REMINDER).days)
    }

    @Test
    fun sampleReadingsAreCountedApartFromTheirOwn() {
        val counts = counts(
            everything(
                metrics = listOf(
                    reading(MetricType.RECOVERY_SCORE, 1, "WHOOP (sample)"), reading(MetricType.RECOVERY_SCORE, 2, "WHOOP"),
                    reading(MetricType.HRV_RMSSD, 2, "WHOOP"), reading(MetricType.WEIGHT, 1, "Seed demo data"),
                ),
            ),
        )

        assertEquals(1, counts[ExportedKind.READING to true])
        assertEquals(2, counts[ExportedKind.READING to false])
        assertEquals(1, counts[ExportedKind.BODY to true])
        assertEquals(null, counts[ExportedKind.BODY to false])
    }

    /** A section or a kind of reading this page has not met yet is still counted. */
    @Test
    fun whatHasNoNameYet_isStillCounted() {
        val counts = counts("[Metrics]\nid,recordedDate,type,value,unit,note,createdAtMillis\n1,2026-12-24,NEW_THING,1.0,,,5\n\n[New section]\nid\n7\n8\n")

        assertEquals(mapOf((ExportedKind.OTHER to false) to 3), counts)
    }

    /** Free text can hold commas, quotes, line breaks and even something that looks like a section. */
    @Test
    fun aPersonsOwnWordsNeverUpsetTheCount() {
        val counts = counts(
            everything(
                metrics = listOf(reading(MetricType.WEIGHT, 1, "after lunch,\n[Goals]\nsaid \"heavy\""), reading(MetricType.WEIGHT, 0)),
                reflections = listOf(DailyReflectionEntity(day.toEpochDay(), "TOUGH", "Long day,\n\n\"tired\"")),
                window = "Dan's 6\" shelf", // labels are not quoted in the file, so this mark is never closed
            ),
        )

        assertEquals(2, counts[ExportedKind.BODY to false])
        assertEquals(1, counts[ExportedKind.REFLECTION to false])
        assertEquals(1, counts[ExportedKind.GOAL to false])
        assertEquals(1, counts[ExportedKind.WINDOW to false])
        assertEquals(1, counts[ExportedKind.REMINDER to false])
    }

    @Test
    fun aFileWithNothingInIt_listsNothing() {
        val empty = LocalExportFormatter.format(null, emptyList(), emptyList(), emptyList(), reminders = emptyList())

        assertEquals(emptyList<Any>(), exportContents(empty))
        assertEquals(emptyList<Any>(), exportContents(""))
    }
}
