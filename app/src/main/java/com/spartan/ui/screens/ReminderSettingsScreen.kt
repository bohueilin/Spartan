package com.spartan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.data.local.ReminderEntity
import com.spartan.data.local.ReminderFrequency
import com.spartan.data.reminder.DIGEST_TIME
import com.spartan.data.reminder.EVENING_TIME
import com.spartan.ui.components.CheckFilterChip
import com.spartan.ui.components.ClockDialog
import com.spartan.ui.components.DetailPage
import com.spartan.ui.components.GroupRow
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SwitchRow
import com.spartan.ui.theme.Spacing

/**
 * When Spartan may send a notification: the plan's own two, then two at times the person sets. Every
 * switch says when it comes, and every change is saved at once.
 */
@Composable
fun ReminderSettingsScreen(
    onBack: () -> Unit,
    state: MainUiState,
    onPlanRemindersChange: (Boolean) -> Unit,
    onSave: (ReminderEntity) -> Unit,
) {
    val denied = state.notificationDenied
    DetailPage(stringResource(R.string.reminders_title), onBack, intro = stringResource(R.string.reminders_intro).takeUnless { denied }) {
        if (denied) SafetyBanner(stringResource(R.string.reminders_notifications_denied))
        RowGroup {
            val clock = clockFormatter()
            SwitchRow(
                stringResource(R.string.reminders_plan_title), state.planRemindersEnabled, onPlanRemindersChange,
                stringResource(R.string.reminders_plan_detail, DIGEST_TIME.format(clock), EVENING_TIME.format(clock)),
            )
        }
        ReminderGroup(
            state.reminders.firstOrNull { it.id == "exercise" } ?: ReminderEntity("exercise", "", "", hour = 8, minute = 0, enabled = false),
            stringResource(R.string.reminders_exercise_title), stringResource(R.string.reminders_exercise_body), onSave,
        )
        ReminderGroup(
            state.reminders.firstOrNull { it.id == "logging" } ?: ReminderEntity("logging", "", "", hour = 20, minute = 30, enabled = false),
            stringResource(R.string.reminders_logging_title), stringResource(R.string.reminders_logging_body), onSave,
        )
    }
}

/**
 * One reminder. [title] and [body] are what the notification says. Its time and days can be changed
 * while it is on, so a change can never be what turns it on.
 */
@Composable
private fun ReminderGroup(reminder: ReminderEntity, title: String, body: String, onSave: (ReminderEntity) -> Unit) {
    var showClock by rememberSaveable { mutableStateOf(false) }
    val minute = reminder.hour * 60 + reminder.minute

    fun save(changed: ReminderEntity) = onSave(changed.copy(title = title, body = body, updatedAtMillis = System.currentTimeMillis()))

    RowGroup {
        SwitchRow(
            title, reminder.enabled, { save(reminder.copy(enabled = it)) },
            stringResource(R.string.reminders_when, minuteLabel(minute, clockFormatter()), daysLabel(reminder.daysOfWeekMask)),
        )
        if (reminder.enabled) {
            GroupRow(
                stringResource(R.string.reminders_time), onClick = { showClock = true },
                onClickLabel = stringResource(R.string.reminders_change_a11y, title),
                trailing = {
                    Text(
                        stringResource(R.string.reminders_change), Modifier.clearAndSetSemantics {},
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
                    )
                },
            )
            RepeatRow(reminder.frequency) { save(reminder.copy(frequency = it, daysOfWeekMask = daysMaskFor(it, reminder.daysOfWeekMask))) }
        }
    }
    if (showClock) {
        ClockDialog(
            stringResource(R.string.reminders_clock_title), minute,
            onPick = {
                save(reminder.copy(hour = it / 60, minute = it % 60))
                showClock = false
            },
            onDismiss = { showClock = false },
        )
    }
}

/** The days, one choice of a set. Days of someone's own cannot be picked here, so Custom shows only when saved. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepeatRow(chosen: ReminderFrequency, onChoose: (ReminderFrequency) -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(4.dp))
            .padding(horizontal = Spacing.xl, vertical = Spacing.md),
    ) {
        Text(stringResource(R.string.reminders_repeat), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ReminderFrequency.entries.filter { it != ReminderFrequency.CUSTOM_DAYS || it == chosen }.forEach { option ->
                val label = when (option) {
                    ReminderFrequency.DAILY -> R.string.reminders_frequency_daily
                    ReminderFrequency.WEEKDAYS -> R.string.reminders_frequency_weekdays
                    ReminderFrequency.WEEKENDS -> R.string.reminders_frequency_weekends
                    ReminderFrequency.CUSTOM_DAYS -> R.string.reminders_frequency_custom
                }
                CheckFilterChip(stringResource(label), option == chosen, onClick = { onChoose(option) })
            }
        }
    }
}

private fun daysMaskFor(frequency: ReminderFrequency, customMask: Int): Int = when (frequency) {
    ReminderFrequency.DAILY -> EVERY_DAY
    ReminderFrequency.WEEKDAYS -> WEEKDAYS
    ReminderFrequency.WEEKENDS -> WEEKENDS
    ReminderFrequency.CUSTOM_DAYS -> customMask
}
