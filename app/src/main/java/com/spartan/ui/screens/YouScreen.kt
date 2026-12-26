package com.spartan.ui.screens

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spartan.BuildConfig
import com.spartan.R
import com.spartan.data.profile.ProfileCrop
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.SexAtBirth
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.model.PlannedWorkout
import com.spartan.domain.model.WeeklyPlan
import com.spartan.ui.components.DetailPage
import com.spartan.ui.components.DisclosureRow
import com.spartan.ui.components.GroupRow
import com.spartan.ui.components.PageGutter
import com.spartan.ui.components.PageWidth
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SectionHeader
import com.spartan.ui.components.SwitchRow
import com.spartan.ui.components.TabHeader
import com.spartan.ui.theme.Spacing
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * You: who the plan is for, then everything that can be set, in three open groups. A row's second
 * line says how things stand, and the row opens the page or sheet it is named after. A goal opens
 * Progress, where it is followed, and choosing one goes there too: Progress shows any note about a
 * target made safer.
 */
@Composable
fun YouScreen(
    state: MainUiState,
    onSaveDemographics: (Int?, SexAtBirth) -> Unit,
    onSaveGoal: (GoalType, Double, Int) -> Unit,
    onOpenProgress: () -> Unit,
    onOpenTraining: () -> Unit,
    onOpenWindows: () -> Unit,
    onOpenRanges: () -> Unit,
    onOpenConnections: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenDiagnostics: (() -> Unit)?,
    onOpenAbout: () -> Unit,
    onStartGoalPlan: (GoalPreset, Double, Int, PlanConstraints) -> Unit = { _, _, _, _ -> },
    onSavePlanConstraints: (PlanConstraints) -> Unit = {},
    onSetCalmerTheme: (Boolean) -> Unit = {},
    onSetWallpaperColours: (Boolean) -> Unit = {},
    onPickProfilePhoto: (Uri) -> Unit = {},
    onSaveProfilePhotoCrop: (ProfileCrop) -> Unit = {},
    onCancelProfilePhotoCrop: () -> Unit = {},
    onRemoveProfilePhoto: () -> Unit = {},
    onSaveProfile: ((String, Double?, Int?, SexAtBirth) -> Unit)? = null,
) {
    // Saveable, so a sheet open mid-edit survives rotation and process recreation.
    var showProfileSheet by rememberSaveable { mutableStateOf(false) }
    var showGoalSheet by rememberSaveable { mutableStateOf(false) }
    var showWizard by rememberSaveable { mutableStateOf(false) }
    var showPlanSettings by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        // Cancellation is a no-op; the URI is consumed immediately by the private-copy operation.
        if (uri != null) onPickProfilePhoto(uri)
    }
    // Before this there is nothing to say about any row, so none of them says anything.
    val loaded = state.takeIf { it.profile != null }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = PageWidth).fillMaxSize(),
            contentPadding = PaddingValues(start = PageGutter, end = PageGutter, bottom = Spacing.section),
        ) {
            item(key = "title") {
                TabHeader(
                    stringResource(R.string.you_title), stringResource(R.string.you_headline),
                    onSampleData = onOpenConnections.takeIf { state.showsSampleData },
                )
            }
            item(key = "profile") { ProfileRow(state, onEdit = { showProfileSheet = true }) }
            item(key = "plan") {
                SectionHeader(stringResource(R.string.you_section_plan))
                RowGroup {
                    val noGoal = loaded != null && state.activeGoal == null && state.pausedGoal == null
                    SettingsRow(stringResource(R.string.you_goal), loaded?.let { goalStatus(it) }, Icons.Outlined.Flag) {
                        if (noGoal) showWizard = true else onOpenProgress()
                    }
                    SettingsRow(stringResource(R.string.plan_title), loaded?.let { weeklyPlanStatus(it) }, Icons.AutoMirrored.Outlined.EventNote, onOpenTraining)
                    SettingsRow(stringResource(R.string.wizard_plan_settings_title), loaded?.let { limitsStatus(it.planConstraints) }, Icons.Outlined.Tune) {
                        showPlanSettings = true
                    }
                    SettingsRow(stringResource(R.string.settings_reminders), loaded?.let { remindersStatus(it) }, Icons.Outlined.Notifications, onOpenReminders)
                    SettingsRow(stringResource(R.string.you_windows), loaded?.let { windowsStatus(it) }, Icons.Outlined.Schedule, onOpenWindows)
                }
            }
            item(key = "data") {
                SectionHeader(stringResource(R.string.you_section_your_data))
                RowGroup {
                    SettingsRow(stringResource(R.string.you_whoop), loaded?.let { whoopStatus(it) }, Icons.Outlined.Watch, onOpenConnections)
                    SettingsRow(stringResource(R.string.you_section_privacy), stringResource(R.string.you_privacy_status), Icons.Outlined.Lock, onOpenPrivacy)
                }
            }
            item(key = "app") {
                // Dynamic colour needs Android 12 (API 31); below that the row would do nothing.
                val wallpaperAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                SectionHeader(stringResource(R.string.you_section_app))
                RowGroup {
                    SwitchRow(
                        stringResource(R.string.more_calmer_theme), state.calmerTheme, onSetCalmerTheme,
                        stringResource(calmerThemeBodyRes(wallpaperAvailable, state.wallpaperColours)), Icons.Outlined.Contrast,
                    )
                    if (wallpaperAvailable) {
                        SwitchRow(stringResource(R.string.more_wallpaper_colours), state.wallpaperColours, onSetWallpaperColours, icon = Icons.Outlined.Palette)
                    }
                    SettingsRow(stringResource(R.string.you_section_about), null, Icons.Outlined.Info, onOpenAbout)
                    onOpenDiagnostics?.let { SettingsRow(stringResource(R.string.settings_diagnostics), null, Icons.Outlined.BugReport, it) }
                }
            }
        }
    }
    if (showProfileSheet) {
        ProfileSheet(state, onSave = { name, height, age, sex ->
            if (onSaveProfile != null) onSaveProfile(name, height, age, sex) else onSaveDemographics(age, sex)
            showProfileSheet = false
        }, onDismiss = { showProfileSheet = false },
            onPickPhoto = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onRemovePhoto = onRemoveProfilePhoto,
        )
    }
    if (showWizard) {
        GoalWizardSheet(
            state = state,
            onStart = { preset, target, weeks, constraints ->
                onStartGoalPlan(preset, target, weeks, constraints)
                showWizard = false
                onOpenProgress()
            },
            onCustomGoal = {
                showWizard = false
                showGoalSheet = true
            },
            onDismiss = { showWizard = false },
        )
    }
    if (showGoalSheet) {
        GoalSetupSheet(
            onSave = { type, target, weeks ->
                onSaveGoal(type, target, weeks)
                showGoalSheet = false
                onOpenProgress()
            },
            onDismiss = { showGoalSheet = false },
        )
    }
    if (showPlanSettings) {
        PlanConstraintsSheet(
            state = state,
            onSave = { constraints ->
                onSavePlanConstraints(constraints)
                showPlanSettings = false
            },
            onDismiss = { showPlanSettings = false },
        )
    }
    state.profilePhoto.cropSource?.let { source ->
        ProfilePhotoCropDialog(source, state.profilePhoto.isWorking, onSaveProfilePhotoCrop, onCancelProfilePhotoCrop)
    }
}

/** A row that opens the page or sheet called [title]; [status] says how that stands. */
@Composable
private fun SettingsRow(title: String, status: String?, icon: ImageVector, onClick: () -> Unit) {
    GroupRow(title, subtitle = status, icon = icon, onClick = onClick, onClickLabel = stringResource(R.string.checkin_open_activity, title))
}

@Composable
private fun goalStatus(state: MainUiState): String {
    val active = state.activeGoal
    val paused = state.pausedGoal
    return when {
        active != null -> goalName(active.type)
        paused != null -> stringResource(R.string.profile_photo_paused_goal, goalName(paused.type))
        else -> stringResource(R.string.you_goal_none)
    }
}

private fun goalName(type: GoalType): String = GoalPreset.forGoalType(type)?.label ?: "Manage weight"

/** Today's session, unless today is a gentle day: after pain or a referral nothing suggests training. */
@Composable
private fun weeklyPlanStatus(state: MainUiState): String? {
    if (state.todayActivities.isGentlePlan()) return stringResource(R.string.you_weekly_gentle)
    val session = state.weeklyPlan?.sessionOn(rememberCurrentDay()) ?: return null
    return stringResource(R.string.you_weekly_today, workoutTypeLabel(session.type).replaceFirstChar { it.lowercase() }, session.minutes)
}

/** The session for [day]. The plan names its days in English, Sunday twice: "Mon", "Sun AM", "Sun PM". */
internal fun WeeklyPlan.sessionOn(day: LocalDate): PlannedWorkout? =
    workouts.firstOrNull { it.day.startsWith(day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)) }

/** The first two limits that are set, as one short line. */
@Composable
private fun limitsStatus(limits: PlanConstraints): String {
    val clock = clockFormatter()
    val set = listOfNotNull(
        limits.minutesPerDay?.let { stringResource(R.string.you_limits_minutes, it) },
        limits.bedtimeMinute?.let { stringResource(R.string.you_limits_bed, minuteLabel(it, clock)) },
        limits.wakeMinute?.let { stringResource(R.string.you_limits_wake, minuteLabel(it, clock)) },
        *limits.avoid.map { stringResource(R.string.you_limits_avoid, it.label.lowercase()) }.toTypedArray(),
        if (limits.limitsNote.isNotBlank()) stringResource(R.string.you_limits_note) else null,
    )
    if (set.isEmpty()) return stringResource(R.string.you_limits_none)
    return set.take(2).joinToString().replaceFirstChar { it.uppercase() }
}

@Composable
private fun remindersStatus(state: MainUiState): String {
    val others = state.reminders.count { it.enabled }
    return when {
        !state.planRemindersEnabled && others == 0 -> stringResource(R.string.you_reminders_off)
        state.notificationDenied -> stringResource(R.string.you_reminders_blocked)
        !state.planRemindersEnabled -> stringResource(R.string.you_reminders_some, others)
        others == 0 -> stringResource(R.string.you_reminders_plan)
        else -> pluralStringResource(R.plurals.you_reminders_plan_and, others, others)
    }
}

@Composable
private fun windowsStatus(state: MainUiState): String = when (val count = state.pressureWindows.size) {
    0 -> stringResource(R.string.you_windows_empty)
    else -> stringResource(R.string.you_windows_count, count)
}

@Composable
private fun whoopStatus(state: MainUiState): String {
    val imported = state.whoopImportInfo
    return when {
        state.whoopNeedsReauth -> stringResource(R.string.you_whoop_sign_in_again)
        state.whoopSignedIn -> stringResource(R.string.you_whoop_signed_in)
        imported != null -> importedWhen(imported)?.let { stringResource(R.string.import_last_at, it) }
            ?: stringResource(R.string.you_whoop_imported, shortDate(LocalDate.ofEpochDay(imported.lastDayEpoch)))
        state.whoopSource == WhoopSource.SAMPLE -> stringResource(R.string.checkin_sample_data)
        else -> stringResource(R.string.you_whoop_none)
    }
}

/** "Dec 24", with the year when it is not this one. */
private fun shortDate(day: LocalDate): String =
    day.format(DateTimeFormatter.ofPattern(if (day.year == LocalDate.now().year) "MMM d" else "MMM d, yyyy", Locale.getDefault()))

/**
 * The person: photo and name, one target. Everything about them is kept in the About you sheet, and
 * their goal is said once, in its own row.
 */
@Composable
private fun ProfileRow(state: MainUiState, onEdit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val name = state.profileName
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.you_profile_a11y), role = Role.Button, onClick = onEdit)
            .padding(top = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        ProfilePhoto(state, 56.dp)
        when {
            state.profile == null -> Text(stringResource(R.string.coach_profile_sheet_title), style = MaterialTheme.typography.titleLarge)
            name == null -> Text(stringResource(R.string.you_add_name), style = MaterialTheme.typography.titleMedium, color = colors.primary)
            else -> {
                // Silent: the row's own action says it. It goes under the name when large text needs the width.
                val edit = @Composable { Text(stringResource(R.string.you_edit), Modifier.clearAndSetSemantics {}, colors.primary, style = MaterialTheme.typography.labelLarge) }
                val beside = LocalDensity.current.fontScale <= 1.3f
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleLarge)
                    if (!beside) edit()
                }
                if (beside) edit()
            }
        }
    }
}

/** The saved photo in a circle, else initials, else a person. Silent: the name beside it says who. */
@Composable
internal fun ProfilePhoto(state: MainUiState, size: Dp) {
    val colors = MaterialTheme.colorScheme
    val photo = state.profilePhoto.photo.takeIf { !state.profilePhoto.hasError }
    val initials = profileInitials(state.profileName)
    Box(
        Modifier.size(size).clip(CircleShape).background(colors.primaryContainer).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        when {
            photo != null -> Image(photo.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            initials != null -> Text(initials, style = MaterialTheme.typography.titleLarge, color = colors.onPrimaryContainer)
            else -> Icon(Icons.Outlined.Person, contentDescription = null, tint = colors.onPrimaryContainer)
        }
    }
}

/** The name someone gave, or null: a profile saved without one is stored as "You". */
internal val MainUiState.profileName: String? get() = profile?.displayName?.trim()?.takeUnless { it.isEmpty() || it == "You" }

internal fun profileInitials(name: String?): String? = name?.trim()?.takeIf { it.isNotEmpty() }
    ?.split(Regex("\\s+"))?.take(2)?.joinToString("") { it.take(1) }?.uppercase(Locale.getDefault())

/**
 * The calmer theme's subtitle. With Wallpaper colours on (Android 12+), the wallpaper palette wins
 * over the quieter colours, so the row promises only what still applies: no celebration motion.
 */
internal fun calmerThemeBodyRes(wallpaperAvailable: Boolean, wallpaperColours: Boolean): Int =
    if (wallpaperAvailable && wallpaperColours) R.string.more_calmer_theme_body_wallpaper else R.string.more_calmer_theme_body

/**
 * About: the version, what Spartan is, then the full wellness disclaimer, which appears in full only
 * here and on the welcome page. Today's line about pain follows, so About never says less than Today.
 */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    DetailPage(stringResource(R.string.you_section_about), onBack, intro = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME)) {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        Column(Modifier.padding(bottom = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            Text(stringResource(R.string.about_what), style = MaterialTheme.typography.bodyLarge)
            listOf(R.string.wellness_disclaimer, R.string.today_in_context, R.string.about_privacy_line).forEach { line ->
                Text(stringResource(line), style = MaterialTheme.typography.bodyMedium, color = quiet)
            }
        }
        RowGroup {
            DisclosureRow(stringResource(R.string.about_licences_title)) {
                Text(stringResource(R.string.you_licenses), style = MaterialTheme.typography.bodyMedium, color = quiet)
            }
        }
    }
}
