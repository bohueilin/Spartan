package com.spartan.ui.screens

import android.os.Build
import android.text.format.DateFormat
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.doOnAttach
import com.spartan.R
import com.spartan.domain.engine.AvoidOption
import com.spartan.domain.engine.GoalBaselines
import com.spartan.domain.engine.GoalDraft
import com.spartan.domain.engine.GoalPlanning
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.RecoveryZone
import com.spartan.ui.components.CheckFilterChip
import com.spartan.ui.components.ClockDialog
import com.spartan.ui.components.GroupRow
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SectionHeader
import com.spartan.ui.components.SpartanSheet
import com.spartan.ui.components.hills
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Radius
import com.spartan.ui.theme.Skies
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.dayScene
import com.spartan.ui.theme.nightColors
import com.spartan.ui.theme.nightScene
import kotlin.math.roundToInt

/** Pick a goal, make it specific, fit it around a life, see the first week. */
private const val WIZARD_STEPS = 4

/** Time-a-day choices in minutes; null is "No limit". */
private val WIZARD_MINUTE_CHOICES = listOf(10, 20, 30, 45, 60, null)

/** Where the clock opens without a real WHOOP night to open at (none, or sample data). */
private const val WIZARD_DEFAULT_BED_MINUTE = 22 * 60 + 30
private const val WIZARD_DEFAULT_WAKE_MINUTE = 7 * 60

/** Sleep targets move five points of sleep performance a press; session targets, one session. */
private const val WIZARD_SLEEP_TARGET_STEP = 5.0
private const val WIZARD_SESSION_TARGET_STEP = 1.0

private const val WIZARD_LIMITS_MAX_CHARS = 200

/** Avoid options are saved as a bitmask so the selection survives rotation. */
private val AvoidOption.bit: Int get() = 1 shl ordinal

/** Stands in for "not given" in [ConstraintsSaver]: a minutes budget or a clock time is never negative. */
private const val NOT_GIVEN = -1

/**
 * The constraints being edited, kept across rotation and process recreation. The limits note is
 * kept as typed; [forPlan] trims it on the way out.
 */
internal val ConstraintsSaver: Saver<PlanConstraints, Any> = listSaver<PlanConstraints, Any>(
    save = {
        listOf(
            it.minutesPerDay ?: NOT_GIVEN,
            it.limitsNote,
            it.bedtimeMinute ?: NOT_GIVEN,
            it.wakeMinute ?: NOT_GIVEN,
            it.avoid.fold(0) { mask, option -> mask or option.bit },
        )
    },
    restore = { saved ->
        fun given(index: Int): Int? = (saved[index] as Int).takeIf { it != NOT_GIVEN }
        val mask = saved[4] as Int
        PlanConstraints(
            minutesPerDay = given(0),
            limitsNote = saved[1] as String,
            bedtimeMinute = given(2),
            wakeMinute = given(3),
            avoid = AvoidOption.entries.filter { mask and it.bit != 0 }.toSet(),
        )
    },
)

/** Won't-dos [preset]'s goal is built on, so they can't be picked alongside it; none without a goal. */
internal fun blockedAvoidOptions(preset: GoalPreset?): Set<AvoidOption> =
    if (preset == null) {
        emptySet()
    } else {
        AvoidOption.entries.filter { GoalPlanning.conflicts(preset, PlanConstraints(avoid = setOf(it))) }.toSet()
    }

/** What the plan is given: the limits note trimmed, and no won't-do the goal is built on. */
internal fun PlanConstraints.forPlan(blocked: Set<AvoidOption>): PlanConstraints =
    copy(limitsNote = limitsNote.trim(), avoid = avoid - blocked)

/**
 * Choosing the one goal the plan leans toward, one decision a step: pick it, size it against the
 * person's own recent average, fit it around their life, and see week one before starting. The target
 * comes as a suggestion; the usual sleep times are never filled in for them.
 * [initialPreset] is the goal being changed, if any. "Set a custom goal" hands over to [GoalSetupSheet].
 */
@Composable
internal fun GoalWizardSheet(
    state: MainUiState,
    initialPreset: GoalPreset? = null,
    onStart: (GoalPreset, Double, Int, PlanConstraints) -> Unit,
    onCustomGoal: () -> Unit,
    onDismiss: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(1) }
    // Buttons count from the step they were drawn on, so two quick presses move one step.
    val shown = step
    var preset by rememberSaveable { mutableStateOf<GoalPreset?>(null) }
    // The person's changes to Spartan's suggestion; null keeps the suggestion.
    var targetOverride by rememberSaveable { mutableStateOf<Double?>(null) }
    var weeksOverride by rememberSaveable { mutableStateOf<Int?>(null) }
    // Starts from what they saved before, never from observed or sample sleep, so Start saves
    // nothing they did not set or change.
    var edited by rememberSaveable(stateSaver = ConstraintsSaver) { mutableStateOf(state.planConstraints) }

    val draft = preset?.takeIf { step > 1 }?.let { GoalPlanning.draft(it, state.goalBaselines, targetOverride, weeksOverride) }
    val constraints = edited.forPlan(blockedAvoidOptions(preset))

    SpartanSheet(
        title = stringResource(
            when (step) {
                1 -> R.string.wizard_pick_title
                2 -> R.string.wizard_smart_title
                3 -> R.string.wizard_constraints_title
                else -> R.string.wizard_preview_title
            },
        ),
        onDismiss = onDismiss,
        actions = draft?.let {
            {
                val last = step == WIZARD_STEPS
                SheetActions(
                    main = stringResource(if (last) R.string.wizard_start else R.string.wizard_next),
                    onMain = { if (last) onStart(draft.preset, draft.targetValue, draft.weeks, constraints) else step = shown + 1 },
                    other = stringResource(R.string.common_back),
                    onOther = { step = shown - 1 },
                )
            }
        },
        // Each step opens at its top.
        scroll = key(step) { rememberScrollState() },
    ) {
        if (step > 1) StepBack { step = shown - 1 }
        Lead(stringResource(R.string.wizard_step_of, step, WIZARD_STEPS), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        when {
            draft == null -> PickStep(
                current = initialPreset,
                onPick = { picked ->
                    if (picked != preset) {
                        preset = picked
                        targetOverride = null
                        weeksOverride = null
                    }
                    step = 2
                },
                onCustomGoal = onCustomGoal,
            )
            step == 2 -> TargetStep(draft, state.goalBaselines, targetOverride, weeksOverride, { targetOverride = it }, { weeksOverride = it })
            step == 3 -> ConstraintsStep(edited, { edited = it }, preset, state)
            else -> FirstWeekStep(draft, constraints)
        }
    }
}

/**
 * Plan settings, opened from You and Today: the wizard's constraints step on its own. Saves only the
 * constraints, so the goal and its progress are untouched, and a won't-do the active goal is built on
 * stays unavailable.
 */
@Composable
internal fun PlanConstraintsSheet(state: MainUiState, onSave: (PlanConstraints) -> Unit, onDismiss: () -> Unit) {
    var edited by rememberSaveable(stateSaver = ConstraintsSaver) { mutableStateOf(state.planConstraints) }
    val preset = state.activeGoal?.let { GoalPreset.forGoalType(it.type) }
    SpartanSheet(
        stringResource(R.string.wizard_plan_settings_title), onDismiss,
        actions = {
            SheetActions(
                stringResource(R.string.wizard_plan_settings_save), { onSave(edited.forPlan(blockedAvoidOptions(preset))) },
                stringResource(R.string.common_cancel), onDismiss,
            )
        },
    ) { ConstraintsStep(edited, { edited = it }, preset, state) }
}

/** What a custom goal can be: what its number counts, where both numbers start, and the most it takes. */
private enum class CustomGoal(
    val type: GoalType,
    @StringRes val label: Int,
    @StringRes val amountLabel: Int,
    @StringRes val unit: Int,
    val amount: String,
    val weeks: String,
    val most: Int,
) {
    WEIGHT(GoalType.WEIGHT_LOSS, R.string.coach_goal_type_weight, R.string.wizard_custom_weight, R.string.wizard_custom_weight_unit, "10", "6", 300),
    SLEEP(GoalType.SLEEP_RECOVERY, R.string.coach_goal_type_sleep, R.string.wizard_custom_sleep, R.string.wizard_custom_sleep_unit, "10", "3", 100),
    CALM(GoalType.STRESS_RESILIENCE, R.string.coach_goal_type_stress, R.string.wizard_custom_calm, R.string.wizard_custom_calm_unit, "5", "4", 21),
}

/** The most weeks a custom goal takes: two digits. */
private const val CUSTOM_MOST_WEEKS = 99

/** A goal in the person's own numbers. Picking a kind starts from that kind's own suggestion. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GoalSetupSheet(onSave: (GoalType, Double, Int) -> Unit, onDismiss: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf(CustomGoal.WEIGHT) }
    var amount by rememberSaveable { mutableStateOf(kind.amount) }
    var weeks by rememberSaveable { mutableStateOf(kind.weeks) }
    val amountGiven = amount.toDoubleOrNull()?.takeIf { it > 0 && it <= kind.most }
    val weeksGiven = weeks.toIntOrNull()?.takeIf { it > 0 }
    SpartanSheet(
        stringResource(R.string.wizard_custom_goal), onDismiss,
        actions = {
            PrimaryButton(
                stringResource(R.string.coach_goal_save),
                { if (amountGiven != null && weeksGiven != null) onSave(kind.type, amountGiven, weeksGiven) },
                Modifier.fillMaxWidth().padding(top = Spacing.sm), enabled = amountGiven != null && weeksGiven != null,
            )
        },
    ) {
        FlowRow(
            Modifier.padding(top = Spacing.lg, bottom = Spacing.md),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            CustomGoal.entries.forEach {
                CheckFilterChip(stringResource(it.label), it == kind, onClick = {
                    kind = it
                    amount = it.amount
                    weeks = it.weeks
                })
            }
        }
        NumberField(kind.amountLabel, kind.unit, amount, amountGiven != null, kind.most) { typed ->
            amount = typed.replace(',', '.').filter { it.isDigit() || it == '.' }.take(5)
        }
        NumberField(R.string.wizard_custom_time, R.string.wizard_custom_time_unit, weeks, weeksGiven != null, CUSTOM_MOST_WEEKS) { typed ->
            weeks = typed.filter(Char::isDigit).take(2)
        }
        Note(stringResource(R.string.wizard_custom_safer))
    }
}

/** A number with its unit beside it. One that cannot be saved says what can. */
@Composable
private fun NumberField(
    @StringRes label: Int,
    @StringRes unit: Int,
    value: String,
    valid: Boolean,
    most: Int,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth().padding(top = Spacing.sm),
        label = { Text(stringResource(label)) },
        suffix = { Text(stringResource(unit)) },
        supportingText = if (valid) null else { { Text(stringResource(R.string.wizard_custom_limit, most)) } },
        isError = !valid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
    )
}

/** A sheet's one filled button, with the way out of it as quiet text underneath. */
@Composable
internal fun ColumnScope.SheetActions(main: String, onMain: () -> Unit, other: String, onOther: () -> Unit, mainEnabled: Boolean = true) {
    PrimaryButton(main, onMain, Modifier.fillMaxWidth().padding(top = Spacing.sm), enabled = mainEnabled)
    TextButton(onOther, Modifier.fillMaxWidth().padding(top = Spacing.xs).heightIn(min = MinTouchTarget)) {
        Text(other, style = MaterialTheme.typography.labelLarge)
    }
}

/** Back on the device goes to the step before, where a sheet would close and lose the rest. */
@Composable
private fun StepBack(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) WindowBack(onBack)
}

/**
 * From Android 13 the sheet's window answers Back before any BackHandler, and its newest listener is
 * asked first. The sheet adds its own as it attaches, just before this view inside it does, so waiting
 * for that puts this one ahead. A keyboard opens later still, and Back closes it first.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun WindowBack(onBack: () -> Unit) {
    val view = LocalView.current
    val latestOnBack by rememberUpdatedState(onBack)
    DisposableEffect(view) {
        val listener = OnBackInvokedCallback { latestOnBack() }
        view.doOnAttach { it.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, listener) }
        onDispose { view.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(listener) }
    }
}

/** Step 1: the four goals. Pressing one is the whole decision, so there is nothing to confirm. */
@Composable
private fun PickStep(current: GoalPreset?, onPick: (GoalPreset) -> Unit, onCustomGoal: () -> Unit) {
    RowGroup(Modifier.padding(top = Spacing.xl)) {
        GoalPreset.entries.forEach { GoalRow(it, isCurrent = it == current, onPick = { onPick(it) }) }
    }
    TextButton(onCustomGoal, Modifier.padding(top = Spacing.sm).heightIn(min = MinTouchTarget), contentPadding = NoPadding) {
        Text(stringResource(R.string.wizard_custom_goal), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun GoalRow(preset: GoalPreset, isCurrent: Boolean, onPick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val line = when {
        isCurrent -> R.string.wizard_goal_now
        preset == GoalPreset.SLEEP_BETTER -> R.string.wizard_preset_sleep_body
        preset == GoalPreset.GET_FITTER -> R.string.wizard_preset_fitter_body
        preset == GoalPreset.FEEL_STEADIER -> R.string.wizard_preset_steadier_body
        else -> R.string.wizard_preset_recover_body
    }
    Row(
        Modifier.fillMaxWidth()
            .background(colors.surfaceContainer, RoundedCornerShape(4.dp))
            .clickable(onClickLabel = stringResource(R.string.wizard_pick_a11y), role = Role.Button, onClick = onPick)
            .padding(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        GoalPicture(preset)
        Column(Modifier.weight(1f)) {
            Text(preset.label, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Text(stringResource(line), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

/**
 * The landscape at the hour each goal belongs to: night for sleep, noon for fitness, first light for
 * feeling steady, evening for recovery. It says nothing the goal's name does not, so TalkBack skips it.
 */
@Composable
private fun GoalPicture(preset: GoalPreset) {
    val night = nightColors()
    // A scene, and where the sun or moon stands in it.
    val (scene, light) = when (preset) {
        GoalPreset.SLEEP_BETTER ->
            nightScene().let { it.copy(sky = listOf(night.background, it.hills.first()), sun = night.onSurface) } to Offset(0.66f, 0.27f)
        // Nothing is read from this sun, so it can be brighter than the one that carries a score.
        GoalPreset.GET_FITTER -> dayScene(RecoveryZone.GREEN).copy(sun = Skies.dark.getValue(RecoveryZone.GREEN).second) to Offset(0.5f, 0.27f)
        GoalPreset.FEEL_STEADIER -> dayScene(RecoveryZone.YELLOW) to Offset(0.3f, 0.61f)
        GoalPreset.RECOVER_WELL -> dayScene(RecoveryZone.RED) to Offset(0.64f, 0.55f)
    }
    Box(Modifier.size(72.dp).clip(RoundedCornerShape(Radius.tile))) {
        // A smaller density draws the hills as if from further away, so a whole ridge fits.
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density * 0.36f)) {
            Spacer(
                Modifier.fillMaxSize().drawWithCache {
                    fun disc(place: Offset, radius: Float) =
                        Path().apply { addOval(Rect(Offset(place.x * size.width, place.y * size.height), radius * size.width)) }
                    val ground = size.height * 0.68f
                    val sky = Brush.verticalGradient(scene.sky, endY = ground)
                    val lights = disc(light, 0.15f)
                    if (preset == GoalPreset.SLEEP_BETTER) {
                        // A second disc over the first leaves a crescent.
                        lights.op(lights, disc(light + Offset(0.08f, -0.05f), 0.15f), PathOperation.Difference)
                        STARS.forEach { lights.addPath(disc(it, 0.018f)) }
                    }
                    val hills = hills(scene.copy(page = scene.hills.last()), ground, valley = size.width * 0.62f)
                    onDrawBehind {
                        drawRect(sky)
                        drawPath(lights, scene.sun)
                        hills()
                    }
                },
            )
        }
    }
}

/** Where the stars stand, as shares of the picture. */
private val STARS = listOf(Offset(0.18f, 0.16f), Offset(0.34f, 0.36f), Offset(0.42f, 0.12f), Offset(0.88f, 0.46f))

/**
 * Step 2: the target in one sentence, and the two numbers in it. The buttons ask [GoalPlanning.draft]
 * what a press would give rather than copying its safe limits, so one is off only when pressing it
 * would change nothing.
 */
@Composable
private fun TargetStep(
    draft: GoalDraft,
    baselines: GoalBaselines,
    targetOverride: Double?,
    weeksOverride: Int?,
    onTarget: (Double) -> Unit,
    onWeeks: (Int) -> Unit,
) {
    val sleep = draft.preset == GoalPreset.SLEEP_BETTER
    val learning = draft.baselineDisplayValue == null
    val targetStep = if (sleep) WIZARD_SLEEP_TARGET_STEP else WIZARD_SESSION_TARGET_STEP
    fun targetAt(value: Double) = GoalPlanning.draft(draft.preset, baselines, value, weeksOverride).targetDisplayValue
    fun weeksAt(value: Int) = GoalPlanning.draft(draft.preset, baselines, targetOverride, value).weeks
    val lower = targetAt(draft.targetDisplayValue - targetStep)
    val higher = targetAt(draft.targetDisplayValue + targetStep)
    val fewer = weeksAt(draft.weeks - 1)
    val more = weeksAt(draft.weeks + 1)
    val target = draft.targetDisplayValue.roundToInt()

    Text(
        draft.smartSentence, Modifier.padding(top = Spacing.xl),
        style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface,
    )
    Note(
        stringResource(
            when {
                sleep && learning -> R.string.wizard_smart_sleep_learning
                sleep -> R.string.wizard_smart_sleep_note
                learning -> R.string.wizard_smart_learning
                else -> R.string.wizard_smart_anchored
            },
        ),
    )
    RowGroup(Modifier.padding(top = Spacing.xl)) {
        Stepper(
            label = stringResource(R.string.wizard_target_label),
            // Without a personal average the target can only be a gain over whatever that turns out to be.
            value = when {
                sleep && learning -> stringResource(R.string.wizard_target_sleep_gain, draft.targetValue.roundToInt())
                sleep -> stringResource(R.string.wizard_target_sleep_value, target)
                else -> pluralStringResource(R.plurals.wizard_sessions_week, target, target)
            },
            lessLabel = stringResource(R.string.wizard_target_lower),
            moreLabel = stringResource(R.string.wizard_target_higher),
            onLess = if (lower < draft.targetDisplayValue) { { onTarget(lower) } } else null,
            onMore = if (higher > draft.targetDisplayValue) { { onTarget(higher) } } else null,
        )
        Stepper(
            label = stringResource(R.string.wizard_weeks_label),
            value = pluralStringResource(R.plurals.wizard_weeks, draft.weeks, draft.weeks),
            lessLabel = stringResource(R.string.wizard_weeks_fewer),
            moreLabel = stringResource(R.string.wizard_weeks_more),
            onLess = if (fewer < draft.weeks) { { onWeeks(fewer) } } else null,
            onMore = if (more > draft.weeks) { { onWeeks(more) } } else null,
        )
    }
}

/**
 * A row with a value and a button to lower and raise it. A null action is a button that is off.
 * TalkBack reads the label and the new value after each press.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Stepper(label: String, value: String, lessLabel: String, moreLabel: String, onLess: (() -> Unit)?, onMore: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth().background(colors.surfaceContainer, RoundedCornerShape(4.dp)).padding(horizontal = Spacing.xl, vertical = Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        // Large text puts the buttons under the words.
        maxItemsInEachRow = if (LocalDensity.current.fontScale > 1.3f) 1 else 2,
    ) {
        Column(Modifier.weight(1f).align(Alignment.CenterVertically).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        }
        Row(Modifier.align(Alignment.CenterVertically), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            listOf(Triple(Icons.Outlined.Remove, lessLabel, onLess), Triple(Icons.Outlined.Add, moreLabel, onMore)).forEach { (icon, name, action) ->
                FilledTonalIconButton(
                    onClick = { action?.invoke() }, enabled = action != null, modifier = Modifier.size(MinTouchTarget),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(colors.primaryContainer, colors.onPrimaryContainer),
                ) { Icon(icon, contentDescription = name) }
            }
        }
    }
}

/**
 * Time a day, sleep times, limits and won't-dos, every one optional: the wizard's step 3 and the plan
 * settings sheet. Sleep times are never filled in for the person. They start as saved or "Not set",
 * and the clock opens at their latest real WHOOP night. A won't-do that [goal] is built on can't be
 * picked, and a line says why.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConstraintsStep(edited: PlanConstraints, onEdit: (PlanConstraints) -> Unit, goal: GoalPreset?, state: MainUiState) {
    Lead(stringResource(R.string.wizard_constraints_body))

    SectionHeader(stringResource(R.string.wizard_time_title))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        WIZARD_MINUTE_CHOICES.forEach { minutes ->
            CheckFilterChip(
                minutes?.let { stringResource(R.string.wizard_minutes_chip, it) } ?: stringResource(R.string.wizard_no_limit),
                selected = edited.minutesPerDay == minutes, onClick = { onEdit(edited.copy(minutesPerDay = minutes)) },
            )
        }
    }

    SectionHeader(stringResource(R.string.wizard_sleep_window_title))
    RowGroup {
        // Sample sleep is never offered as the person's own.
        ClockRow(
            stringResource(R.string.wizard_bedtime), edited.bedtimeMinute,
            opensAt = state.observedBedMinute.takeUnless { state.whoopIsMock } ?: WIZARD_DEFAULT_BED_MINUTE,
            chooseLabel = stringResource(R.string.wizard_bedtime_add_a11y), clearLabel = stringResource(R.string.wizard_bedtime_clear_a11y),
        ) { onEdit(edited.copy(bedtimeMinute = it)) }
        ClockRow(
            stringResource(R.string.wizard_wake), edited.wakeMinute,
            opensAt = state.observedWakeMinute.takeUnless { state.whoopIsMock } ?: WIZARD_DEFAULT_WAKE_MINUTE,
            chooseLabel = stringResource(R.string.wizard_wake_add_a11y), clearLabel = stringResource(R.string.wizard_wake_clear_a11y),
        ) { onEdit(edited.copy(wakeMinute = it)) }
    }
    Note(stringResource(R.string.wizard_bedtime_target_note))

    // Shown back on training activities, never interpreted: pain and injuries belong with a clinician.
    OutlinedTextField(
        value = edited.limitsNote,
        onValueChange = { onEdit(edited.copy(limitsNote = it.take(WIZARD_LIMITS_MAX_CHARS))) },
        label = { Text(stringResource(R.string.wizard_limits_label)) },
        supportingText = { Text(stringResource(R.string.wizard_limits_support)) },
        modifier = Modifier.fillMaxWidth().padding(top = Spacing.xxl),
    )

    SectionHeader(stringResource(R.string.wizard_avoid_title))
    val blocked = blockedAvoidOptions(goal)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        AvoidOption.entries.forEach { option ->
            val available = option !in blocked
            val picked = option in edited.avoid
            CheckFilterChip(
                option.label, selected = available && picked, enabled = available,
                onClick = { onEdit(edited.copy(avoid = if (picked) edited.avoid - option else edited.avoid + option)) },
            )
        }
    }
    // A chip that is off never goes unexplained.
    if (goal != null) blocked.forEach { Note(stringResource(R.string.wizard_avoid_conflict, it.label, goal.label)) }
}

/** A usual time of day: pressing the row opens the clock, and a time once given can be cleared. */
@Composable
private fun ClockRow(title: String, minute: Int?, opensAt: Int, chooseLabel: String, clearLabel: String, onChange: (Int?) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val clock = clockFormatter()
    GroupRow(
        title,
        subtitle = minute?.let { minuteLabel(it, clock) } ?: stringResource(R.string.wizard_time_not_set),
        onClick = { choosing = true }, onClickLabel = chooseLabel,
        trailing = minute?.let {
            {
                TextButton({ onChange(null) }, Modifier.semantics { contentDescription = clearLabel }) {
                    Text(stringResource(R.string.wizard_time_clear), style = MaterialTheme.typography.labelLarge)
                }
            }
        },
    )
    if (choosing) {
        ClockDialog(title, minute ?: opensAt, onPick = { onChange(it); choosing = false }, onDismiss = { choosing = false })
    }
}

/** Step 4: the goal, then what week one asks for, then one button to start. */
@Composable
private fun FirstWeekStep(draft: GoalDraft, constraints: PlanConstraints) {
    val colors = MaterialTheme.colorScheme
    val use24HourClock = DateFormat.is24HourFormat(LocalContext.current)
    val week = remember(draft, constraints, use24HourClock) { GoalPlanning.preview(draft, constraints, use24HourClock) }
    Text(draft.smartSentence, Modifier.padding(top = Spacing.xl), style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
    RowGroup(Modifier.padding(vertical = Spacing.xl)) {
        week.items.forEach { item ->
            val times = pluralStringResource(R.plurals.wizard_times_this_week, item.timesThisWeek, item.timesThisWeek)
            GroupRow(
                item.title, Modifier.semantics(mergeDescendants = true) {},
                // A one-minute cue, such as lights out, has no length worth stating.
                subtitle = if (item.minutes > 1) stringResource(R.string.wizard_times_and_length, times, item.minutes) else times,
            )
        }
    }
    Text(week.summary, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
    Note(stringResource(R.string.wizard_preview_weekly_note))
}

/** The quiet line right under a sheet's title. */
@Composable
internal fun Lead(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = Spacing.xs), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** One quiet line under what it explains. */
@Composable
internal fun Note(text: String) {
    Text(text, Modifier.padding(top = Spacing.sm), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
