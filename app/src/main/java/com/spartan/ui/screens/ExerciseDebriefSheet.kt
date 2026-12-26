package com.spartan.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import com.spartan.R
import com.spartan.domain.model.DailyActivity
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SpartanSheet
import com.spartan.ui.components.SpartanSlider
import com.spartan.ui.components.SwitchRow
import com.spartan.ui.theme.Spacing
import kotlin.math.roundToInt

/**
 * How a training activity went, asked right after it is checked off. The answers feed the coaching
 * rules: pain, or repeated hard effort, makes next week's plan gentler. Optional: the activity is
 * already recorded as done, so "Skip" costs nothing.
 */
@Composable
fun ExerciseDebriefSheet(
    activity: DailyActivity,
    alreadyLoggedToday: Boolean,
    onSave: (minutes: Int, rpe: Int, pain: Boolean) -> Unit,
    onSkip: () -> Unit,
) {
    var minutes by rememberSaveable(activity.id) { mutableStateOf(activity.estimatedMinutes.toString()) }
    var effort by rememberSaveable(activity.id) { mutableFloatStateOf(5f) }
    var pain by rememberSaveable(activity.id) { mutableStateOf(false) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    SpartanSheet(
        stringResource(R.string.debrief_title), onSkip,
        actions = {
            SheetActions(
                stringResource(R.string.debrief_save),
                { onSave(minutes.toIntOrNull() ?: activity.estimatedMinutes, effort.roundToInt(), pain) },
                stringResource(R.string.debrief_skip), onSkip,
            )
        },
    ) {
        Lead(activity.title)

        // TalkBack hears the name and the number from the slider, so the words above it stay silent.
        Text(
            stringResource(R.string.debrief_effort, effort.roundToInt()),
            Modifier.padding(top = Spacing.xl).clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium,
        )
        val effortName = stringResource(R.string.a11y_effort_slider)
        SpartanSlider(
            effort, { effort = it }, valueRange = 1f..10f, steps = 8,
            modifier = Modifier.semantics { contentDescription = effortName; stateDescription = effort.roundToInt().toString() },
        )
        val ends = stringResource(R.string.debrief_effort_ends_a11y)
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = ends }, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.debrief_effort_easy), style = MaterialTheme.typography.bodySmall, color = quiet)
            Text(stringResource(R.string.debrief_effort_hard), style = MaterialTheme.typography.bodySmall, color = quiet)
        }

        RowGroup(Modifier.padding(top = Spacing.xl)) { SwitchRow(stringResource(R.string.workout_pain_label), pain, { pain = it }) }
        Note(stringResource(R.string.debrief_note))

        OutlinedTextField(
            minutes, { minutes = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth().padding(top = Spacing.lg),
            label = { Text(stringResource(R.string.debrief_minutes)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
        )
        if (alreadyLoggedToday) Note(stringResource(R.string.workout_already_logged, workoutTypeLabel(workoutTypeFor(activity.category)).lowercase()))
    }
}
