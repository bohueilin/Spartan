package com.spartan.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.BedtimePlan
import com.spartan.domain.engine.SleepPlanner
import com.spartan.domain.engine.SuggestedAction
import com.spartan.domain.engine.formatHoursMinutes
import com.spartan.domain.engine.isGentleGuidance
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.TimeOfDay
import com.spartan.ui.components.CompletionCheck
import com.spartan.ui.components.Landscape
import com.spartan.ui.components.SecondaryButton
import com.spartan.ui.components.pageGutter
import com.spartan.ui.components.pressShape
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.nightColors
import com.spartan.ui.theme.nightScene
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** The open-steps target inside the one highlighted step, distinct from its checkbox. */
internal const val TODAY_PRIMARY_TAG = "today-primary"

/** Each stop's 28dp circle sits on the page's gutter, so its 48dp target starts this far outside it. */
private val Outdent = 10.dp

/** The middle of that target, where the day's line runs. */
private val LineX = 24.dp

/** Where a stop's words start. */
private val WordsX = 54.dp

/** Where the circle's middle is below the top of a stop, level with the first line of its title. */
private val CircleY = 24.dp

/** The same for the highlighted step, whose title starts lower, inside its card. */
private val CardCircleY = 34.dp

internal val NoPadding = PaddingValues(0.dp)

/** Sleep debt below this is noise, not worth a line of its own (the same cut-off as WhyTodayEngine). */
private const val DEBT_WORTH_MENTIONING_HOURS = 0.25

/** The day's line behind a row: one colour down to [circle] and one from there on. Transparent is no line. */
private fun Modifier.dayLine(above: Color, below: Color = above, circle: Dp = 0.dp): Modifier = drawBehind {
    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - LineX.toPx() else LineX.toPx()
    val y = circle.toPx()
    drawLine(above, Offset(x, 0f), Offset(x, y), 2.dp.toPx())
    drawLine(below, Offset(x, y), Offset(x, size.height), 2.dp.toPx())
}

/** The line past a stop: teal once it is done, so the day's progress is one unbroken run of teal. */
@Composable
internal fun lineAfter(stop: DailyActivity?): Color = when (stop?.status) {
    null -> Color.Transparent
    ActivityStatus.DONE -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.outlineVariant
}

/** Which part of the day a stop belongs to, as the heading above its first one. */
@StringRes
internal fun dayPart(activity: DailyActivity): Int = if (activity.isGentleGuidance) R.string.today_part_first else when (activity.bestTimeOfDay) {
    TimeOfDay.MORNING -> R.string.today_part_morning
    TimeOfDay.MIDDAY -> R.string.today_part_midday
    TimeOfDay.AFTERNOON -> R.string.today_part_afternoon
    TimeOfDay.ANYTIME -> R.string.today_part_anytime
    TimeOfDay.EVENING -> R.string.today_part_evening
}

/**
 * The name of the next few stops. The day's count sits beside the first one, and is read out again
 * whenever it changes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DayHeading(@StringRes part: Int, plan: List<DailyActivity>?, line: Color) {
    FlowRow(
        Modifier.pageGutter(Outdent).fillMaxWidth().dayLine(line)
            .padding(start = WordsX, top = if (plan == null) Spacing.lg else Spacing.xs, bottom = Spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            stringResource(part), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() },
        )
        if (plan != null) {
            val done = plan.count { it.status == ActivityStatus.DONE }
            val minutes = plan.filter { it.status != ActivityStatus.SKIPPED }.sumOf { it.estimatedMinutes }
            val completed = stringResource(R.string.checkin_progress_a11y, done, plan.size)
            Text(
                stringResource(R.string.daybreak_today_count, done, plan.size, minutes),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                    stateDescription = completed
                },
            )
        }
    }
}

/**
 * One stop on the day's line: its check, and beside it the words that open its steps. The two are
 * separate targets, so opening a step never ticks it off. The [next] one is the only raised card on
 * the page. A stop set aside keeps its place but has no check.
 */
@Composable
internal fun DayStop(
    activity: DailyActivity,
    previous: DailyActivity?,
    setAside: Boolean,
    next: TodayNextStep?,
    reason: String?,
    calendarIsStub: Boolean,
    windDownAt: String?,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val done = activity.status == ActivityStatus.DONE
    val status = statusLine(activity, calendarIsStub)
    val minutes = activity.estimatedMinutes
    val title = if (next?.guidance == true) stringResource(R.string.today_primary_guidance) else activity.title
    Row(
        modifier.pageGutter(Outdent).fillMaxWidth()
            .dayLine(lineAfter(previous), lineAfter(activity), if (next != null) CardCircleY else CircleY),
    ) {
        Box(Modifier.padding(top = if (next != null) CardCircleY - CircleY else 0.dp)) {
            if (setAside) {
                Circle { Icon(Icons.Outlined.Remove, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
            } else {
                PlanCheck(done, title, highlighted = next != null, onToggle)
            }
        }
        Spacer(Modifier.width(WordsX - MinTouchTarget))
        if (next != null) {
            // The heading already says when; spoken on its own, the step says it too.
            val spokenDetail = status ?: stringResource(R.string.daybreak_today_action, minutes, timeOfDayLabel(activity))
            val step = when {
                next.guidance -> stringResource(R.string.today_primary_guidance_a11y, next.title)
                next.first -> stringResource(R.string.daybreak_today_first_a11y, title, spokenDetail)
                else -> stringResource(R.string.daybreak_today_step_a11y, title, spokenDetail)
            }
            NextStep(
                title = title,
                detail = if (next.guidance) activity.title else status ?: windDownAt?.let { stringResource(R.string.today_minutes_from, minutes, it) }
                    ?: stringResource(R.string.insights_minutes, minutes),
                why = reason ?: activity.whyItMatters,
                spoken = reason?.let { stringResource(R.string.today_join_sentence, step, it) } ?: step,
                onOpen = onOpen,
                modifier = Modifier.weight(1f).padding(bottom = Spacing.md),
            )
        } else {
            val detail = when {
                setAside -> stringResource(R.string.checkin_set_aside)
                done -> stringResource(R.string.daybreak_today_action, minutes, stringResource(R.string.checkin_completed))
                else -> status ?: windDownAt?.let { stringResource(R.string.today_minutes_from, minutes, it) }
                    ?: stringResource(R.string.insights_minutes, minutes)
            }
            Column(
                Modifier.weight(1f)
                    .clickable(onClickLabel = stringResource(R.string.checkin_open_activity, title), role = Role.Button, onClick = onOpen)
                    .heightIn(min = 64.dp).padding(vertical = Spacing.md),
            ) {
                Text(
                    title, style = MaterialTheme.typography.titleMedium,
                    color = if (activity.status == ActivityStatus.SKIPPED) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** What to do now. The whole card opens its steps and the pill says so, pressing in with the card. */
@Composable
private fun NextStep(title: String, detail: String, why: String, spoken: String, onOpen: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Surface(
        modifier, shape = RoundedCornerShape(24.dp), color = colors.surface,
        border = BorderStroke(1.dp, colors.surfaceContainerHighest), shadowElevation = 4.dp,
    ) {
        Column(
            Modifier.testTag(TODAY_PRIMARY_TAG)
                .clickable(
                    interactionSource = interactions, indication = ripple(), role = Role.Button,
                    onClickLabel = stringResource(R.string.daybreak_today_details), onClick = onOpen,
                )
                .semantics { contentDescription = spoken }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = colors.onSurface)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text(why, Modifier.padding(top = Spacing.xs), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Box(
                Modifier.padding(top = 14.dp).fillMaxWidth().heightIn(min = 52.dp).background(colors.primary, pressShape(interactions))
                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.today_see_the_steps), style = MaterialTheme.typography.labelLarge, color = colors.onPrimary)
            }
        }
    }
}

/** A page-coloured disc on the line, inside a 48dp space. */
@Composable
private fun Circle(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.size(MinTouchTarget), contentAlignment = Alignment.Center) {
        Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.background, CircleShape))
        content()
    }
}

/**
 * A stop's check: [CompletionCheck] inside a 48dp checkbox target, with a haptic on completion only.
 * The animation plays when it is checked while shown, never on a visit.
 */
@Composable
private fun PlanCheck(done: Boolean, label: String, highlighted: Boolean, onToggle: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val state = stringResource(if (done) R.string.checkin_completed else R.string.checkin_not_completed)
    Circle(
        Modifier
            .toggleable(
                value = done,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = MinTouchTarget / 2),
                role = Role.Checkbox,
                onValueChange = {
                    if (!done) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggle()
                },
            )
            .semantics { stateDescription = state; contentDescription = label },
    ) {
        val colors = MaterialTheme.colorScheme
        CompletionCheck(done, uncheckedColor = if (highlighted) colors.primary else colors.outline, uncheckedWidth = if (highlighted) 3.dp else 2.dp)
    }
}

/** "Show 2 more" / "Show less": the rest of a long day, on the line it belongs to. */
@Composable
internal fun ShowMoreToggle(expanded: Boolean, hiddenCount: Int, line: Color, onToggle: () -> Unit) {
    Box(Modifier.pageGutter(Outdent).fillMaxWidth().dayLine(line).padding(start = WordsX)) {
        TextButton(onClick = onToggle, contentPadding = NoPadding, modifier = Modifier.heightIn(min = MinTouchTarget)) {
            Text(
                if (expanded) stringResource(R.string.today_plan_show_less) else stringResource(R.string.today_plan_show_more, hiddenCount),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** The low-recovery note, part of the way down the day rather than a box of its own. */
@Composable
internal fun PathNote(text: String, line: Color) {
    Box(Modifier.pageGutter(Outdent).fillMaxWidth().dayLine(line).padding(start = WordsX, top = Spacing.md, bottom = Spacing.lg)) { SafetyBanner(text) }
}

/**
 * Where the day's line ends: the hills after dark, and the one thing left to do. Lights-out comes
 * from the person's own sleep need or the bedtime they gave, never a fixed eight hours, and last
 * night is shown as hours slept of hours needed. Without a target it says how to get one. Once
 * lights-out has passed, nothing offers a time already gone. [today] is the screen's day: a state
 * built for an earlier one has no "last night" here. [after] closes the page.
 */
@Composable
internal fun NightPanel(
    anchor: DailyActivity?,
    next: TodayNextStep?,
    plan: BedtimePlan?,
    nowMinuteOfDay: Int,
    state: MainUiState,
    today: LocalDate,
    line: Color,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onAddAction: (SuggestedAction, MetricType) -> Unit,
    onSetBedtime: () -> Unit,
    after: @Composable ColumnScope.() -> Unit,
) {
    val scene = nightScene()
    val clock = clockFormatter()
    val (slept, need) = lastNightHours(state, today)
    val late = plan != null && SleepPlanner.isPastLightsOut(plan, nowMinuteOfDay) && anchor?.status != ActivityStatus.DONE
    val title = when {
        late -> stringResource(R.string.tonight_title_late)
        plan != null -> stringResource(R.string.tonight_title, minuteLabel(plan.lightsOutMinute, clock))
        anchor != null -> anchor.title
        else -> stringResource(R.string.today_tonight_no_target_title)
    }
    // A bedtime the person gave is not an estimate of what they need, even when it carries hours.
    val planned = plan?.sleepHours?.takeUnless { plan.fromUserBedtime || late }
    val debt = plan?.debtHours?.takeIf { it >= DEBT_WORTH_MENTIONING_HOURS }?.let { formatHoursMinutes(it) }
    val body = when {
        plan == null -> stringResource(tonightNoTargetBody(hasLastNight = slept != null))
        late -> stringResource(R.string.tonight_body_late, minuteLabel(plan.lightsOutMinute, clock))
        // WHOOP's sleep need already counts recent short nights, so the debt explains it and is never added on top.
        planned != null && debt != null -> stringResource(R.string.today_tonight_need_debt, formatHoursMinutes(planned), debt)
        planned != null -> stringResource(R.string.today_tonight_need, formatHoursMinutes(planned))
        plan.fromUserBedtime -> stringResource(R.string.today_tonight_user)
        else -> null
    }
    MaterialTheme(colorScheme = nightColors()) {
        val colors = MaterialTheme.colorScheme
        Landscape(scene, height = 168.dp) {
            Column(Modifier.pageGutter(Outdent).fillMaxWidth()) {
                Spacer(
                    Modifier.fillMaxWidth().height(120.dp).drawBehind {
                        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - LineX.toPx() else LineX.toPx()
                        val fade = Brush.verticalGradient(listOf(line, if (line == Color.Transparent) line else colors.outline))
                        drawLine(fade, Offset(x, 0f), Offset(x, size.height + CircleY.toPx() - 14.dp.toPx()), 2.dp.toPx())
                    },
                )
                Row(Modifier.fillMaxWidth()) {
                    if (anchor != null) {
                        PlanCheck(anchor.status == ActivityStatus.DONE, title, highlighted = next != null, onToggle)
                    } else {
                        Circle { Icon(Icons.Outlined.Bedtime, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(22.dp)) }
                    }
                    Spacer(Modifier.width(WordsX - MinTouchTarget))
                    val open = if (anchor == null) Modifier else {
                        val detail = stringResource(R.string.daybreak_today_action, anchor.estimatedMinutes, timeOfDayLabel(anchor))
                        val spoken = stringResource(if (next?.first == true) R.string.daybreak_today_first_a11y else R.string.daybreak_today_step_a11y, title, detail)
                        val label = if (next != null) stringResource(R.string.daybreak_today_details) else stringResource(R.string.checkin_open_activity, title)
                        (if (next == null) Modifier else Modifier.testTag(TODAY_PRIMARY_TAG))
                            .clickable(onClickLabel = label, role = Role.Button, onClick = onOpen)
                            .then(if (next == null) Modifier else Modifier.semantics { contentDescription = spoken })
                    }
                    Column(open.weight(1f).heightIn(min = MinTouchTarget).padding(top = 6.dp)) {
                        Text(title, style = MaterialTheme.typography.headlineLarge, color = colors.onSurface, modifier = Modifier.semantics { heading() })
                        body?.let { Text(it, Modifier.padding(top = Spacing.xs), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant) }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(start = WordsX, bottom = Spacing.section)) {
                    if (plan == null) {
                        val settings = stringResource(R.string.today_set_bedtime_a11y)
                        SecondaryButton(
                            stringResource(R.string.today_set_bedtime), onSetBedtime,
                            Modifier.fillMaxWidth().padding(top = Spacing.lg).semantics { contentDescription = settings },
                        )
                    }
                    if (slept != null && need != null) LastNight(slept, need)
                    if (debt != null && planned == null) {
                        Text(
                            stringResource(R.string.today_tonight_debt, debt), Modifier.padding(top = Spacing.md),
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        )
                    }
                    val windDown = tonightWindDown()
                    if (offersWindDown(plan, nowMinuteOfDay, ActionPlaybook.isPlanned(windDown, state.todayActivities))) {
                        Box(Modifier.padding(top = Spacing.xl)) {
                            ActionLine(
                                windDown, planned = false,
                                detail = plan?.let { stringResource(R.string.today_minutes_from, windDown.minutes, minuteLabel(it.windDownMinute, clock)) }
                                    ?: stringResource(R.string.insights_minutes, windDown.minutes),
                            ) { onAddAction(windDown, MetricType.SLEEP_DEBT) }
                        }
                    }
                    after()
                }
            }
        }
    }
}

/** Hours slept inside hours needed, on one bar. TalkBack hears it as one sentence. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LastNight(slept: Double, need: Double) {
    val colors = MaterialTheme.colorScheme
    val sleptText = formatHoursMinutes(slept)
    val needText = formatHoursMinutes(need)
    val spoken = stringResource(R.string.today_tonight_last_night, sleptText, needText)
    Column(
        Modifier.fillMaxWidth().padding(top = Spacing.xxl).semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(stringResource(R.string.today_last_night), style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        Box(Modifier.fillMaxWidth().height(12.dp).background(colors.surfaceContainerHighest, CircleShape)) {
            Box(Modifier.fillMaxWidth((slept / need).toFloat().coerceIn(0.04f, 1f)).height(12.dp).background(colors.tertiary, CircleShape))
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.today_slept, sleptText), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text(stringResource(R.string.today_needed, needText), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

/** Tonight's wind-down: the one playbook action the night offers. */
internal fun tonightWindDown(): SuggestedAction = ActionPlaybook.forMetric(MetricType.SLEEP_DEBT).first()

/**
 * Whether the night offers its wind-down: not when the day already has it as a stop, and never once
 * lights-out has passed, when its time has gone too.
 */
internal fun offersWindDown(plan: BedtimePlan?, nowMinuteOfDay: Int, planned: Boolean): Boolean =
    !planned && (plan == null || !SleepPlanner.isPastLightsOut(plan, nowMinuteOfDay))

/**
 * The night without a target: with last night's WHOOP sleep, what a bedtime does; without it, what to
 * do (import the latest export, or set a bedtime). Never only what is missing.
 */
internal fun tonightNoTargetBody(hasLastNight: Boolean): Int =
    if (hasLastNight) R.string.today_tonight_set_bedtime_body else R.string.today_tonight_no_sleep_body

/** A minute of day on the device's 12/24-hour clock. */
internal fun minuteLabel(minuteOfDay: Int, clock: DateTimeFormatter): String =
    LocalTime.of(minuteOfDay / 60 % 24, minuteOfDay % 60).format(clock)
