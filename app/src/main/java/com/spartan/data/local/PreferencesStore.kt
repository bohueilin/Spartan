package com.spartan.data.local

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.AvoidOption
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.model.DayFeel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Must match the DataStore excludes in res/xml/data_extraction_rules.xml (BackupRulesTest). */
internal const val PREFERENCES_DATASTORE_NAME = "spartan_preferences"

private val Context.dataStore by preferencesDataStore(PREFERENCES_DATASTORE_NAME)

class PreferencesStore(private val context: Context) {
    val onboardingComplete: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[ONBOARDING_COMPLETE] ?: false
    }

    /** The plan can have a source before the provider scores a cycle. Only a scored
     * verdict may be shown on the widget, even if retained history has a value. */
    suspend fun recordVerdictSource(day: Long, source: WhoopSource, scored: Boolean = true) {
        context.dataStore.edit { prefs ->
            prefs[PLAN_SOURCE_DAY] = day
            prefs[PLAN_SOURCE] = source.name
            if (!scored || source == WhoopSource.NONE) {
                prefs.remove(VERDICT_DAY)
                prefs.remove(VERDICT_SOURCE)
            } else {
                prefs[VERDICT_DAY] = day
                prefs[VERDICT_SOURCE] = source.name
            }
        }
    }

    suspend fun planSource(day: Long): WhoopSource? {
        val prefs = context.dataStore.data.first()
        if (prefs[PLAN_SOURCE_DAY] != day) return null
        return WhoopSource.entries.firstOrNull { it.name == prefs[PLAN_SOURCE] }
    }

    fun verdictSource(day: Long): Flow<WhoopSource> = context.dataStore.data.map { prefs ->
        if (prefs[ONBOARDING_COMPLETE] != true || prefs[VERDICT_DAY] != day) WhoopSource.NONE
        else WhoopSource.entries.firstOrNull { it.name == prefs[VERDICT_SOURCE] } ?: WhoopSource.NONE
    }

    val notificationPermissionDenied: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[NOTIFICATION_PERMISSION_DENIED] ?: false
    }

    // Existing installations keep their default demo until the owner erases it.
    val sampleDataEnabled: Flow<Boolean> = context.dataStore.data.map { it[SAMPLE_DATA_ENABLED] ?: true }

    suspend fun setSampleDataEnabled(enabled: Boolean) {
        context.dataStore.edit { it[SAMPLE_DATA_ENABLED] = enabled }
    }

    /** Independent of Android permission and of individually scheduled exercise/logging reminders. */
    val planRemindersEnabled: Flow<Boolean> = context.dataStore.data.map { it[PLAN_REMINDERS_ENABLED] ?: false }

    suspend fun setPlanRemindersEnabled(enabled: Boolean) {
        context.dataStore.edit { it[PLAN_REMINDERS_ENABLED] = enabled }
    }

    val demoSeedCompleted: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[DEMO_SEED_COMPLETED] ?: false
    }

    /**
     * True once the user has answered the in-app offer or chosen in settings. This records
     * whether to show the offer again. Only [planRemindersEnabled] authorizes plan reminders.
     */
    val remindersOfferSettled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[REMINDERS_OFFER_SETTLED] ?: false
    }

    suspend fun setOnboardingComplete(complete: Boolean) {
        context.dataStore.edit { if (it[ERASURE_PENDING] != true) it[ONBOARDING_COMPLETE] = complete }
    }

    /** Publish the source choice and first-open marker in the same edit as the welcome gate. */
    suspend fun finishWelcome(sample: Boolean, nowMillis: Long) {
        context.dataStore.edit { prefs ->
            if (prefs[ERASURE_PENDING] == true || prefs[ONBOARDING_COMPLETE] == true) return@edit
            prefs[SAMPLE_DATA_ENABLED] = sample
            if (!sample) prefs[DEMO_SEED_COMPLETED] = true
            prefs[FIRST_OPEN_MILLIS] = nowMillis
            prefs[ONBOARDING_COMPLETE] = true
        }
    }

    suspend fun setNotificationPermissionDenied(denied: Boolean) {
        context.dataStore.edit { it[NOTIFICATION_PERMISSION_DENIED] = denied }
    }

    suspend fun setDemoSeedCompleted(completed: Boolean) {
        context.dataStore.edit { it[DEMO_SEED_COMPLETED] = completed }
    }

    suspend fun setRemindersOfferSettled(settled: Boolean) {
        context.dataStore.edit { it[REMINDERS_OFFER_SETTLED] = settled }
    }

    // --- In-app review prompt and evening reflection bookkeeping (timestamps only; no content) ---
    val firstOpenMillis: Flow<Long?> = context.dataStore.data.map { it[FIRST_OPEN_MILLIS] }
    val lastReviewPromptMillis: Flow<Long?> = context.dataStore.data.map { it[LAST_REVIEW_PROMPT_MILLIS] }

    suspend fun recordFirstOpenIfNeeded(nowMillis: Long) {
        context.dataStore.edit { prefs ->
            if (prefs[FIRST_OPEN_MILLIS] == null) prefs[FIRST_OPEN_MILLIS] = nowMillis
        }
    }

    /** Onboarding is day one: a launch that stopped at the welcome screen must not start the clock. */
    suspend fun setFirstOpenMillis(millis: Long) {
        context.dataStore.edit { it[FIRST_OPEN_MILLIS] = millis }
    }

    suspend fun setLastReviewPromptMillis(millis: Long) {
        context.dataStore.edit { it[LAST_REVIEW_PROMPT_MILLIS] = millis }
    }

    // --- Goal wizard: plan constraints + weekly check-in bookkeeping (on-device only, never backed up) ---

    /** What the user told the wizard. An absent key reads as "not given" (null / empty), never a guess. */
    val planConstraints: Flow<PlanConstraints> = context.dataStore.data.map { prefs ->
        PlanConstraints(
            minutesPerDay = prefs[PLAN_MINUTES_PER_DAY],
            limitsNote = prefs[PLAN_LIMITS_NOTE].orEmpty(),
            bedtimeMinute = prefs[PLAN_BEDTIME_MINUTE],
            wakeMinute = prefs[PLAN_WAKE_MINUTE],
            avoid = avoidOptionsFrom(prefs[PLAN_AVOID]),
        )
    }

    /** Replaces every constraint at once: a field cleared in the wizard is removed, not left behind. */
    suspend fun setPlanConstraints(constraints: PlanConstraints) {
        context.dataStore.edit { prefs ->
            prefs.setOrRemove(PLAN_MINUTES_PER_DAY, constraints.minutesPerDay)
            prefs.setOrRemove(PLAN_LIMITS_NOTE, constraints.limitsNote.takeIf { it.isNotBlank() })
            prefs.setOrRemove(PLAN_BEDTIME_MINUTE, constraints.bedtimeMinute)
            prefs.setOrRemove(PLAN_WAKE_MINUTE, constraints.wakeMinute)
            prefs.setOrRemove(PLAN_AVOID, constraints.avoid.takeIf { it.isNotEmpty() }?.map { it.name }?.toSet())
        }
    }

    private fun <T> MutablePreferences.setOrRemove(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else this[key] = value
    }

    /** The cycle day the morning reveal last played for, so it plays once per verdict, not per visit. */
    val morningRevealPlayedDay: Flow<Long?> = context.dataStore.data.map { it[MORNING_REVEAL_PLAYED_DAY] }

    suspend fun setMorningRevealPlayedDay(epochDay: Long) {
        context.dataStore.edit { it[MORNING_REVEAL_PLAYED_DAY] = epochDay }
    }

    /** How the person said they feel on [day], asked when there is no score. Another day's answer never counts. */
    suspend fun dayFeel(day: Long): DayFeel? = savedDayFeel.first()?.takeIf { it.first == day }?.second

    /** The saved answer and its day, for the export. */
    val savedDayFeel: Flow<Pair<Long, DayFeel>?> = context.dataStore.data.map { prefs ->
        prefs[FEEL_DAY]?.let { day -> DayFeel.entries.firstOrNull { it.name == prefs[FEEL] }?.let { day to it } }
    }

    suspend fun setDayFeel(day: Long, feel: DayFeel) {
        context.dataStore.edit {
            it[FEEL_DAY] = day
            it[FEEL] = feel.name
        }
    }

    suspend fun clearDayFeel() {
        context.dataStore.edit {
            it.remove(FEEL_DAY)
            it.remove(FEEL)
        }
    }

    /** The day of the last weekly goal check-in (kept, changed, paused, resumed, or a new goal). */
    val lastGoalReviewDay: Flow<Long?> = context.dataStore.data.map { it[LAST_GOAL_REVIEW_DAY] }

    suspend fun setLastGoalReviewDay(epochDay: Long) {
        context.dataStore.edit { it[LAST_GOAL_REVIEW_DAY] = epochDay }
    }

    /** The day the user said "not tonight" to the evening reflection, so a relaunch keeps that answer. */
    val reflectionDismissedDay: Flow<Long?> = context.dataStore.data.map { it[REFLECTION_DISMISSED_DAY] }

    suspend fun setReflectionDismissedDay(epochDay: Long) {
        context.dataStore.edit { it[REFLECTION_DISMISSED_DAY] = epochDay }
    }

    // --- Display (You → Display): MainActivity reads these via MainViewModel.uiState. Off until opted in ---

    /** The quieter, lower-chroma colour scheme; it also stills rememberReducedMotion motion (LocalCalmMode). */
    val calmerTheme: Flow<Boolean> = context.dataStore.data.map { it[CALMER_THEME] ?: false }

    suspend fun setCalmerTheme(enabled: Boolean) {
        context.dataStore.edit { it[CALMER_THEME] = enabled }
    }

    /** Colours from the wallpaper (Material You) on Android 12+; ignored on older versions. */
    val wallpaperColours: Flow<Boolean> = context.dataStore.data.map { it[WALLPAPER_COLOURS] ?: false }

    suspend fun setWallpaperColours(enabled: Boolean) {
        context.dataStore.edit { it[WALLPAPER_COLOURS] = enabled }
    }

    val erasurePending = context.dataStore.data.map { it[ERASURE_PENDING] == true }

    /**
     * Commit the user's decision before any asynchronous teardown. Until every store has
     * been cleared, a new process must resume deletion instead of starting a new sync.
     */
    suspend fun eraseLocalData(cleanup: suspend () -> Unit) {
        context.dataStore.edit {
            it.clear()
            it[ERASURE_PENDING] = true
            it[SAMPLE_DATA_ENABLED] = false
            it[DEMO_SEED_COMPLETED] = true
        }
        cleanup()
        clearAfterErasure()
    }

    /** A deleted account must stay empty across restart, re-onboarding and background work. */
    suspend fun clearAfterErasure() {
        context.dataStore.edit {
            it.clear()
            it[SAMPLE_DATA_ENABLED] = false
            it[DEMO_SEED_COMPLETED] = true
        }
    }

    suspend fun clear() {
        context.dataStore.edit { it.clear() }
    }

    private companion object {
        val ERASURE_PENDING = booleanPreferencesKey("erasure_pending")
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val NOTIFICATION_PERMISSION_DENIED = booleanPreferencesKey("notification_permission_denied")
        val PLAN_SOURCE_DAY = longPreferencesKey("plan_source_day")
        val PLAN_SOURCE = stringPreferencesKey("plan_source")
        val VERDICT_DAY = longPreferencesKey("verdict_day")
        val VERDICT_SOURCE = stringPreferencesKey("verdict_source")
        val SAMPLE_DATA_ENABLED = booleanPreferencesKey("sample_data_enabled")
        val DEMO_SEED_COMPLETED = booleanPreferencesKey("demo_seed_completed")
        val PLAN_REMINDERS_ENABLED = booleanPreferencesKey("plan_reminders_enabled")
        val REMINDERS_OFFER_SETTLED = booleanPreferencesKey("reminders_offer_settled")
        val FIRST_OPEN_MILLIS = longPreferencesKey("first_open_millis")
        val LAST_REVIEW_PROMPT_MILLIS = longPreferencesKey("last_review_prompt_millis")
        val PLAN_MINUTES_PER_DAY = intPreferencesKey("plan_minutes_per_day")
        val PLAN_LIMITS_NOTE = stringPreferencesKey("plan_limits_note")
        val PLAN_BEDTIME_MINUTE = intPreferencesKey("plan_bedtime_minute")
        val PLAN_WAKE_MINUTE = intPreferencesKey("plan_wake_minute")
        val PLAN_AVOID = stringSetPreferencesKey("plan_avoid")
        val MORNING_REVEAL_PLAYED_DAY = longPreferencesKey("morning_reveal_played_day")
        val FEEL_DAY = longPreferencesKey("feel_day")
        val FEEL = stringPreferencesKey("feel")
        val LAST_GOAL_REVIEW_DAY = longPreferencesKey("last_goal_review_day")
        val REFLECTION_DISMISSED_DAY = longPreferencesKey("reflection_dismissed_day")
        val CALMER_THEME = booleanPreferencesKey("calmer_theme")
        val WALLPAPER_COLOURS = booleanPreferencesKey("wallpaper_colours")
    }
}

/**
 * Stored won't-do names back to options. A name this build doesn't know (an option renamed or
 * removed in an update) is dropped rather than crashing the read or guessing what it meant.
 */
internal fun avoidOptionsFrom(names: Set<String>?): Set<AvoidOption> =
    names.orEmpty().mapNotNull { name -> AvoidOption.entries.firstOrNull { it.name == name } }.toSet()
