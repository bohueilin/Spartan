package com.spartan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.domain.engine.MetricGlossary
import com.spartan.domain.engine.PressureWindow
import com.spartan.domain.engine.SexAtBirth
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.StressPatterns
import com.spartan.domain.engine.Trend
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.CheckFilterChip
import com.spartan.ui.components.ClockDialog
import com.spartan.ui.components.DetailPage
import com.spartan.ui.components.GroupRow
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SecondaryButton
import com.spartan.ui.components.SpartanSheet
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Spacing
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/*
 * What is set once and seldom looked at again: the hours that are usually tense, and who the plan is
 * for. Readings are shown against the person's own history, never against other people's.
 */

/**
 * The hours of the week that are usually tense. The page promises only the nudge that really comes:
 * the app sets it up when it is opened, and it needs notifications on.
 */
@Composable
fun PressureWindowsScreen(
    state: MainUiState,
    onAddWindow: (Int, Int, Int, String) -> Unit,
    onRemoveWindow: (String) -> Unit,
    onBack: () -> Unit,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    val lead = StressPatterns.PRE_WINDOW_LEAD_MINUTES
    DetailPage(
        stringResource(R.string.you_windows), onBack,
        intro = stringResource(R.string.coach_windows_intro, pluralStringResource(R.plurals.you_windows_lead, lead, lead)),
    ) {
        if (state.pressureWindows.isEmpty()) {
            Text(stringResource(R.string.you_windows_example), style = MaterialTheme.typography.bodyLarge)
        } else {
            RowGroup {
                state.pressureWindows.forEach { window -> key(window.id) { WindowRow(window, onRemove = { onRemoveWindow(window.id) }) } }
            }
        }
        SecondaryButton(stringResource(R.string.you_window_add), { adding = true }, Modifier.fillMaxWidth())
        Text(stringResource(R.string.you_windows_conditions), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (adding) {
        AddWindowSheet(
            onAdd = { days, start, end, name ->
                onAddWindow(days, start, end, name)
                adding = false
            },
            onDismiss = { adding = false },
        )
    }
}

/** One window: its name, or its days when it has none, and when it is. Removing it asks first, because nothing brings it back. */
@Composable
private fun WindowRow(window: PressureWindow, onRemove: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val clock = clockFormatter()
    val days = daysLabel(window.daysOfWeekMask).replaceFirstChar { it.uppercase() }
    val hours = stringResource(R.string.you_window_hours, minuteLabel(window.startMinuteOfDay, clock), minuteLabel(window.endMinuteOfDay, clock))
    val name = window.label.ifBlank { "$days $hours" }
    val spokenRemove = stringResource(R.string.you_window_remove_a11y, name)
    val remove = @Composable {
        WordButton(stringResource(R.string.coach_window_remove), { asking = true }, Modifier.semantics { contentDescription = spokenRemove })
    }
    // Large text needs the whole width for the words, so the button goes under them.
    val beside = LocalDensity.current.fontScale <= 1.3f
    Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(4.dp))) {
        GroupRow(
            window.label.ifBlank { days }, Modifier.semantics(mergeDescendants = true) {},
            subtitle = if (window.label.isBlank()) hours else "$days $hours",
            trailing = remove.takeIf { beside },
        )
        if (!beside) Box(Modifier.padding(start = Spacing.xl, bottom = Spacing.sm)) { remove() }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.you_window_remove_ask, name)) },
            confirmButton = {
                TextButton({
                    asking = false
                    onRemove()
                }) { Text(stringResource(R.string.coach_window_remove)) }
            },
            dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddWindowSheet(onAdd: (days: Int, start: Int, end: Int, name: String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var days by rememberSaveable { mutableIntStateOf(0) }
    var start by rememberSaveable { mutableIntStateOf(11 * 60) }
    var end by rememberSaveable { mutableIntStateOf(12 * 60) }
    val missing = when {
        days == 0 -> stringResource(R.string.you_window_needs_day)
        end <= start -> stringResource(R.string.you_window_needs_end)
        else -> ""
    }
    SpartanSheet(
        stringResource(R.string.you_window_add), onDismiss,
        actions = {
            // The line keeps its height when it is empty, so the days do not move under a finger.
            Text(
                missing, Modifier.padding(bottom = Spacing.sm).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrimaryButton(stringResource(R.string.coach_window_add), { onAdd(days, start, end, name) }, Modifier.fillMaxWidth(), enabled = missing.isEmpty())
        },
    ) {
        OutlinedTextField(
            value = name, onValueChange = { name = it },
            label = { Text(stringResource(R.string.you_window_name)) },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(top = Spacing.md), singleLine = true,
        )
        FlowRow(Modifier.padding(vertical = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            DayOfWeek.entries.forEach { day ->
                val bit = 1 shl day.ordinal
                CheckFilterChip(day.getDisplayName(TextStyle.SHORT, Locale.getDefault()), days and bit != 0, onClick = { days = days xor bit })
            }
        }
        RowGroup {
            WindowTimeRow(stringResource(R.string.you_window_starts), start) { start = it }
            // Midnight as an end is the end of the day, not its beginning.
            WindowTimeRow(stringResource(R.string.you_window_ends), end) { end = if (it == 0) 24 * 60 else it }
        }
    }
}

@Composable
private fun WindowTimeRow(title: String, minute: Int, onPick: (Int) -> Unit) {
    var showClock by rememberSaveable { mutableStateOf(false) }
    GroupRow(
        title, onClick = { showClock = true }, onClickLabel = stringResource(R.string.reminders_change),
        trailing = { Text(minuteLabel(minute, clockFormatter()), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) },
    )
    if (showClock) {
        ClockDialog(
            title, minute % (24 * 60),
            onPick = {
                onPick(it)
                showClock = false
            },
            onDismiss = { showClock = false },
        )
    }
}

/** No row opens this page: it is kept for back stacks saved with it. It never shows population ranges. */
@Composable
fun HealthyRangesScreen(
    state: MainUiState,
    onSaveDemographics: (Int?, SexAtBirth) -> Unit,
    onMetricClick: (MetricType) -> Unit,
    onBack: () -> Unit,
) {
    DetailPage(stringResource(R.string.you_ranges), onBack, intro = stringResource(R.string.coach_ranges_intro)) {
        RowGroup {
            listOf(
                MetricType.RESTING_HEART_RATE, MetricType.HRV_RMSSD, MetricType.SLEEP_DURATION, MetricType.SLEEP_PERFORMANCE, MetricType.RECOVERY_SCORE,
            ).forEach { metric ->
                val signal = SignalEngine.signal(metric, state.readings)
                val yours = signal?.latest?.let { stringResource(R.string.coach_range_yours, formatMetricValue(it, metric)) } ?: stringResource(R.string.daybreak_today_no_reading)
                // Large text needs the whole width for the words, so the value joins them.
                val beside = LocalDensity.current.fontScale <= 1.3f
                val history = signal?.let { listOfNotNull(normalRangeLabel(it), trendLabel(it)) }.orEmpty()
                GroupRow(
                    metric.label, subtitle = (if (beside) history else listOf(yours) + history).joinToString("\n").ifEmpty { null },
                    onClick = { onMetricClick(metric) }, onClickLabel = stringResource(R.string.checkin_open_activity, metric.label),
                    trailing = if (beside) { { Text(yours, style = MaterialTheme.typography.labelLarge) } } else null,
                )
            }
        }
        Text(stringResource(R.string.wellness_professional_prompt), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun trendLabel(signal: Signal): String? {
    val days = MetricGlossary.trendSpanDays(signal, 7)
    val words = when (MetricGlossary.trend(signal, 7)) {
        Trend.RISING -> R.plurals.glossary_trend_rising
        Trend.FALLING -> R.plurals.glossary_trend_falling
        Trend.STEADY -> R.plurals.glossary_trend_steady
        Trend.LEARNING -> return null
    }
    return pluralStringResource(words, days, days).replaceFirstChar { it.uppercase() }
}

/** Days as bits, Monday first, the way reminders and windows store them. */
internal const val EVERY_DAY = 0b1111111
internal const val WEEKDAYS = 0b0011111
internal const val WEEKENDS = 0b1100000

/** The days of a mask in words, to go inside a line: "every day", "weekdays", "Mon, Wed". */
@Composable
internal fun daysLabel(mask: Int): String = when (mask) {
    EVERY_DAY -> stringResource(R.string.days_all)
    WEEKDAYS -> stringResource(R.string.days_week)
    WEEKENDS -> stringResource(R.string.days_weekend)
    else -> DayOfWeek.entries.filter { mask and (1 shl it.ordinal) != 0 }.joinToString { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
}

/**
 * Everything about the person in one place, all of it optional. A photo is saved as soon as it is
 * chosen or removed; the rest waits for Save.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileSheet(
    state: MainUiState,
    onSave: (String, Double?, Int?, SexAtBirth) -> Unit,
    onDismiss: () -> Unit,
    onPickPhoto: () -> Unit = {},
    onRemovePhoto: () -> Unit = {},
) {
    var name by rememberSaveable { mutableStateOf(state.profileName.orEmpty()) }
    var height by rememberSaveable { mutableStateOf(state.profile?.heightCm?.toString()?.removeSuffix(".0").orEmpty()) }
    var age by rememberSaveable { mutableStateOf(state.userAgeYears?.toString().orEmpty()) }
    var sex by rememberSaveable { mutableStateOf(state.userSexAtBirth) }
    val heightCm = height.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
    val ageYears = age.toIntOrNull()?.takeIf { it in 13..100 }
    val heightError = height.isNotBlank() && heightCm == null
    val ageError = age.isNotBlank() && ageYears == null
    SpartanSheet(
        stringResource(R.string.coach_profile_sheet_title), onDismiss,
        actions = {
            PrimaryButton(
                stringResource(R.string.coach_profile_save), { onSave(name.trim(), heightCm, ageYears, sex) },
                Modifier.fillMaxWidth(), enabled = !ageError && !heightError,
            )
        },
    ) {
        PhotoSettings(state, onPickPhoto, onRemovePhoto)
        Text(
            stringResource(R.string.coach_profile_sheet_body),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // A label in large text takes two lines, and the upper one stands above its field.
        val gap = if (LocalDensity.current.fontScale > 1.3f) Spacing.section else Spacing.md
        Column(Modifier.padding(top = gap), verticalArrangement = Arrangement.spacedBy(gap)) {
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text(stringResource(R.string.onboarding_name_label)) },
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            OutlinedTextField(
                value = height, onValueChange = { height = it },
                label = { Text(stringResource(R.string.onboarding_height_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                isError = heightError,
                supportingText = if (heightError) { { Text(stringResource(R.string.profile_height_error)) } } else null,
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            OutlinedTextField(
                value = age, onValueChange = { age = it },
                label = { Text(stringResource(R.string.coach_profile_age)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                isError = ageError,
                supportingText = { Text(stringResource(if (ageError) R.string.profile_age_error else R.string.you_age_use)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
        }
        Text(stringResource(R.string.you_sex), Modifier.padding(top = Spacing.md, bottom = Spacing.xs), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            CheckFilterChip(stringResource(R.string.coach_sex_female), sex == SexAtBirth.FEMALE, onClick = { sex = SexAtBirth.FEMALE })
            CheckFilterChip(stringResource(R.string.coach_sex_male), sex == SexAtBirth.MALE, onClick = { sex = SexAtBirth.MALE })
            CheckFilterChip(stringResource(R.string.coach_sex_unspecified), sex == SexAtBirth.UNSPECIFIED, onClick = { sex = SexAtBirth.UNSPECIFIED })
        }
    }
}

/** A text button without padding, so its words line up with the words around it. Square, so no corner cuts a letter off. */
@Composable
private fun WordButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick, modifier.heightIn(min = MinTouchTarget), enabled, RectangleShape, contentPadding = PaddingValues(0.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** The photo, what can be done with it, and one line that says where it stays or what is happening to it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotoSettings(state: MainUiState, onPick: () -> Unit, onRemove: () -> Unit) {
    val photo = state.profilePhoto
    Row(
        Modifier.fillMaxWidth().padding(vertical = Spacing.xl),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        ProfilePhoto(state, 72.dp)
        Column(Modifier.weight(1f)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xl)) {
                WordButton(stringResource(if (photo.hasSavedPhoto) R.string.profile_photo_change else R.string.profile_photo_add), onPick, enabled = !photo.isWorking)
                if (photo.hasSavedPhoto) WordButton(stringResource(R.string.profile_photo_remove), onRemove, enabled = !photo.isWorking)
            }
            Text(
                stringResource(
                    when {
                        photo.isWorking -> R.string.profile_photo_working
                        photo.hasError -> R.string.profile_photo_error
                        else -> R.string.profile_photo_local
                    },
                ),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
