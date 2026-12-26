package com.spartan.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.domain.engine.TrainingProfile
import com.spartan.domain.engine.VideoGuide
import com.spartan.domain.engine.VideoLibrary
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.SpartanSheet
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Radius
import com.spartan.ui.theme.Spacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Training activities: the user's own limits note from plan settings is shown back on these. */
private val LIMITS_NOTE_CATEGORIES = setOf(
    ActivityCategory.ZONE2, ActivityCategory.STRENGTH, ActivityCategory.MOBILITY, ActivityCategory.MOVEMENT, ActivityCategory.RECOVERY,
)

/**
 * One step: why, how, and every way to act on it. "Mark as done" and the ways to put it off stay in
 * reach under the text, however long the steps are; at large text only the main one does, so the
 * steps keep most of the screen. A step the day set aside can only be un-done or skipped.
 */
@Composable
internal fun ActivitySheet(
    activity: DailyActivity,
    setAside: Boolean,
    calendarIsStub: Boolean,
    trainingProfile: TrainingProfile,
    limitsNote: String,
    onDismiss: () -> Unit,
    onToggleDone: () -> Unit,
    onSchedule: () -> Unit,
    onSnooze: () -> Unit,
    onSkip: () -> Unit,
    onOpenMetric: (MetricType) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val done = activity.status == ActivityStatus.DONE
    val skipped = activity.status == ActivityStatus.SKIPPED
    val largeText = LocalDensity.current.fontScale > 1.3f
    SpartanSheet(
        activity.title, onDismiss,
        actions = {
            if (!setAside || done) {
                PrimaryButton(
                    stringResource(if (done) R.string.checkin_mark_not_done else R.string.checkin_mark_done), onToggleDone,
                    Modifier.fillMaxWidth(), icon = if (done) null else Icons.Rounded.Check,
                )
            }
            when {
                setAside -> if (!done && !skipped) {
                    TextButton(onSkip, Modifier.heightIn(min = MinTouchTarget)) { Text(stringResource(R.string.checkin_skip_today), style = MaterialTheme.typography.labelLarge) }
                }
                !largeText -> Later(onSchedule, onSnooze, onSkip)
            }
        },
    ) {
        Text(
            stringResource(R.string.daybreak_today_action, activity.estimatedMinutes, timeOfDayLabel(activity)),
            style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant,
        )
        val status = if (done) stringResource(R.string.checkin_completed) else statusLine(activity, calendarIsStub)
        status?.let { Text(it, Modifier.padding(top = Spacing.xs), style = MaterialTheme.typography.titleSmall, color = colors.onSurface) }
        if (setAside) {
            val note = if (done || skipped) R.string.checkin_recorded_gentle_note else R.string.checkin_set_aside_note
            Text(stringResource(note), Modifier.padding(vertical = Spacing.lg), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            return@SpartanSheet
        }
        Text(activity.whyItMatters, Modifier.padding(top = Spacing.lg), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
        if (activity.instructions.isNotEmpty()) Steps(activity.instructions)
        activity.safetyNote?.let {
            Text(it, Modifier.padding(top = Spacing.xl), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        if (activity.category in LIMITS_NOTE_CATEGORIES && limitsNote.isNotBlank()) LimitsNote(limitsNote)
        VideoLibrary.guideForActivity(activity.id, trainingProfile)?.let { VideoRow(it) }
        activity.relatedMetric?.let { metric ->
            TextButton(onClick = { onOpenMetric(metric) }, contentPadding = NoPadding, modifier = Modifier.padding(top = Spacing.sm).heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.checkin_open_metric, metric.label), style = MaterialTheme.typography.labelLarge)
            }
        }
        if (largeText) Later(onSchedule, onSnooze, onSkip)
    }
}

/** The ways to put a step off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Later(onSchedule: () -> Unit, onSnooze: () -> Unit, onSkip: () -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(top = Spacing.xs), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(R.string.checkin_find_time to onSchedule, R.string.checkin_snooze_hour to onSnooze, R.string.checkin_skip_today to onSkip).forEach { (label, action) ->
            TextButton(action, Modifier.heightIn(min = MinTouchTarget)) { Text(stringResource(label), style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** Every instruction at once, numbered, so nothing has to be swiped to while moving. A single one has no number. */
@Composable
private fun Steps(steps: List<String>) {
    Column(Modifier.padding(top = Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        steps.forEachIndexed { index, step ->
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                if (steps.size > 1) {
                    Text(
                        (index + 1).toString(), Modifier.widthIn(min = 16.dp),
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(step, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/**
 * The limits the user wrote in plan settings, shown back on training activities as they wrote
 * them — never interpreted, never turned into a training rule — with a clinician prompt.
 */
@Composable
private fun LimitsNote(note: String) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.padding(top = Spacing.lg).fillMaxWidth(), shape = RoundedCornerShape(Radius.tile), color = colors.surfaceContainer) {
        Row(Modifier.padding(Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.today_limits_note, note.trim().trimEnd('.')), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        }
    }
}

/** A matching public video. Nothing is fetched here: only a press leaves for YouTube. */
@Composable
private fun VideoRow(guide: VideoGuide) {
    val colors = MaterialTheme.colorScheme
    val spoken = stringResource(R.string.checkin_video_a11y, guide.title, guide.channel, guide.minutes)
    val shape = RoundedCornerShape(Radius.tile)
    Surface(
        shape = shape, color = colors.surfaceContainer,
        modifier = Modifier.padding(top = Spacing.lg).fillMaxWidth().clip(shape)
            .clickable(onClickLabel = stringResource(R.string.checkin_video_opens_youtube), onClick = videoClick(guide))
            .clearAndSetSemantics { contentDescription = spoken },
    ) {
        Row(Modifier.padding(Spacing.lg), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            Icon(Icons.Outlined.PlayCircle, contentDescription = null, tint = colors.primary, modifier = Modifier.size(28.dp))
            Column(Modifier.weight(1f)) {
                Text(guide.title, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                Text(stringResource(R.string.checkin_video_meta, guide.channel, guide.minutes), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** The catalog is local. Only an explicit tap opens a public watch URL in another app. */
internal fun openVideo(guide: VideoGuide, launch: (String) -> Unit): Boolean = try {
    launch(guide.url)
    true
} catch (_: IllegalArgumentException) {
    false // Compose maps an unresolved ACTION_VIEW to IllegalArgumentException.
} catch (_: android.content.ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

@Composable
internal fun videoClick(guide: VideoGuide): () -> Unit {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    return {
        if (!openVideo(guide, uriHandler::openUri)) {
            android.widget.Toast.makeText(context, R.string.video_unavailable, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

/** "Snoozed until 3:15 PM", "Scheduled for 5:30 PM (sample calendar)", … or null when nothing to say. */
@Composable
internal fun statusLine(activity: DailyActivity, calendarIsStub: Boolean): String? {
    val clock = clockFormatter()
    fun time(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime().format(clock)
    return when (activity.status) {
        ActivityStatus.SNOOZED -> when (val until = activity.snoozedUntilMillis) {
            null -> stringResource(R.string.checkin_snoozed)
            // Once the time passes the row is simply open again; the next sync marks it PLANNED.
            else -> if (until > System.currentTimeMillis()) stringResource(R.string.checkin_snoozed_until, time(until)) else null
        }
        ActivityStatus.SKIPPED -> stringResource(R.string.checkin_skipped_today)
        // A slot found against stub free/busy must say so: real-feeling artifacts from fake
        // availability are exactly what the provenance system exists to prevent.
        ActivityStatus.RESCHEDULED -> activity.scheduledEpochMinute?.let {
            if (calendarIsStub) stringResource(R.string.checkin_scheduled_for_sample, time(it * 60_000))
            else stringResource(R.string.checkin_scheduled_for, time(it * 60_000))
        } ?: stringResource(R.string.checkin_rescheduled)
        else -> null
    }
}

/** Clock times follow the device's 12/24-hour setting rather than assuming "h:mm a". */
@Composable
internal fun clockFormatter(): DateTimeFormatter {
    val context = LocalContext.current
    val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    return remember(pattern) { DateTimeFormatter.ofPattern(pattern, Locale.getDefault()) }
}

internal fun timeOfDayLabel(activity: DailyActivity): String =
    // ROOT for the ASCII enum constant; default locale only for the display titlecase.
    activity.bestTimeOfDay.name.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.getDefault()) }
