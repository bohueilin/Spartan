package com.spartan.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.WorkoutType
import kotlinx.coroutines.flow.Flow

@Dao
interface HealthDao {
    @Query("SELECT * FROM user_profiles WHERE id = 0")
    fun observeProfile(): Flow<UserProfileEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: UserProfileEntity)

    @Query("SELECT * FROM metric_entries ORDER BY recordedAtEpochDay DESC, createdAtMillis DESC")
    fun observeMetrics(): Flow<List<MetricEntryEntity>>

    @Query("SELECT * FROM metric_entries WHERE type = :type ORDER BY recordedAtEpochDay DESC, createdAtMillis DESC")
    fun observeMetric(type: MetricType): Flow<List<MetricEntryEntity>>

    /**
     * The newest reading of [type] recorded on [day] that has a value, or null — the home-screen
     * widget's one-row read of today's recovery (a re-sync's replacement row wins over the old one).
     */
    @Query(
        "SELECT * FROM metric_entries WHERE type = :type AND recordedAtEpochDay = :day AND value IS NOT NULL " +
            "ORDER BY createdAtMillis DESC, id DESC LIMIT 1",
    )
    suspend fun latestReadingOnDay(type: MetricType, day: Long): MetricEntryEntity?

    // Retained import history, manual entries and samples may all share a date.
    @Query("SELECT * FROM metric_entries WHERE type = 'RECOVERY_SCORE' AND recordedAtEpochDay = :day AND note = :note " +
        "AND value IS NOT NULL ORDER BY createdAtMillis DESC, id DESC LIMIT 1")
    suspend fun recoveryFrom(day: Long, note: String): MetricEntryEntity?

    @Insert
    suspend fun insertMetric(entry: MetricEntryEntity)

    @Query(
        "UPDATE metric_entries SET type = :type, value = :value, unit = :unit, note = :note " +
            "WHERE id = :id AND note NOT IN (:sourceTags)",
    )
    suspend fun updateMetric(id: Long, type: MetricType, value: Double?, unit: String, note: String, sourceTags: List<String>)

    @Query("DELETE FROM metric_entries WHERE id = :id")
    suspend fun deleteMetric(id: Long)

    @Query("SELECT * FROM targets")
    fun observeTargets(): Flow<List<TargetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTarget(target: TargetEntity)

    @Query("SELECT * FROM workout_sessions ORDER BY completedAtEpochDay DESC")
    fun observeWorkouts(): Flow<List<WorkoutSessionEntity>>

    /**
     * Sessions on or after a day. Planning reads a bounded window so a single old pain report
     * cannot deload the plan forever; the unbounded flow above stays for history and export.
     */
    @Query("SELECT * FROM workout_sessions WHERE completedAtEpochDay >= :sinceEpochDay ORDER BY completedAtEpochDay DESC")
    suspend fun workoutsSince(sinceEpochDay: Long): List<WorkoutSessionEntity>

    @Query("SELECT * FROM workout_sessions WHERE completedAtEpochDay >= :sinceEpochDay ORDER BY completedAtEpochDay DESC")
    fun observeWorkoutsSince(sinceEpochDay: Long): Flow<List<WorkoutSessionEntity>>

    @Insert
    suspend fun insertWorkout(session: WorkoutSessionEntity)

    @Query("SELECT * FROM plan_workout_overrides")
    fun observePlanOverrides(): Flow<List<PlanWorkoutOverrideEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlanOverride(override: PlanWorkoutOverrideEntity)

    @Query("SELECT * FROM reminders")
    fun observeReminders(): Flow<List<ReminderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminder(reminder: ReminderEntity)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteReminder(id: String)

    @Query("DELETE FROM user_profiles")
    suspend fun deleteProfiles()

    @Query("DELETE FROM metric_entries")
    suspend fun deleteMetrics()

    @Query("DELETE FROM targets")
    suspend fun deleteTargets()

    @Query("DELETE FROM workout_sessions")
    suspend fun deleteWorkouts()

    @Query("DELETE FROM plan_workout_overrides")
    suspend fun deletePlanOverrides()

    @Query("DELETE FROM reminders")
    suspend fun deleteReminders()

    @Query("DELETE FROM weekly_reviews")
    suspend fun deleteReviews()

    @Query("SELECT COUNT(*) FROM metric_entries")
    suspend fun metricCount(): Int

    /** A partial response can only replace the measurements it actually reported. */
    @Query("DELETE FROM metric_entries WHERE recordedAtEpochDay = :day AND note = :source AND type IN (:types)")
    suspend fun deleteMatchingWhoopMetrics(day: Long, source: String, types: List<MetricType>)

    @Query("SELECT * FROM whoop_cycles WHERE dateEpochDay IN (:days)")
    suspend fun importedCyclesOn(days: List<Long>): List<WhoopCycleEntity>

    @Query("SELECT dateEpochDay, SUM(durationMinutes) AS minutes FROM whoop_workouts WHERE dateEpochDay IN (:days) GROUP BY dateEpochDay")
    suspend fun importedMinutesOn(days: List<Long>): List<ImportedMinutes>

    // --- Daily activities (the Spartan check-in) ---
    @Query("SELECT * FROM daily_activities WHERE dateEpochDay = :day ORDER BY priority ASC, estimatedMinutes ASC")
    fun observeActivitiesForDay(day: Long): Flow<List<DailyActivityEntity>>

    /** One-shot read of a day's activities, for the sync's check of what is already saved. */
    @Query("SELECT * FROM daily_activities WHERE dateEpochDay = :day")
    suspend fun activitiesForDay(day: Long): List<DailyActivityEntity>

    /** A delivered notification must never override a newer, still-future reminder or a resolved row.
     * Expired snoozes can already be PLANNED again by the time WorkManager delivers them. */
    @Query(
        "SELECT * FROM daily_activities WHERE id = :id AND dateEpochDay = :day AND (" +
            "status = 'PLANNED' OR (status = 'SNOOZED' AND snoozedUntilMillis <= :now) OR " +
            "(status = 'RESCHEDULED' AND scheduledEpochMinute <= :now / 60000))",
    )
    suspend fun dueActivity(id: String, day: Long, now: Long): DailyActivityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActivity(activity: DailyActivityEntity)

    /** Seeds a generated activity only if it does not already exist, preserving user state. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertActivityIfAbsent(activity: DailyActivityEntity): Long

    @Query(
        "UPDATE daily_activities SET status = :status, completedAtMillis = :completedAt, " +
            "snoozedUntilMillis = :snoozedUntil, scheduledEpochMinute = :scheduled, updatedAtMillis = :now WHERE id = :id",
    )
    suspend fun updateActivityState(
        id: String,
        status: ActivityStatus,
        completedAt: Long?,
        snoozedUntil: Long?,
        scheduled: Long?,
        now: Long,
    )

    /** Generated plan items only — an action the user added must not stop the day's plan seeding. */
    @Query("SELECT COUNT(*) FROM daily_activities WHERE dateEpochDay = :day AND ruleId != 'USER_ADDED'")
    suspend fun activityCountForDay(day: Long): Int

    @Query("DELETE FROM daily_activities WHERE id = :id")
    suspend fun deleteActivity(id: String)

    /** Wakes snoozed activities whose snooze window has passed back to PLANNED. */
    @Query(
        "UPDATE daily_activities SET status = 'PLANNED', snoozedUntilMillis = NULL, updatedAtMillis = :now " +
            "WHERE status = 'SNOOZED' AND snoozedUntilMillis IS NOT NULL AND snoozedUntilMillis <= :now",
    )
    suspend fun reactivateExpiredSnoozes(now: Long)

    @Query("DELETE FROM daily_activities")
    suspend fun deleteActivities()

    // --- Integration connections (consent) ---
    @Query("SELECT * FROM integration_connections")
    fun observeConnections(): Flow<List<IntegrationConnectionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConnection(connection: IntegrationConnectionEntity)

    @Query("DELETE FROM integration_connections")
    suspend fun deleteConnections()

    // --- Audit trail (append-only, non-PHI) ---
    @Insert
    suspend fun insertAuditEvent(event: AuditEventEntity)

    @Query("SELECT * FROM audit_events ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeAuditEvents(limit: Int = 100): Flow<List<AuditEventEntity>>

    @Query("DELETE FROM audit_events")
    suspend fun deleteAuditEvents()

    /** Days in [startDay, endDay] with at least one completed activity — consistency signal. */
    @Query(
        "SELECT COUNT(DISTINCT dateEpochDay) FROM daily_activities " +
            "WHERE status = 'DONE' AND dateEpochDay BETWEEN :startDay AND :endDay",
    )
    suspend fun daysWithCompletedActivity(startDay: Long, endDay: Long): Int

    /** Completed calm sessions in the window — the stress habit goal's progress signal. */
    @Query(
        "SELECT COUNT(*) FROM daily_activities " +
            "WHERE category = 'BREATHWORK' AND status = 'DONE' AND dateEpochDay BETWEEN :startDay AND :endDay",
    )
    suspend fun completedBreathworkCount(startDay: Long, endDay: Long): Int

    /**
     * Completed sessions in [categories] per plan day in the window — a fitness or recovery habit
     * goal's check-offs. The "In bed by …" sleep anchor and the clinician check-in are not sessions,
     * so they never count, whatever their category. Days without one are absent.
     */
    @Query(
        "SELECT dateEpochDay AS day, COUNT(*) AS sessions FROM daily_activities " +
            "WHERE status = 'DONE' AND category IN (:categories) " +
            "AND ruleId NOT IN ('SLEEP_ANCHOR', 'CLINICIAN_REFERRAL') " +
            "AND dateEpochDay BETWEEN :startDay AND :endDay GROUP BY dateEpochDay",
    )
    suspend fun completedActivitiesByDay(categories: Set<ActivityCategory>, startDay: Long, endDay: Long): List<DaySessions>

    /** Logged workouts of [types] per local day in the window — a habit goal's logged sessions. */
    @Query(
        "SELECT completedAtEpochDay AS day, COUNT(*) AS sessions FROM workout_sessions " +
            "WHERE type IN (:types) AND completedAtEpochDay BETWEEN :startDay AND :endDay " +
            "GROUP BY completedAtEpochDay",
    )
    suspend fun workoutsByDay(types: Set<WorkoutType>, startDay: Long, endDay: Long): List<DaySessions>

    // --- Imported WHOOP data cleanup (disconnect / delete-all) ---
    @Query("DELETE FROM whoop_cycles")
    suspend fun deleteWhoopCycles()

    @Query("DELETE FROM whoop_workouts")
    suspend fun deleteWhoopWorkouts()

    /** Clears a day's imported exercise-minutes rows (tagged 'WHOOP workouts') for re-import. */
    @Query("DELETE FROM metric_entries WHERE recordedAtEpochDay = :day AND note = 'WHOOP workouts'")
    suspend fun deleteWhoopWorkoutMetricsForDay(day: Long)

    /**
     * Removes every sample reading across all days. Called when real data arrives (CSV import)
     * so stale sample rows for days the export doesn't cover can never pose as real data.
     */
    @Query("DELETE FROM metric_entries WHERE note = 'WHOOP (sample)'")
    suspend fun deleteSampleWhoopMetrics()

    /**
     * Clears a day's not-yet-completed plan so it can be regenerated after the data source
     * changes (e.g. a CSV import replacing sample data). Completed items are history — kept.
     */
    @Query("DELETE FROM daily_activities WHERE dateEpochDay = :day AND status != 'DONE' AND ruleId != 'USER_ADDED'")
    suspend fun deleteNonCompletedActivitiesForDay(day: Long)

    // --- Coach: goals + pressure windows ---
    @Query("SELECT * FROM goals ORDER BY createdAtMillis DESC")
    fun observeGoals(): Flow<List<GoalEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGoal(goal: GoalEntity)

    @Query("UPDATE goals SET status = :status WHERE id = :id")
    suspend fun updateGoalStatus(id: String, status: com.spartan.domain.engine.GoalStatus)

    // A late import must never replace an existing baseline, resume a paused goal or revive a deleted one.
    @Query("UPDATE goals SET baselineValue = :value WHERE id = :id AND baselineValue IS NULL AND status IN ('ACTIVE', 'PAUSED')")
    suspend fun setGoalBaselineIfMissing(id: String, value: Double)

    @Query("DELETE FROM goals")
    suspend fun deleteGoals()

    @Query("SELECT * FROM pressure_windows ORDER BY startMinuteOfDay")
    fun observePressureWindows(): Flow<List<PressureWindowEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPressureWindow(window: PressureWindowEntity)

    @Query("DELETE FROM pressure_windows WHERE id = :id")
    suspend fun deletePressureWindow(id: String)

    @Query("DELETE FROM pressure_windows")
    suspend fun deletePressureWindows()

    // --- Daily reflections (optional, self-reported) ---

    @Query("SELECT * FROM daily_reflections ORDER BY dateEpochDay DESC LIMIT 30")
    fun observeRecentReflections(): Flow<List<DailyReflectionEntity>>

    /** Every saved reflection, newest first — the export carries all of them, not a recent page. */
    @Query("SELECT * FROM daily_reflections ORDER BY dateEpochDay DESC")
    fun observeAllReflections(): Flow<List<DailyReflectionEntity>>

    @Query("SELECT * FROM daily_reflections WHERE dateEpochDay = :day")
    suspend fun reflectionForDay(day: Long): DailyReflectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReflection(reflection: DailyReflectionEntity)

    @Query("DELETE FROM daily_reflections")
    suspend fun deleteReflections()

    /** The distinct days that had a completed activity — powers the 7-day consistency strip. */
    @Query(
        "SELECT DISTINCT dateEpochDay FROM daily_activities " +
            "WHERE status = 'DONE' AND dateEpochDay BETWEEN :startDay AND :endDay",
    )
    suspend fun completedActivityDays(startDay: Long, endDay: Long): List<Long>
}

/**
 * Imported WHOOP data (CSV export). Separate from [HealthDao] so the import pipeline and the
 * [com.spartan.data.whoop.LocalFirstWhoopClient] depend on a seam small enough to fake in tests.
 */
@Dao
interface WhoopCycleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCycles(cycles: List<WhoopCycleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkouts(workouts: List<WhoopWorkoutEntity>)

    /** The most recent [limit] imported days, newest first. */
    @Query("SELECT * FROM whoop_cycles ORDER BY dateEpochDay DESC LIMIT :limit")
    suspend fun latestCycles(limit: Int): List<WhoopCycleEntity>

    @Query("SELECT COUNT(*) FROM whoop_cycles")
    suspend fun cycleCount(): Int

    @Query("SELECT * FROM whoop_workouts ORDER BY dateEpochDay DESC, startMinuteOfDay DESC")
    fun observeWorkouts(): Flow<List<WhoopWorkoutEntity>>

    /**
     * Reactive summary of the imported cycles for the Metrics-tab banner: how many days and the
     * date span. On an empty table COUNT is 0 and MIN/MAX are null, so the UI shows no banner.
     */
    @Query("SELECT COUNT(*) AS dayCount, MIN(dateEpochDay) AS firstDay, MAX(dateEpochDay) AS lastDay, MAX(importedAtMillis) AS importedAtMillis FROM whoop_cycles")
    fun observeImportInfo(): Flow<WhoopImportInfoRow>

    /** Recent imported days for stress-pattern analysis (Coach hub), newest first. */
    @Query("SELECT * FROM whoop_cycles ORDER BY dateEpochDay DESC LIMIT 60")
    fun observeRecentCycles(): Flow<List<WhoopCycleEntity>>
}

data class ImportedMinutes(val dateEpochDay: Long, val minutes: Long)

/** One local day's session count (see [HealthDao.completedActivitiesByDay] and [HealthDao.workoutsByDay]). */
data class DaySessions(val day: Long, val sessions: Int)

/** Aggregate row backing the Metrics-tab import banner (see [WhoopCycleDao.observeImportInfo]). */
data class WhoopImportInfoRow(
    val dayCount: Int,
    val firstDay: Long?,
    val lastDay: Long?,
    val importedAtMillis: Long? = null,
)
