package com.spartan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import com.spartan.R
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.engine.todaysSessions
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.PlannedWorkout
import com.spartan.domain.model.WorkoutType
import com.spartan.ui.components.DetailScaffold
import com.spartan.ui.components.GroupRow
import com.spartan.ui.components.PageGutter
import com.spartan.ui.components.PageWidth
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SecondaryButton
import com.spartan.ui.components.SpartanSheet
import com.spartan.ui.components.SpartanSlider
import com.spartan.ui.components.SwitchRow
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.todayColor
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The weekly plan: a row for each day, today's marked. Today's row holds today's real plan, the same
 * one the Today tab shows, and leads there. Another day opens to its usual sessions, where their minutes
 * change and one of them can be logged. The page ends with what to do about pain.
 */
@Composable
fun TrainingWeekScreen(
    state: MainUiState,
    onEditMinutes: (String, Int) -> Unit,
    onComplete: (PlannedWorkout) -> Unit,
    onOpenToday: () -> Unit,
    onBack: () -> Unit,
    today: LocalDate = rememberCurrentDay(),
) {
    val plan = state.weeklyPlan
    val days = plan?.workouts.orEmpty().groupBy { it.dayOfWeek }
    var openDay by rememberSaveable { mutableStateOf<DayOfWeek?>(null) }
    val gentle = state.todayActivities.isGentlePlan()
    // The week's focus may be to add a little, which a gentle day never asks for. After pain it is gentle too.
    val focusFits = !gentle || state.todayActivities.any { it.ruleId == RuleIds.PAIN_DELOAD }

    DetailScaffold(stringResource(R.string.plan_title), onBack, intro = plan?.focus?.takeIf { it.isNotBlank() && focusFits }) {
        if (plan == null) {
            item { TabLoadingSkeleton() }
            return@DetailScaffold
        }
        item {
            RowGroup {
                days.forEach { (day, sessions) ->
                    val isToday = day == today.dayOfWeek
                    DayRow(day, if (isToday) todayInWords(state, today) else sessionsInWords(sessions), isToday, onOpen = { openDay = day })
                }
            }
        }
        item {
            Text(
                stringResource(if (gentle) R.string.progress_plan_note_gentle else R.string.progress_plan_note),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (plan.safetyNote.isNotBlank()) item { SafetyBanner(plan.safetyNote) }
    }

    openDay?.let { day ->
        SpartanSheet(day.inFull(), onDismiss = { openDay = null }) {
            val isToday = day == today.dayOfWeek
            if (isToday) TodaysSessions(state, onOpenToday = { openDay = null; onOpenToday() })
            // Today's own plan stands in for the usual session. The weekly review is not in it, so it stays.
            days[day].orEmpty().filter { !isToday || it.type == WorkoutType.REVIEW }.forEach { workout ->
                PlannedSession(
                    workout,
                    onEditMinutes = { onEditMinutes("${workout.day}-${workout.type.name}", it) },
                    onLog = { minutes -> openDay = null; onComplete(workout.copy(minutes = minutes)) },
                )
            }
        }
    }
}

internal fun DayOfWeek.inFull(): String = getDisplayName(TextStyle.FULL, Locale.getDefault())

/** A day and what it holds. Today's lies on the pale band and says so, beside the sun's dot. */
@Composable
private fun DayRow(day: DayOfWeek, words: String, isToday: Boolean, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    // Large text leaves "Today" no room at the end of the row, so it starts the second line instead.
    val todayAtEnd = isToday && LocalDensity.current.fontScale <= 1.3f
    val todayMark = @Composable {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(todayColor(), CircleShape))
            Text(stringResource(R.string.chart_today), style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
        }
    }
    GroupRow(
        day.inFull(),
        if (isToday) Modifier.background(colors.primaryContainer, RoundedCornerShape(4.dp)) else Modifier,
        subtitle = if (isToday && !todayAtEnd) stringResource(R.string.progress_plan_today, words) else words.replaceFirstChar { it.uppercase() },
        onClick = onOpen,
        onClickLabel = stringResource(R.string.checkin_open_activity, day.inFull()),
        trailing = todayMark.takeIf { todayAtEnd },
    )
}

/** Today's steps, named and timed as on Today, where they are done and checked off. */
@Composable
private fun TodaysSessions(state: MainUiState, onOpenToday: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val steps = state.todayActivities.todaysSessions()
    if (steps.isEmpty()) {
        Text(
            todayWithoutSessions(state).replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.padding(top = Spacing.lg),
        )
    }
    steps.forEach { step ->
        Column(Modifier.padding(top = Spacing.xxl)) {
            Text(step.title, style = MaterialTheme.typography.titleLarge, color = colors.onSurface, modifier = Modifier.semantics { heading() })
            Text(
                stringResource(if (step.status == ActivityStatus.DONE) R.string.progress_plan_done else R.string.insights_minutes, step.estimatedMinutes),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
            )
            Text(step.whyItMatters, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface, modifier = Modifier.padding(top = Spacing.xs))
        }
    }
    PrimaryButton(stringResource(R.string.progress_plan_open_today), onOpenToday, Modifier.fillMaxWidth().padding(top = Spacing.xl))
}

/** One usual session of the open day: how hard, how to do it, its minutes, and a button that logs it. */
@Composable
private fun PlannedSession(workout: PlannedWorkout, onEditMinutes: (Int) -> Unit, onLog: (Int) -> Unit) {
    // Kept here while the day is open: a saved plan comes back a moment later, and quick presses must not wait for it.
    var minutes by remember(workout.day) { mutableIntStateOf(workout.minutes) }
    val colors = MaterialTheme.colorScheme
    val name = workoutTypeLabel(workout.type)
    Column(Modifier.padding(top = Spacing.xxl)) {
        Text(name, style = MaterialTheme.typography.titleLarge, color = colors.onSurface, modifier = Modifier.semantics { heading() })
        Text(workout.intensity, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Text(workout.guidance, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface, modifier = Modifier.padding(top = Spacing.xs))
        Row(
            Modifier.fillMaxWidth().padding(vertical = Spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.insights_minutes, minutes), style = MaterialTheme.typography.headlineSmall, color = colors.onSurface,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            )
            MinuteSteps(name.lowercase(), minutes, 5..180) { minutes = it; onEditMinutes(it) }
        }
        val log = stringResource(R.string.progress_plan_log)
        val spoken = stringResource(R.string.progress_plan_log_a11y, name.lowercase())
        SecondaryButton(log, { onLog(minutes) }, Modifier.fillMaxWidth().semantics { contentDescription = spoken })
    }
}

/** Five minutes less, five more. A button is off only when pressing it would change nothing. */
@Composable
private fun MinuteSteps(session: String, minutes: Int, range: IntRange, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    listOf(
        Triple(Icons.Outlined.Remove, R.string.plan_minus_a11y, (minutes - 5).coerceIn(range)),
        Triple(Icons.Outlined.Add, R.string.plan_plus_a11y, (minutes + 5).coerceIn(range)),
    ).forEach { (icon, spoken, next) ->
        FilledTonalIconButton({ onChange(next) }, modifier.size(MinTouchTarget), enabled = next != minutes) {
            Icon(icon, contentDescription = stringResource(spoken, session))
        }
    }
}

/**
 * Logging a session that was done: how long, how hard and whether anything hurt. The last two decide
 * how gentle next week is, so both are always on the page and always named.
 */
@Composable
fun WorkoutCompletionScreen(
    type: WorkoutType,
    planned: Int,
    alreadyLoggedToday: Boolean,
    onSave: (WorkoutType, Int, Int, Int, Boolean) -> Unit,
    onDone: () -> Unit,
) {
    var typedMinutes by rememberSaveable { mutableStateOf(planned.toString()) }
    var effort by rememberSaveable { mutableFloatStateOf(5f) }
    var pain by rememberSaveable { mutableStateOf(false) }
    val minutes = typedMinutes.toIntOrNull() ?: 0
    val session = workoutTypeLabel(type).lowercase()

    DetailScaffold(
        stringResource(R.string.progress_log_title, session),
        onBack = onDone,
        intro = if (alreadyLoggedToday) stringResource(R.string.workout_already_logged, session) else null,
        bottomBar = {
            PrimaryButton(
                stringResource(R.string.debrief_save),
                // The page can still be pressed while it fades out: a second press must not log twice.
                dropUnlessResumed { onSave(type, planned, minutes, effort.roundToInt(), pain); onDone() },
                // As wide as the page above it, also where the window is wider than the page.
                Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = PageWidth - PageGutter * 2).fillMaxWidth(),
            )
        },
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    typedMinutes,
                    onValueChange = { typedMinutes = it.filter(Char::isDigit).take(3) },
                    label = { Text(stringResource(R.string.debrief_minutes)) },
                    textStyle = MaterialTheme.typography.headlineMedium,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    modifier = Modifier.weight(1f),
                )
                // The field is not read out while a button changes it, so the buttons carry the number.
                val now = stringResource(R.string.insights_minutes, minutes)
                // The field keeps 8sp over its outline for the label: the buttons line up with the outline.
                val labelRoom = with(LocalDensity.current) { 8.sp.toDp() }
                MinuteSteps(session, minutes, 0..999, Modifier.padding(top = labelRoom).semantics { stateDescription = now }) { typedMinutes = it.toString() }
            }
        }
        item { EffortSlider(effort) { effort = it } }
        item { RowGroup { SwitchRow(stringResource(R.string.workout_pain_label), pain, { pain = it }) } }
    }
}

/** How hard it was, 1 to 10. The number stands in view above the slider and is heard from the slider itself. */
@Composable
private fun EffortSlider(effort: Float, onChange: (Float) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val name = stringResource(R.string.a11y_effort_slider)
    val value = stringResource(R.string.progress_log_effort_value, effort.roundToInt())
    Column(Modifier.padding(vertical = Spacing.lg)) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.progress_log_effort), style = type.titleMedium, color = colors.onSurface)
            Text(value, style = type.titleMedium, color = colors.onSurface)
        }
        SpartanSlider(
            effort, onChange, valueRange = 1f..10f, steps = 8,
            modifier = Modifier.semantics { contentDescription = name; stateDescription = value },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.progress_log_effort_low), style = type.bodySmall, color = colors.onSurfaceVariant)
            Text(stringResource(R.string.progress_log_effort_high), style = type.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

/** What each kind of session is called, in the daily plan's own words. */
internal fun workoutTypeLabel(type: WorkoutType): String = when (type) {
    WorkoutType.ZONE_2 -> "Steady cardio"
    WorkoutType.STRENGTH -> "Strength"
    WorkoutType.MOBILITY -> "Mobility"
    WorkoutType.RECOVERY -> "Recovery"
    WorkoutType.REVIEW -> "Weekly review"
}

/** The plan names its days "Mon" to "Sat", then "Sun AM" and "Sun PM". */
internal val PlannedWorkout.dayOfWeek: DayOfWeek
    get() = DayOfWeek.entries.first { it.name.startsWith(day.take(3), ignoreCase = true) }

/** A usual day's sessions, to follow other words: "steady cardio, 35 min", or "recovery 20 min, weekly review 15 min". */
@Composable
internal fun sessionsInWords(sessions: List<PlannedWorkout>): String =
    namesAndMinutes(sessions.map { workoutTypeLabel(it.type) to it.minutes })

/**
 * What today holds, to follow "Today:", in the words of the Today tab. A weekly review due today is
 * named too, since it belongs to the week and not to the day's plan.
 */
@Composable
internal fun todayInWords(state: MainUiState, today: LocalDate): String {
    val steps = state.todayActivities.todaysSessions()
    if (steps.isEmpty() || state.todayActivities.isGentlePlan()) return todayWithoutSessions(state)
    val review = state.weeklyPlan?.workouts.orEmpty().filter { it.type == WorkoutType.REVIEW && it.dayOfWeek == today.dayOfWeek }
    return namesAndMinutes(steps.map { it.title to it.estimatedMinutes } + review.map { workoutTypeLabel(it.type) to it.minutes })
}

/** The weekly plan's line on Progress and You. Null until today's plan is ready. */
@Composable
internal fun weeklyPlanLine(state: MainUiState, today: LocalDate): String? = when {
    state.todayActivities.isEmpty() -> null
    state.todayActivities.isGentlePlan() -> stringResource(R.string.progress_plan_gentle)
    else -> stringResource(R.string.progress_plan_today, todayInWords(state, today))
}

/** Why today names no session: its plan is not ready, it stays gentle, or its sessions were skipped. */
@Composable
private fun todayWithoutSessions(state: MainUiState): String = stringResource(
    when {
        state.todayActivities.isEmpty() -> R.string.progress_plan_not_ready
        state.todayActivities.isGentlePlan() -> R.string.progress_plan_stays_gentle
        else -> R.string.progress_plan_no_session
    },
)

@Composable
private fun namesAndMinutes(sessions: List<Pair<String, Int>>): String {
    val pattern = if (sessions.size == 1) R.string.progress_session else R.string.progress_session_of_two
    return sessions.map { (name, minutes) -> stringResource(pattern, name.replaceFirstChar { it.lowercase() }, minutes) }.joinToString(", ")
}
