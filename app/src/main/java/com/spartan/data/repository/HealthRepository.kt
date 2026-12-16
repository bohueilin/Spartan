package com.spartan.data.repository

import androidx.room.withTransaction
import com.spartan.BuildConfig
import com.spartan.data.local.AppDatabase
import com.spartan.data.local.AuditEventEntity
import com.spartan.data.local.ConnectionStatus
import com.spartan.data.whoop.WhoopConfig
import com.spartan.data.local.DailyActivityEntity
import com.spartan.data.local.DailyReflectionEntity
import com.spartan.data.local.HealthDao
import com.spartan.data.local.IntegrationConnectionEntity
import com.spartan.data.local.IntegrationProvider
import com.spartan.data.local.GoalEntity
import com.spartan.data.local.MetricEntryEntity
import com.spartan.data.local.PlanWorkoutOverrideEntity
import com.spartan.data.local.PressureWindowEntity
import com.spartan.data.local.ReminderEntity
import com.spartan.data.local.TargetEntity
import com.spartan.data.local.UserProfileEntity
import com.spartan.data.local.WorkoutSessionEntity
import com.spartan.data.local.toDomain
import com.spartan.data.local.toEntity
import com.spartan.data.whoop.WhoopMapper
import com.spartan.data.whoop.csv.WhoopImportData
import com.spartan.data.whoop.csv.toWhoopSnapshot
import com.spartan.data.whoop.csv.withEarlierFields
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.forPlanPrompts
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.DailyPlan
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReflectionMood
import com.spartan.domain.model.TargetValue
import com.spartan.domain.model.WhoopSnapshot
import com.spartan.domain.model.WorkoutLog
import com.spartan.domain.model.WorkoutType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HealthRepository @Inject constructor(
    private val dao: HealthDao,
    private val database: AppDatabase,
) {
    val profile: Flow<UserProfileEntity?> = dao.observeProfile()
    val metrics: Flow<List<MetricEntryEntity>> = dao.observeMetrics()
    val targets: Flow<List<TargetEntity>> = dao.observeTargets()
    val workouts: Flow<List<WorkoutSessionEntity>> = dao.observeWorkouts()
    val planOverrides: Flow<List<PlanWorkoutOverrideEntity>> = dao.observePlanOverrides()
    val reminders: Flow<List<ReminderEntity>> = dao.observeReminders()
    val connections: Flow<List<IntegrationConnectionEntity>> = dao.observeConnections()
    val goals: Flow<List<GoalEntity>> = dao.observeGoals()
    val pressureWindows: Flow<List<PressureWindowEntity>> = dao.observePressureWindows()
    val reflections: Flow<List<DailyReflectionEntity>> = dao.observeRecentReflections()

    /** Every saved reflection (not only the recent page above) — what the export carries. */
    val allReflections: Flow<List<DailyReflectionEntity>> = dao.observeAllReflections()

    /**
     * Serializes the whole-store writers — a daily sync's persist-and-seed, a CSV import, and full
     * erasure — so an erasure can never interleave with (and then be refilled by) a sync that was
     * already running. Not re-entrant: a block run under it must not call [deleteAllLocalData] or
     * [writeUnlessErasedSince] again.
     */
    private val storeLock = Mutex()

    /** Bumped when an erasure begins ([beginErasure]) and again when it wipes the store; see [erasureGeneration]. */
    private val erasures = AtomicLong(0)

    // Independent from erasure. An in-flight fetch must not put old readings back after
    // a new import, a sign-in or a disconnect, or publish an old plan after a workout
    // changed today's guidance. Change this under the same store lock.
    private val sourceRevisions = AtomicLong(0)
    val whoopRevision: Long get() = sourceRevisions.get()

    fun invalidateWhoopSource() {
        sourceRevisions.incrementAndGet()
    }

    /**
     * How many times the store has been erased. A writer reads it when it starts and hands it to
     * [writeUnlessErasedSince]: if an erasure landed in between, its data is the user's deleted
     * past and must not be written back.
     */
    val erasureGeneration: Long get() = erasures.get()

    /**
     * Marks an erasure as begun, the moment the user confirms it — before its slower teardown
     * (cancelling scheduled work, clearing tokens) and before [deleteAllLocalData] can take the
     * store lock. From here on every writer that read [erasureGeneration] earlier is refused, and
     * one that checks it before a side effect (arming a reminder) skips it. Not suspending.
     */
    fun beginErasure() {
        erasures.incrementAndGet()
    }

    /**
     * Runs [block] holding the store lock, unless the store was erased since [generation] was read
     * — then [block] never runs and the result is null. An erasure requested while [block] runs
     * waits for it and then removes what it wrote.
     */
    suspend fun <T> writeUnlessErasedSince(generation: Long, block: suspend () -> T): T? =
        storeLock.withLock { if (erasures.get() != generation) null else block() }

    fun dailyActivities(dateEpochDay: Long): Flow<List<DailyActivityEntity>> =
        dao.observeActivitiesForDay(dateEpochDay)

    /** One-shot read of a day's saved activities (generated and user-added). */
    suspend fun activitiesForDay(dateEpochDay: Long): List<DailyActivity> =
        dao.activitiesForDay(dateEpochDay).map { it.toDomain() }

    fun metricReadings(): Flow<List<MetricReading>> = metrics.map { entries ->
        entries.map {
            MetricReading(
                type = it.type,
                value = it.value,
                recordedAt = LocalDate.ofEpochDay(it.recordedAtEpochDay),
                note = it.note,
                id = it.id,
            )
        }
    }

    fun targetValues(): Flow<List<TargetValue>> = targets.map { entries ->
        entries.map {
            TargetValue(
                metricType = it.metricType,
                minValue = it.minValue,
                maxValue = it.maxValue,
                note = it.note,
            )
        }
    }

    fun workoutLogs(): Flow<List<WorkoutLog>> = workouts.map { entries -> entries.map(::toWorkoutLog) }

    /**
     * Sessions from the last [days] days, for the planning engines. Bounded on purpose: planning
     * off the lifetime history latches a single pain report or one hard session into the plan
     * forever, with no way to clear it short of deleting all data.
     */
    fun recentWorkoutLogs(days: Int, today: LocalDate = LocalDate.now()): Flow<List<WorkoutLog>> =
        dao.observeWorkoutsSince(today.minusDays(days.toLong()).toEpochDay())
            .map { entries -> entries.map(::toWorkoutLog) }

    /** One-shot read of the same window, for the daily sync path. */
    suspend fun workoutLogsSince(sinceEpochDay: Long): List<WorkoutLog> =
        dao.workoutsSince(sinceEpochDay).map(::toWorkoutLog)

    private fun toWorkoutLog(entity: WorkoutSessionEntity) = WorkoutLog(
        type = entity.type,
        plannedMinutes = entity.plannedMinutes,
        completedMinutes = entity.completedMinutes,
        rpe = entity.rpe,
        painFlag = entity.painFlag,
        completedAt = LocalDate.ofEpochDay(entity.completedAtEpochDay),
    )

    suspend fun upsertProfile(profile: UserProfileEntity) = dao.upsertProfile(profile)

    suspend fun addMetric(type: MetricType, value: Double?, note: String = "", date: LocalDate = LocalDate.now()) {
        dao.insertMetric(
            MetricEntryEntity(
                type = type,
                value = value,
                unit = type.unit,
                note = note,
                recordedAtEpochDay = date.toEpochDay(),
            )
        )
    }

    suspend fun updateMetric(id: Long, type: MetricType, value: Double?, note: String = "") {
        dao.updateMetric(id, type, value, type.unit, manualNote(note), SOURCE_TAGS)
    }

    /** A saved pain report and the existing engine's revised plan must survive a restart together. */
    suspend fun addWorkout(log: WorkoutLog, replacement: DailyPlan? = null): List<String> = database.withTransaction {
        val day = log.completedAt.toEpochDay()
        dao.insertWorkout(
            WorkoutSessionEntity(
                type = log.type,
                plannedMinutes = log.plannedMinutes,
                completedMinutes = log.completedMinutes,
                rpe = log.rpe,
                painFlag = log.painFlag,
                completedAtEpochDay = day,
            )
        )
        if (replacement == null) return@withTransaction emptyList()
        require(replacement.dateEpochDay == day)
        reseedDailyPlan(replacement)
    }

    suspend fun savePlanOverride(slotKey: String, minutes: Int) {
        dao.upsertPlanOverride(PlanWorkoutOverrideEntity(slotKey = slotKey, minutes = minutes.coerceIn(5, 180)))
    }

    suspend fun upsertReminder(reminder: ReminderEntity) = dao.upsertReminder(reminder)

    suspend fun deleteReminder(id: String) = dao.deleteReminder(id)

    // --- Coach: goals + pressure windows ---
    suspend fun upsertGoal(goal: GoalEntity) {
        dao.upsertGoal(goal)
        logAudit("PLAN", "GOAL_${goal.status.name}", "type=${goal.type.name}")
    }

    internal suspend fun setGoalBaselineIfMissing(id: String, value: Double) =
        dao.setGoalBaselineIfMissing(id, value)

    suspend fun updateGoalStatus(id: String, status: com.spartan.domain.engine.GoalStatus) {
        dao.updateGoalStatus(id, status)
        logAudit("PLAN", "GOAL_${status.name}")
    }

    suspend fun upsertPressureWindow(window: PressureWindowEntity) = dao.upsertPressureWindow(window)

    suspend fun deletePressureWindow(id: String) = dao.deletePressureWindow(id)

    // --- Audit trail (append-only; actions + timestamps only, never PHI) ---
    suspend fun logAudit(category: String, action: String, detail: String = "") {
        dao.insertAuditEvent(
            AuditEventEntity(
                timestampMillis = System.currentTimeMillis(),
                category = category,
                action = action,
                detail = detail,
            ),
        )
    }

    fun auditEvents() = dao.observeAuditEvents()

    /** Distinct days with at least one completed activity in the trailing [days]-day window. */
    suspend fun consistencyDays(days: Int, todayEpochDay: Long): Int =
        dao.daysWithCompletedActivity(todayEpochDay - (days - 1), todayEpochDay)

    /** Completed calm sessions in [startDay, endDay] — the stress habit goal's progress signal. */
    suspend fun completedBreathworkCount(startDay: Long, endDay: Long): Int =
        dao.completedBreathworkCount(startDay, endDay)

    /**
     * Completed sessions in [categories] per plan day in [startDay, endDay] — a fitness or recovery
     * habit goal's check-offs (the sleep anchor and the clinician check-in are not sessions and never
     * count). Days without one are absent.
     */
    suspend fun completedActivitiesByDay(categories: Set<ActivityCategory>, startDay: Long, endDay: Long): Map<Long, Int> =
        if (categories.isEmpty()) emptyMap()
        else dao.completedActivitiesByDay(categories, startDay, endDay).associate { it.day to it.sessions }

    /** Logged workouts of [types] per local day in [startDay, endDay]. Days without one are absent. */
    suspend fun workoutsByDay(types: Set<WorkoutType>, startDay: Long, endDay: Long): Map<Long, Int> =
        if (types.isEmpty()) emptyMap() else dao.workoutsByDay(types, startDay, endDay).associate { it.day to it.sessions }

    /** Oldest→today booleans for the trailing [days]: did each day have a completed activity? */
    suspend fun consistencyFlags(days: Int, todayEpochDay: Long): List<Boolean> {
        val active = dao.completedActivityDays(todayEpochDay - (days - 1), todayEpochDay).toSet()
        return ((days - 1) downTo 0).map { offset -> (todayEpochDay - offset) in active }
    }

    // --- WHOOP sync (normalize snapshots into metric_entries; idempotent per day) ---
    /**
     * A failed file import must leave the previous source, its metrics and its consent intact.
     * Reading the files happens outside the transaction. Only look up the affected dates, in
     * batches below SQLite's bind limit, so an incremental export can extend a longer history.
     */
    suspend fun persistWhoopImport(data: WhoopImportData, scopes: String) = database.withTransaction {
        val imported = database.whoopCycleDao()
        val cycles = data.cycles.chunked(900).flatMap { batch ->
            val previous = dao.importedCyclesOn(batch.map { it.dateEpochDay }).associateBy { it.dateEpochDay }
            batch.map { it.withEarlierFields(previous[it.dateEpochDay]) }
        }
        imported.upsertCycles(cycles)
        imported.upsertWorkouts(data.workouts)
        val exercise = data.workouts.map { it.dateEpochDay }.distinct().chunked(900)
            .flatMap { dao.importedMinutesOn(it) }
            .map { MetricReading(MetricType.EXERCISE_MINUTES, it.minutes.toDouble(), LocalDate.ofEpochDay(it.dateEpochDay), "WHOOP workouts") }
        persistWhoopReadings(cycles.map { it.toWhoopSnapshot() }, exercise)
        if (cycles.isNotEmpty()) {
            // Importing a file while signed in does not replace the record of OAuth consent.
            val live = connections.first().any {
                it.provider == IntegrationProvider.WHOOP && it.status == ConnectionStatus.CONNECTED &&
                    it.scopes.contains("read:recovery")
            }
            if (!live) {
                setConnection(IntegrationProvider.WHOOP, ConnectionStatus.CONNECTED, scopes, "CSV import")
                markSynced(IntegrationProvider.WHOOP)
            }
        }
        logAudit("SYNC", "WHOOP_CSV_IMPORTED", "days=${cycles.size} workouts=${data.workouts.size}")
    }.also {
        if (data.cycles.isNotEmpty()) invalidateWhoopSource()
    }

    /**
     * [extraReadings] lets the CSV import add per-day exercise minutes (tagged 'WHOOP workouts',
     * distinct from the snapshot tag so a later snapshot-only sync can never wipe them). Each
     * source clears only its own tag for its own days, all inside one transaction so a background
     * daily sync can never observe (or interleave with) a half-applied import.
     */
    suspend fun persistWhoopReadings(
        snapshots: List<WhoopSnapshot>,
        extraReadings: List<MetricReading> = emptyList(),
    ) {
        database.withTransaction {
            if (snapshots.any { !it.isMock }) dao.deleteSampleWhoopMetrics()
            val normalized = WhoopMapper.toReadings(snapshots)
                .associateBy { Triple(it.recordedAt, it.note, it.type) }.values
            normalized.groupBy { it.recordedAt to it.note }.forEach { (tag, readings) ->
                dao.deleteMatchingWhoopMetrics(tag.first.toEpochDay(), tag.second, readings.map { it.type })
            }
            extraReadings.map { it.recordedAt.toEpochDay() }.toSet()
                .forEach { dao.deleteWhoopWorkoutMetricsForDay(it) }
            (normalized + extraReadings).forEach { reading ->
                dao.insertMetric(
                    MetricEntryEntity(
                        type = reading.type,
                        value = reading.value,
                        unit = reading.type.unit,
                        note = reading.note,
                        recordedAtEpochDay = reading.recordedAt.toEpochDay(),
                    ),
                )
            }
        }
        logAudit("SYNC", "WHOOP_READINGS_PERSISTED", "days=${snapshots.size}")
    }

    /**
     * Regenerates a day's plan after the data source changed (e.g. real CSV data replacing
     * sample data) or today's cycle replaced a holding plan: not-yet-completed generated
     * activities are replaced, completed ones stay as history, and actions the user added stay.
     * One transaction, so Today never observes the half-way empty day. Returns reminder IDs
     * for replaced activities and any workouts set aside by the revised guidance.
     */
    suspend fun reseedDailyPlan(plan: DailyPlan): List<String> {
        val armed = database.withTransaction {
            val replaced = removeOpenGeneratedItems(plan.dateEpochDay, plan)
            plan.activities.forEach { dao.insertActivityIfAbsent(it.toEntity(plan.dateEpochDay)) }
            replaced
        }
        logAudit("PLAN", "PLAN_REGENERATED", "activities=${plan.activities.size}")
        return armed
    }

    /**
     * Remove import = stop using the imported source: the raw cycle/workout tables are removed.
     * MainViewModel.disconnectWhoop then turns sample data off and clears today's open
     * suggestions, so later syncs plan from no data rather than from the sample feed.
     * Already-normalized readings remain the user's history until a later import replaces the
     * same day and type, or Delete local data (Privacy) erases everything.
     */
    suspend fun clearImportedWhoopSource() {
        database.withTransaction {
            dao.deleteWhoopCycles()
            dao.deleteWhoopWorkouts()
            logAudit("DATA", "WHOOP_IMPORT_SOURCE_CLEARED")
        }
        invalidateWhoopSource()
    }

    // --- Daily plan / check-in ---
    /** Identify a sample plan on upgrade from versions without a persisted source marker. */
    suspend fun hasSampleRecovery(day: Long) = dao.recoveryFrom(day, SAMPLE_WHOOP_NOTE) != null

    /** Disconnect removes wearable suggestions. Local pain guidance, history and personal actions stay. */
    suspend fun clearOpenPlan(day: Long): List<String> = database.withTransaction { removeOpenGeneratedItems(day) }

    private suspend fun removeOpenGeneratedItems(day: Long, replacement: DailyPlan? = null): List<String> {
        val saved = dao.activitiesForDay(day)
        val keepPain = replacement == null || replacement.activities.any { it.ruleId == RuleIds.PAIN_DELOAD }
        val guidance = saved.filter { keepPain && it.ruleId == RuleIds.PAIN_DELOAD }
        // An expired snooze may already be PLANNED with a notification still on screen.
        // Dismiss it even for a retained personal workout, without changing the user's row.
        val promptable = (saved.map { it.toDomain() } + replacement?.activities.orEmpty())
            .forPlanPrompts().mapTo(hashSetOf()) { it.id }
        val reminders = saved.filter { row ->
            row.id !in promptable || (row.ruleId != ActionPlaybook.USER_ADDED_RULE && row !in guidance &&
                (row.status == ActivityStatus.SNOOZED || row.status == ActivityStatus.RESCHEDULED))
        }.map { it.id }
        dao.deleteNonCompletedActivitiesForDay(day)
        // Preserve post-report choices, including skipping the guidance or snoozing it.
        guidance.forEach { dao.insertActivityIfAbsent(it) }
        return reminders
    }

    /** Seeds the day's generated activities once; never overwrites the user's check-in state. */
    suspend fun seedDailyPlanIfNeeded(plan: DailyPlan) {
        if (dao.activityCountForDay(plan.dateEpochDay) > 0) return
        plan.activities.forEach { dao.insertActivityIfAbsent(it.toEntity(plan.dateEpochDay)) }
        logAudit("PLAN", "PLAN_GENERATED", "activities=${plan.activities.size}")
    }

    /** Adds a user-chosen activity to a day's plan. Idempotent: the same action twice is one row. */
    suspend fun addActivity(activity: DailyActivity, dateEpochDay: Long) {
        dao.insertActivityIfAbsent(activity.toEntity(dateEpochDay))
    }

    suspend fun removeActivity(id: String) = dao.deleteActivity(id)

    suspend fun dueActivity(id: String, day: Long, now: Long): DailyActivity? =
        dao.dueActivity(id, day, now)?.toDomain()?.takeIf {
            activitiesForDay(day).forPlanPrompts().any { allowed -> allowed.id == id }
        }

    /** Check and apply a notification tap atomically, so a stale Snooze cannot reopen a done row. */
    suspend fun applyReminderAction(id: String, day: Long, now: Long, snoozeUntil: Long?): DailyActivity? =
        database.withTransaction {
            val activity = dueActivity(id, day, now) ?: return@withTransaction null
            if (snoozeUntil == null) {
                updateActivityStatus(id, ActivityStatus.DONE, completedAtMillis = now)
            } else {
                updateActivityStatus(id, ActivityStatus.SNOOZED, snoozedUntilMillis = snoozeUntil)
            }
            activity
        }

    /** Returns expired snoozes to PLANNED so the plan never silently loses activities. */
    suspend fun reactivateExpiredSnoozes() {
        dao.reactivateExpiredSnoozes(System.currentTimeMillis())
    }

    suspend fun updateActivityStatus(
        id: String,
        status: ActivityStatus,
        completedAtMillis: Long? = null,
        snoozedUntilMillis: Long? = null,
        scheduledEpochMinute: Long? = null,
    ) {
        dao.updateActivityState(
            id = id,
            status = status,
            completedAt = completedAtMillis,
            snoozedUntil = snoozedUntilMillis,
            scheduled = scheduledEpochMinute,
            now = System.currentTimeMillis(),
        )
    }

    // --- Integration connections (consent) ---
    /** A token left by an older install is insufficient. Only an active OAuth grant,
     * never the local CSV or sample connection, authorizes a live request. */
    suspend fun hasWhoopConsent(): Boolean = connections.first().any { connection ->
        connection.provider == IntegrationProvider.WHOOP &&
            connection.status == ConnectionStatus.CONNECTED && connection.consentGrantedAtMillis != null &&
            connection.scopes.split(' ').containsAll(WhoopConfig.DEFAULT_SCOPES)
    }

    suspend fun setConnection(
        provider: IntegrationProvider,
        status: ConnectionStatus,
        scopes: String = "",
        accountLabel: String? = null,
    ) {
        val existing = connections.first().firstOrNull { it.provider == provider }
        dao.upsertConnection(
            IntegrationConnectionEntity(
                provider = provider,
                status = status,
                consentGrantedAtMillis = when {
                    status != ConnectionStatus.CONNECTED -> existing?.consentGrantedAtMillis
                    existing?.status == ConnectionStatus.CONNECTED && existing.scopes == scopes ->
                        existing.consentGrantedAtMillis ?: System.currentTimeMillis()
                    else -> System.currentTimeMillis()
                },
                scopes = scopes.ifBlank { existing?.scopes ?: "" },
                lastSyncMillis = existing?.lastSyncMillis,
                accountLabel = accountLabel ?: existing?.accountLabel,
            ),
        )
        logAudit("CONSENT", "${provider.name}_${status.name}")
    }

    suspend fun markSynced(provider: IntegrationProvider) {
        val existing = connections.first().firstOrNull { it.provider == provider } ?: return
        dao.upsertConnection(existing.copy(lastSyncMillis = System.currentTimeMillis()))
    }

    /** Saves (or overwrites) the reflection for a day. Never required; always the user's words. */
    suspend fun saveReflection(dateEpochDay: Long, mood: ReflectionMood, note: String) {
        dao.upsertReflection(
            DailyReflectionEntity(
                dateEpochDay = dateEpochDay,
                mood = mood.name,
                note = note.trim(),
            ),
        )
    }

    suspend fun reflectionForDay(dateEpochDay: Long): DailyReflectionEntity? = dao.reflectionForDay(dateEpochDay)

    /**
     * Full erasure. Waits for an in-flight sync or import holding the store lock, then deletes
     * everything in one transaction (never a half-erased store) and bumps [erasureGeneration], so a
     * writer that started before this call and has not written yet never will. The caller marks
     * the erasure first with [beginErasure]; this bumps again, for a writer that started between.
     */
    suspend fun deleteAllLocalData() {
        storeLock.withLock {
            erasures.incrementAndGet()
            database.withTransaction {
                dao.deleteProfiles()
                dao.deleteMetrics()
                dao.deleteTargets()
                dao.deleteWorkouts()
                dao.deletePlanOverrides()
                dao.deleteReminders()
                dao.deleteReviews()
                dao.deleteActivities()
                dao.deleteConnections()
                dao.deleteWhoopCycles()
                dao.deleteWhoopWorkouts()
                dao.deleteGoals()
                dao.deletePressureWindows()
                dao.deleteReflections()
                // The user's right to erase includes the audit trail itself; leave a single fresh marker.
                dao.deleteAuditEvents()
                logAudit("DATA", "ALL_DATA_DELETED")
            }
        }
    }

    suspend fun exportTextSnapshot(): String {
        return "Spartan export is available in-app as a local text summary. Use Android share/save in the next phase for file output."
    }

    suspend fun seedIfEmpty() {
        // Demo labs are for debug builds only: a release user must never open Metrics and find
        // fabricated abnormal readings presented as their own record.
        if (!BuildConfig.DEBUG) return
        if (dao.metricCount() > 0) return
        if (profile.first() == null) dao.upsertProfile(UserProfileEntity(displayName = "You", heightCm = 177.0))
        val today = LocalDate.now()
        addMetric(MetricType.FASTING_GLUCOSE, 108.0, "Seed demo data", today)
        addMetric(MetricType.TRIGLYCERIDES, 134.0, "Seed demo data", today)
        addMetric(MetricType.HDL_C, 41.0, "Seed demo data", today)
        addMetric(MetricType.TG_HDL_RATIO, 3.26, "Seed demo data", today)
        addMetric(MetricType.VITAMIN_D_25OH, 23.0, "Seed demo data", today)
        // No seeded resting HR: the sample WHOOP feed writes one daily, and a second same-day
        // value would make today's number flip with whichever source synced last.
        addMetric(MetricType.WEIGHT, 81.16, "Seed demo data", today)
        addMetric(MetricType.BMI, 25.9, "Seed demo data", today)
        addMetric(MetricType.SYSTOLIC_BP, 102.0, "Seed demo data", today)
        addMetric(MetricType.DIASTOLIC_BP, 67.0, "Seed demo data", today)
        addMetric(MetricType.APOB, null, "Seed demo data", today)
        addMetric(MetricType.LPA, null, "Seed demo data", today)
        addMetric(MetricType.CAC, null, "Seed demo data", today)
    }

    companion object {
        /**
         * The note [WhoopMapper] stamps on readings from the sample feed (and the sample-cleanup
         * queries match), so anything shown from them can say "Sample data".
         */
        const val SAMPLE_WHOOP_NOTE = "WHOOP (sample)"

        // The existing database uses these exact notes as source tags. A manually entered
        // note must remain personal, even if the user types the name of a data provider.
        val SOURCE_TAGS = listOf(SAMPLE_WHOOP_NOTE, "Seed demo data", "WHOOP", "WHOOP workouts")
        fun manualNote(note: String): String = if (note in SOURCE_TAGS) "Personal · $note" else note
    }
}
